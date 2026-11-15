package pat.storage

import kotlinx.serialization.json.*
import kotlinx.serialization.SerializationException
import pat.core.*
import java.nio.charset.MalformedInputException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

private inline fun <reified T : Throwable> rejects(block: () -> Unit): T {
    try { block() } catch (failure: Throwable) {
        if (failure is T) return failure
        throw AssertionError("Expected ${T::class.simpleName}, got ${failure::class.simpleName}", failure)
    }
    throw AssertionError("Expected ${T::class.simpleName}, but the operation succeeded")
}
private fun utf8(value: String) = value.toByteArray(Charsets.UTF_8)
private fun String.changed(from: String, to: String): String {
    if (from.isEmpty() || !contains(from) || from == to) throw AssertionError("Test mutation did not target the fixture")
    return replace(from, to).also { if (it == this) throw AssertionError("Test mutation left the fixture unchanged") }
}

fun main(args: Array<String>) {
    require(args.size == 2)
    val goldenDirectory = Path.of(args[0])
    val outputDirectory = Path.of(args[1])
    var passed = 0
    var failed = 0
    fun test(name: String, block: () -> Unit) {
        try { block(); passed++; println("PASS $name") }
        catch (failure: Throwable) { failed++; println("FAIL $name: $failure"); failure.printStackTrace() }
    }
    fun golden(name: String): ByteArray = utf8(Files.readAllLines(goldenDirectory.resolve(name), Charsets.UTF_8).single())
    fun commandRoundTrip(command: Command) {
        val bytes = WireCodec.encodeCommand(command)
        check(WireCodec.decodeCommand(bytes) == command)
        check(WireCodec.encodeCommand(WireCodec.decodeCommand(bytes)).contentEquals(bytes))
    }

    test("pinned SQLite native library loads locally and reports 3.54.1") {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("select sqlite_version()").use { result ->
                    check(result.next() && result.getString(1) == "3.54.1")
                }
            }
        }
        println("Environment: Kotlin ${KotlinVersion.CURRENT}, Java ${System.getProperty("java.version")}, SQLite 3.54.1")
        check(KotlinVersion.CURRENT.toString() == "2.4.0")
    }
    test("scratch dependency database supports DELETE and EXTRA without any PAT journal") {
        val scratch = Files.createTempFile(outputDirectory, "dependency-smoke-", ".sqlite")
        try {
            DriverManager.getConnection("jdbc:sqlite:${scratch.toAbsolutePath()}").use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("PRAGMA journal_mode=DELETE").use { result -> check(result.next() && result.getString(1) == "delete") }
                    statement.execute("PRAGMA synchronous=EXTRA")
                    statement.executeQuery("PRAGMA synchronous").use { result -> check(result.next() && result.getInt(1) == 3) }
                    statement.executeQuery("select count(*) from sqlite_master where type='table'").use { result -> check(result.next() && result.getInt(1) == 0) }
                }
            }
        } finally { Files.deleteIfExists(scratch) }
    }
    test("serialization JSON and core 1.9.0 work with the existing compiler without plugins") {
        val node = Json.parseToJsonElement("{\"value\":\"synthetic\",\"empty\":[]}").jsonObject
        check(node.getValue("value").jsonPrimitive.content == "synthetic")
        check(node.getValue("empty").jsonArray.isEmpty())
    }
    test("all 15 command types round-trip every recorded field deterministically") {
        val catalog = commandCatalog()
        check(catalog.size == 15 && catalog.map { it.javaClass }.distinct().size == 15)
        catalog.forEach(::commandRoundTrip)
    }
    test("all 16 event types round-trip every recorded field deterministically") {
        val catalog = eventCatalog()
        check(catalog.size == 16 && catalog.map { it.javaClass }.distinct().size == 16)
        catalog.forEach { event ->
            val encoded = WireCodec.encodeEvent(event)
            check(WireCodec.decodeEvent(encoded) == event)
            check(WireCodec.encodeEvent(WireCodec.decodeEvent(encoded)).contentEquals(encoded))
        }
    }
    test("handwritten command and event golden fixtures match exact canonical payload bytes") {
        val commands = listOf("registration-command-v1.json" to commandCatalog()[0], "assisted-response-command-v1.json" to commandCatalog()[3])
        commands.forEach { (file, value) ->
            val expected = golden(file)
            check(WireCodec.encodeCommand(value).contentEquals(expected)) { "Golden mismatch: $file" }
            check(WireCodec.decodeCommand(expected) == value)
        }
        val events = listOf("registration-event-v1.json" to eventCatalog()[0], "hypothesis-review-event-v1.json" to eventCatalog()[9], "safety-flag-event-v1.json" to eventCatalog().last())
        events.forEach { (file, value) ->
            val expected = golden(file)
            check(WireCodec.encodeEvent(value).contentEquals(expected)) { "Golden mismatch: $file" }
            check(WireCodec.decodeEvent(expected) == value)
        }
    }
    test("real and simulated batch golden fixtures retain provenance without simulation state") {
        listOf(ClockMode.REAL_UTC to "real-registration-batch-v1.json", ClockMode.SIMULATED to "simulated-registration-batch-v1.json").forEach { (mode, file) ->
            val value = registrationBatch(mode)
            val expected = golden(file)
            check(WireCodec.encodeBatch(value).contentEquals(expected)) { "Golden mismatch: $file" }
            check(WireCodec.decodeBatch(expected) == value)
            check(!expected.toString(Charsets.UTF_8).contains("simulationTime"))
        }
    }
    test("all enum alternatives retain distinctions rather than coercing defaults") {
        Confidence.entries.forEach { commandRoundTrip(Command.SubmitResponse(response.copy(confidence = it))) }
        ResponseFormat.entries.forEach { commandRoundTrip(Command.SubmitResponse(response.copy(format = it))) }
        Familiarity.entries.forEach { commandRoundTrip(Command.SubmitResponse(response.copy(familiarity = it))) }
        AssessmentPurpose.entries.forEach { commandRoundTrip(Command.SubmitResponse(response.copy(purpose = it))) }
        Result.entries.forEach { commandRoundTrip(Command.SubmitResponse(response.copy(criteria = listOf(response.criteria.single().copy(result = it))))) }
        Dimension.entries.forEach { commandRoundTrip(Command.OpenEpisode("episode", "fictional-a", target.copy(dimension = it), emptyList())) }
        ReviewerRole.entries.forEach { commandRoundTrip(Command.RegisterReviewer(FictionalReviewer("fictional-reviewer", it))) }
        SafetyDisposition.entries.forEach { commandRoundTrip(Command.ReviewSafety("flag", actor.id, it, "Synthetic")) }
        HypothesisKind.entries.forEach { commandRoundTrip((commandCatalog()[8] as Command.SuggestCause).copy(kind = it)) }
        HypothesisStatus.entries.forEach { commandRoundTrip((commandCatalog()[9] as Command.ReviewHypothesis).copy(status = it)) }
        ActorKind.entries.forEach { commandRoundTrip((commandCatalog()[8] as Command.SuggestCause).copy(source = actor.copy(kind = it))) }
        InterventionType.entries.forEach { commandRoundTrip((commandCatalog()[10] as Command.RecordIntervention).copy(type = it)) }
        InterventionStage.entries.forEach { commandRoundTrip((commandCatalog()[10] as Command.RecordIntervention).copy(stage = it)) }
        EpisodeFinding.entries.forEach { commandRoundTrip((commandCatalog()[14] as Command.ReviewEpisode).copy(finding = it)) }
        Urgency.entries.forEach { val event = (eventCatalog().last() as Event.SafetyFlagRaised).copy(urgency = it); check(WireCodec.decodeEvent(WireCodec.encodeEvent(event)) == event) }
    }
    test("assistance availability, usage phase, relevance, and kind remain separate") {
        AssistanceKind.entries.forEach { kind -> AssistancePhase.entries.forEach { phase -> CriterionRelevance.entries.forEach { relevance ->
            val item = help.copy(kind = kind, phase = phase, impacts = listOf(AssistanceImpact(target, relevance)))
            commandRoundTrip(Command.SubmitResponse(response.copy(assistance = listOf(item))))
        } } }
        commandRoundTrip(Command.SubmitResponse(response.copy(assistance = listOf(help.copy(usedAt = null, phase = null)))))
    }
    test("explicit nulls, populated optionals, empty collections, and list ordering are preserved") {
        commandRoundTrip(Command.SubmitResponse(response.copy(criteria = emptyList(), assistance = emptyList(), lastRelevantExposureAt = at)))
        commandRoundTrip((commandCatalog()[10] as Command.RecordIntervention).copy(resource = Revision("resource", 2)))
        commandRoundTrip((commandCatalog()[12] as Command.PlanFollowUp).copy(replacesPlanId = "original-plan"))
        val original = commandCatalog()[7] as Command.OpenEpisode
        check(!WireCodec.encodeCommand(original).contentEquals(WireCodec.encodeCommand(original.copy(responseIds = original.responseIds.reversed()))))
    }
    test("nanosecond and pre-epoch timestamps and large sequence integers are lossless") {
        val timestamp = Instant.ofEpochSecond(-1, 999_999_999)
        val original = registrationBatch(ClockMode.REAL_UTC).batch
        val batch = original.copy(occurredAt = timestamp, entries = original.entries.map { it.copy(occurredAt = timestamp, sequence = 9_007_199_254_740_993L) })
        val value = ClockedBatch(ClockMode.REAL_UTC, batch)
        check(WireCodec.decodeBatch(WireCodec.encodeBatch(value)) == value)
        val invalid = WireCodec.encodeBatch(value).toString(Charsets.UTF_8).changed("999999999", "1000000000")
        rejects<IllegalArgumentException> { WireCodec.decodeBatch(utf8(invalid)) }
    }
    test("Unicode, escapes, and decomposed characters preserve original text without normalization") {
        listOf("a\u0000\b\u000C\n\r\t\\\"/", "Ω 😀", "é", "e\u0301", "<tag>\u2028\u2029").forEach {
            commandRoundTrip(Command.SubmitResponse(response.copy(answer = it)))
        }
        check(!WireCodec.encodeCommand(Command.SubmitResponse(response.copy(answer = "é"))).contentEquals(
            WireCodec.encodeCommand(Command.SubmitResponse(response.copy(answer = "e\u0301")))))
        rejects<IllegalArgumentException> { WireCodec.encodeCommand(Command.SubmitResponse(response.copy(answer = "\uD800"))) }
        rejects<IllegalArgumentException> { WireCodec.decodeCommand(utf8(golden("registration-command-v1.json").toString(Charsets.UTF_8).changed("Fictional A", "\\ud800"))) }
    }
    test("unknown versions, formats, enum values, types, and fields fail closed") {
        val original = golden("registration-command-v1.json").toString(Charsets.UTF_8)
        listOf(
            original.changed("\"version\":\"1\"", "\"version\":\"2\""),
            original.changed("pat.command", "pat.future"),
            original.changed("\"id\":", "\"unknown\":null,\"id\":"), original.changed(",\"label\":\"Fictional A\"", "")
        ).forEach { rejects<IllegalArgumentException> { WireCodec.decodeCommand(utf8(it)) } }
        // Current dispatch deliberately uses IllegalStateException for unknown types.
        rejects<IllegalStateException> { WireCodec.decodeCommand(utf8(original.changed("register_learner", "future_command"))) }
        rejects<IllegalArgumentException> { WireCodec.decodeCommand(utf8(WireCodec.encodeCommand(commandCatalog()[3]).toString(Charsets.UTF_8).changed("OMITTED", "FUTURE_CONFIDENCE"))) }
        rejects<IllegalStateException> { WireCodec.decodeEvent(utf8(golden("registration-event-v1.json").toString(Charsets.UTF_8).changed("learner_registered", "future_event"))) }
        rejects<IllegalArgumentException> { WireCodec.decodeBatch(utf8(golden("real-registration-batch-v1.json").toString(Charsets.UTF_8).changed(Policy.VERSION, "future-policy"))) }
        rejects<IllegalArgumentException> { WireCodec.decodeBatch(utf8(golden("real-registration-batch-v1.json").toString(Charsets.UTF_8).changed("REAL_UTC", "FUTURE_CLOCK"))) }
    }
    test("duplicate fields, alternate escapes, whitespace, BOM, and malformed UTF-8 are rejected") {
        val original = golden("registration-command-v1.json").toString(Charsets.UTF_8)
        listOf(original.changed("\"id\":", "\"id\":\"fictional-a\",\"id\":"), " $original", "$original\n", "\uFEFF$original",
            original.changed("fictional-a", "\\u0066ictional-a"), original.dropLast(1)).forEach { rejects<IllegalArgumentException> { WireCodec.decodeCommand(utf8(it)) } }
        rejects<MalformedInputException> { WireCodec.decodeCommand(byteArrayOf(0xC3.toByte(), 0x28)) }
    }
    test("numeric wire strings reject leading zero, numeric scalars, and overflow") {
        val original = golden("real-registration-batch-v1.json").toString(Charsets.UTF_8)
        listOf(original.changed("\"sequence\":\"1\"", "\"sequence\":\"01\""),
            original.changed("\"sequence\":\"1\"", "\"sequence\":1"),
            original.changed("\"sequence\":\"1\"", "\"sequence\":\"9223372036854775808\"")).forEach { rejects<IllegalArgumentException> { WireCodec.decodeBatch(utf8(it)) } }
    }
    test("resource limits reject oversized and excessively nested payloads") {
        rejects<IllegalArgumentException> { WireCodec.decodeCommand(ByteArray(WireCodec.MAX_BYTES + 1)) }
        rejects<IllegalArgumentException> { WireCodec.decodeCommand(utf8("[".repeat(WireCodec.MAX_DEPTH + 1) + "]".repeat(WireCodec.MAX_DEPTH + 1))) }
    }
    test("batch codec rejects incomplete or inconsistent entry envelopes") {
        val original = registrationBatch(ClockMode.REAL_UTC)
        val entry = original.batch.entries.single()
        listOf(original.batch.copy(entries = emptyList()), original.batch.copy(entries = listOf(entry.copy(commandId = "other"))),
            original.batch.copy(entries = listOf(entry.copy(occurredAt = at.plusNanos(1)))),
            original.batch.copy(entries = listOf(entry, entry.copy(sequence = 3))),
            original.batch.copy(entries = listOf(entry.copy(policyVersion = "future")))).forEach {
            rejects<IllegalArgumentException> { WireCodec.encodeBatch(original.copy(batch = it)) }
        }
    }
    test("decoded nested collections cannot be mutated") {
        val decoded = WireCodec.decodeCommand(WireCodec.encodeCommand(commandCatalog()[3])) as Command.SubmitResponse
        rejects<UnsupportedOperationException> { (decoded.response.criteria as MutableList).clear() }
        rejects<UnsupportedOperationException> { (decoded.response.assistance.single().impacts as MutableList).clear() }
        val batch = WireCodec.decodeBatch(WireCodec.encodeBatch(registrationBatch(ClockMode.REAL_UTC)))
        rejects<UnsupportedOperationException> { (batch.batch.entries as MutableList).clear() }
    }
    test("real UTC clock records genuine instants without simulated advances") {
        val before = Instant.now()
        val clock = RealUtcClock()
        val now = clock.now()
        val recorder = ActionRecorder(InMemoryJournal(), clock)
        val first = recorder.record("real-1") { Command.RegisterLearner(FictionalLearner("fictional-real", "Fictional real-clock fixture")) }
        val second = recorder.record("real-2") { Command.RegisterReviewer(FictionalReviewer("fictional-reviewer", ReviewerRole.INSTRUCTOR)) }
        val after = Instant.now()
        check(!now.isBefore(before) && !now.isAfter(after))
        check(!first.occurredAt.isBefore(before) && !second.occurredAt.isAfter(after))
        check(WireCodec.decodeBatch(WireCodec.encodeBatch(ClockedBatch(ClockMode.REAL_UTC, second))).batch == second)
        check(RealUtcClock(Clock.fixed(at, ZoneOffset.UTC)).now() == at)
    }
    test("absolute day-90 and day-270 histories survive codec round-trip and original-policy replay") {
        val clock = SimulatedClock(at)
        val engine = EvidenceEngine(InMemoryJournal(), clock)
        engine.execute("register", Command.RegisterLearner(FictionalLearner("fictional-a", "Fictional A")))
        engine.execute("reviewer", Command.RegisterReviewer(FictionalReviewer(actor.id, ReviewerRole.INSTRUCTOR)))
        engine.execute("designate", commandCatalog()[2])
        engine.execute("answer", Command.SubmitResponse(response.copy(confidence = Confidence.CONFIDENT)))
        clock.advanceDays(90)
        engine.execute("episode", Command.OpenEpisode("episode", "fictional-a", target, listOf(response.id)))
        clock.advanceDays(180)
        engine.execute("hypothesis", Command.SuggestCause("hypothesis", "episode", HypothesisKind.UNKNOWN, actor, listOf(response.id), emptyList(), "Synthetic only"))
        val batches = engine.batches().map { WireCodec.decodeBatch(WireCodec.encodeBatch(ClockedBatch(ClockMode.SIMULATED, it))).batch }
        val replay = EvidenceEngine.replay(batches, clock)
        check(replay.history() == engine.history())
        check(replay.safetyConcerns() == engine.safetyConcerns())
        check(replay.evidence(response.id) == engine.evidence(response.id))
        check(replay.hypotheses("episode") == engine.hypotheses("episode"))
        check(batches[4].occurredAt == at.plusSeconds(90L * 86_400))
        check(batches[5].occurredAt == at.plusSeconds(270L * 86_400))
        check(engine.execute("answer", Command.SubmitResponse(response.copy(confidence = Confidence.CONFIDENT))) == batches[3])
        // Wire validity alone must not claim that domain events are complete.
        val omittedFlag = batches.map { batch ->
            if (batch.commandId == "answer") batch.copy(entries = batch.entries.filterNot { it.event is Event.SafetyFlagRaised }) else batch
        }
        check(batches.single { it.commandId == "answer" }.entries.count { it.event is Event.SafetyFlagRaised } == 1)
        check(omittedFlag.single { it.commandId == "answer" }.entries.none { it.event is Event.SafetyFlagRaised })
        val altered = omittedFlag.map { WireCodec.decodeBatch(WireCodec.encodeBatch(ClockedBatch(ClockMode.SIMULATED, it))).batch }
        rejects<IllegalArgumentException> { EvidenceEngine.replay(altered, clock) }
    }
    test("absolute day-180 follow-up preserves evidence and pending safety state through codec and replay") {
        val clock = SimulatedClock(at)
        val engine = EvidenceEngine(InMemoryJournal(), clock)
        engine.execute("register", Command.RegisterLearner(FictionalLearner("fictional-a", "Fictional A")))
        engine.execute("reviewer", Command.RegisterReviewer(FictionalReviewer(actor.id, ReviewerRole.INSTRUCTOR)))
        engine.execute("designate", commandCatalog()[2])
        val originalResponse = response.copy(confidence = Confidence.CONFIDENT, assistance = emptyList(), purpose = AssessmentPurpose.INDEPENDENT_ASSESSMENT)
        engine.execute("initial-error", Command.SubmitResponse(originalResponse))
        val initialSafety = engine.safetyConcerns(pendingOnly = true)
        check(initialSafety.size == 1 && initialSafety.single().flag.urgency == Urgency.HIGH_CONFIDENCE_CONCERN)

        fun verifyCheckpoint(day: Long) {
            val expectedTime = at.plusSeconds(day * 86_400)
            check(clock.now() == expectedTime)
            val encoded = engine.batches().map { WireCodec.encodeBatch(ClockedBatch(ClockMode.SIMULATED, it)) }
            val decoded = encoded.map { bytes ->
                val value = WireCodec.decodeBatch(bytes)
                check(value.mode == ClockMode.SIMULATED && WireCodec.encodeBatch(value).contentEquals(bytes))
                value.batch
            }
            check(decoded == engine.batches())
            check(decoded.last().occurredAt == expectedTime)
            check(decoded.last().entries.all { it.occurredAt == expectedTime })
            val replay = EvidenceEngine.replay(decoded, clock)
            check(replay.history() == engine.history())
            check(replay.responses("fictional-a") == engine.responses("fictional-a"))
            check(replay.evidence(originalResponse.id) == engine.evidence(originalResponse.id))
            check(replay.safetyConcerns() == engine.safetyConcerns())
            check(replay.safetyConcerns(pendingOnly = true) == initialSafety)
            check(replay.responses("fictional-a").first() == originalResponse)
            if (day >= 90) {
                check(replay.episodeHistory("episode") == engine.episodeHistory("episode"))
                check(replay.latestFinding("episode") == EpisodeFinding.OBSERVED_DIFFICULTY)
            }
        }

        verifyCheckpoint(0)
        clock.advanceDays(90)
        val day90 = engine.execute("day-90-episode", Command.OpenEpisode("episode", "fictional-a", target, listOf(originalResponse.id)))
        check(day90.occurredAt == at.plusSeconds(90L * 86_400))
        InterventionStage.entries.forEach { stage ->
            engine.execute("intervention-$stage", Command.RecordIntervention("intervention", "episode", InterventionType.EXPLANATION,
                stage, actor, Revision("synthetic-explanation", 1), "Synthetic rebuilding intervention"))
        }
        engine.execute("pause", Command.PauseAndRotate("pause", "episode", actor, "Observed difficulty; cause unknown",
            "Different synthetic task", listOf(originalResponse.id), listOf("intervention")))
        val absoluteDay180 = at.plusSeconds(180L * 86_400)
        engine.execute("follow-up-plan", Command.PlanFollowUp("plan", "pause", absoluteDay180, "Independent verification",
            "unfamiliar-family", "Synthetic absolute day-180 review"))
        verifyCheckpoint(90)

        clock.advanceDays(90) // Absolute day 180, not another 180 days after day 90.
        val followUp = originalResponse.copy(id = "day-180-response", question = Revision("unfamiliar-question", 1),
            familyId = "unfamiliar-family", familiarity = Familiarity.NEW_FAMILY, answer = "Synthetic alternate answer",
            criteria = originalResponse.criteria.map { it.copy(result = Result.CORRECT) })
        val day180 = engine.execute("day-180-answer", Command.SubmitResponse(followUp))
        check(day180.occurredAt == absoluteDay180 && day180.entries.all { it.occurredAt == absoluteDay180 })
        check(day180.entries.none { it.event is Event.SafetyFlagRaised })
        engine.execute("follow-up-outcome", Command.RecordOutcome("outcome", "plan", listOf(followUp.id), "Observed delayed improvement; no causal claim"))
        verifyCheckpoint(180)
        val batches = engine.batches().map { WireCodec.decodeBatch(WireCodec.encodeBatch(ClockedBatch(ClockMode.SIMULATED, it))).batch }
        val replay = EvidenceEngine.replay(batches, clock)
        check(replay.evidence(followUp.id) == engine.evidence(followUp.id))
        val followUpEvidence = replay.evidence(followUp.id).single()
        check(followUpEvidence.familiarity == Familiarity.NEW_FAMILY && followUpEvidence.independentAssessment && followUpEvidence.delayed)
        check(followUpEvidence.eligibleIndependentSuccess)
        check(replay.outstandingFollowUps().isEmpty() && engine.outstandingFollowUps().isEmpty())
        check(replay.episodeHistory("episode").count { it.event is Event.InterventionRecorded } == 3)
        check(replay.episodeHistory("episode").count { it.event is Event.OutcomeRecorded } == 1)
        check(replay.safetyConcerns(pendingOnly = true) == initialSafety)
    }
    test("expected-failure helper rejects unrelated programming errors and successful operations") {
        val expected = IllegalArgumentException("Synthetic validation failure")
        check(rejects<IllegalArgumentException> { throw expected } === expected)
        val unexpected = listOf(NullPointerException("Synthetic null"), IndexOutOfBoundsException("Synthetic index"),
            ClassCastException("Synthetic cast"), IllegalStateException("Synthetic bug"), AssertionError("Synthetic assertion"))
        unexpected.forEach { problem ->
            val failure = rejects<AssertionError> { rejects<IllegalArgumentException> { throw problem } }
            check(failure.cause === problem)
        }
        val noRejection = rejects<AssertionError> { rejects<IllegalArgumentException> { /* Intentionally succeeds. */ } }
        check(noRejection.cause == null)
        // A broken test mutation must not masquerade as an expected dispatch failure.
        val badFixture = rejects<AssertionError> {
            rejects<IllegalStateException> { "fixture".changed("missing", "replacement") }
        }
        check(badFixture.cause is AssertionError)
    }
    test("balanced malformed JSON reaches and fails the serialization parser") {
        val original = golden("registration-command-v1.json").toString(Charsets.UTF_8)
        val malformed = original.changed("\"label\":\"Fictional A\"", "\"label\" \"Fictional A\"")
        rejects<SerializationException> { WireCodec.decodeCommand(utf8(malformed)) }
    }
    test("a single observed action instant supports strict post-feedback timing without changing policy") {
        var reads = 0L
        val journal = InMemoryJournal()
        val recorder = ActionRecorder(journal, LearningClock { at.plusNanos(reads++) })
        recorder.record("register") { Command.RegisterLearner(FictionalLearner("fictional-a", "Fictional A")) }
        recorder.record("answer") { Command.SubmitResponse(response.copy(assistance = emptyList())) }
        recorder.record("feedback") { Command.RecordFeedback(response.id, Revision("feedback", 1)) }
        val batch = recorder.record("help") { observed ->
            Command.RecordPostFeedbackAssistance("post", response.id, help.copy(availableAt = observed, usedAt = observed, phase = AssistancePhase.AFTER_FEEDBACK))
        }
        check(reads == 4L)
        val stored = (batch.command as Command.RecordPostFeedbackAssistance).assistance
        check(stored.usedAt == at.plusNanos(3) && stored.usedAt == batch.occurredAt)
        val retry = batch.command
        check(recorder.record("help") { retry } == batch) // Reuse original input for retries.
        check(journal.batches().size == 4)
        check(WireCodec.decodeBatch(WireCodec.encodeBatch(ClockedBatch(ClockMode.REAL_UTC, batch))).batch == batch)
    }
    test("serialization is stable across locale changes") {
        val original = Locale.getDefault()
        try {
            val expected = WireCodec.encodeCommand(commandCatalog()[3])
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            check(WireCodec.encodeCommand(commandCatalog()[3]).contentEquals(expected))
        } finally { Locale.setDefault(original) }
    }
    println("Contract/dependency tests: $passed passed, $failed failed. Fictional data only; no persistent PAT journal.")
    check(failed == 0) { "Contract verification failed" }
}
