package pat.storage

import pat.core.*
import pat.core.Target
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.FileAlreadyExistsException
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.time.Instant

private val start = Instant.parse("2026-01-01T00:00:00.123456789Z")
private val learner = Command.RegisterLearner(FictionalLearner("fictional-a", "Fictional A"))
private val criterion = Target(Revision("synthetic-vrs", 1), Dimension.APPLICATION, "synthetic-criterion")
private val reviewer = Actor(ActorKind.REVIEWER, "fictional-instructor")
private val wrong = Response("wrong", "fictional-a", Revision("synthetic-question", 1), "synthetic-family",
    "Synthetic incorrect reasoning", Confidence.CONFIDENT, ResponseFormat.GENERATED,
    listOf(CriterionResult(criterion, Result.INCORRECT, Revision("synthetic-rubric", 1))),
    purpose = AssessmentPurpose.INDEPENDENT_ASSESSMENT)
private val language = Assistance(AssistanceKind.LANGUAGE, Revision("synthetic-glossary", 1), start,
    listOf(AssistanceImpact(criterion, CriterionRelevance.RELEVANT)), start, AssistancePhase.DURING_ASSESSMENT)

private inline fun <reified T : Throwable> rejects(block: () -> Unit): T {
    try { block() } catch (failure: Throwable) {
        if (failure is T) return failure
        throw AssertionError("Expected ${T::class.simpleName}, got ${failure::class.simpleName}", failure)
    }
    throw AssertionError("Expected ${T::class.simpleName}, operation succeeded")
}
private fun raw(path: Path, action: (Connection) -> Unit) {
    DriverManager.getConnection("jdbc:sqlite:${path.toUri().toASCIIString()}?mode=rw").use(action)
}
private fun execute(connection: Connection, sql: String) { connection.createStatement().use { it.execute(sql) } }
private fun payload(path: Path, number: Int = 1): ByteArray {
    var bytes = byteArrayOf()
    raw(path) { connection -> connection.createStatement().use {
        it.executeQuery("SELECT payload FROM command_batches WHERE batch_number=$number").use { row -> check(row.next()); bytes = row.getBytes(1) }
    } }
    return bytes
}
/** Corruption fixtures explicitly bypass guards, then restore exact schema. Never used on project data. */
private fun corrupt(path: Path, action: (Connection) -> Unit) {
    raw(path) { connection ->
        execute(connection, "PRAGMA ignore_check_constraints=ON")
        val triggers = JournalSchema.definitions.filterKeys { it.contains("_no_") }
        triggers.keys.forEach { execute(connection, "DROP TRIGGER $it") }
        action(connection)
        triggers.values.forEach { execute(connection, it) }
    }
}
private fun replacePayload(path: Path, bytes: ByteArray, number: Int = 1) = corrupt(path) { connection ->
    connection.prepareStatement("UPDATE command_batches SET payload=? WHERE batch_number=?").use {
        it.setBytes(1, bytes); it.setInt(2, number); check(it.executeUpdate() == 1)
    }
}
private fun engine(journal: Journal) = EvidenceEngine(journal, LearningClock { start })
private fun safetySetup(journal: Journal): EvidenceEngine = engine(journal).also {
    it.execute("register", learner)
    it.execute("reviewer", Command.RegisterReviewer(FictionalReviewer(reviewer.id, ReviewerRole.INSTRUCTOR)))
    it.execute("designation", Command.DesignateSafety(SafetyDesignation("safety", criterion, true, reviewer.id, "Synthetic critical criterion")))
}
private fun history(journal: Journal, days: Long): EvidenceEngine {
    val clock = SimulatedClock(start)
    safetySetup(journal)
    val engine = EvidenceEngine(journal, clock)
    engine.execute("wrong", Command.SubmitResponse(wrong.copy(assistance = listOf(language))))
    engine.execute("feedback", Command.RecordFeedback(wrong.id, Revision("synthetic-feedback", 1)))
    engine.execute("post-help", Command.RecordPostFeedbackAssistance("post-help", wrong.id, language.copy(phase = AssistancePhase.AFTER_FEEDBACK)))
    engine.execute("episode", Command.OpenEpisode("episode", "fictional-a", criterion, listOf(wrong.id)))
    engine.execute("cause", Command.SuggestCause("cause", "episode", HypothesisKind.LANGUAGE_COMPREHENSION,
        reviewer, listOf(wrong.id), emptyList(), "Investigate language", "Single assisted observation", "Cause unknown"))
    engine.execute("review-cause", Command.ReviewHypothesis("cause", reviewer.id, HypothesisStatus.INCONCLUSIVE,
        listOf(wrong.id), emptyList(), "No independent causal evidence", "Uncertain", "Synthetic review"))
    InterventionStage.entries.forEach { stage ->
        engine.execute("intervention-$stage", Command.RecordIntervention("intervention", "episode", InterventionType.EXPLANATION,
            stage, reviewer, Revision("synthetic-explanation", 1), "Fictional intervention"))
    }
    engine.execute("pause", Command.PauseAndRotate("pause", "episode", reviewer, "Observed difficulty, cause unknown",
        "Another synthetic task", listOf(wrong.id), listOf("intervention")))
    engine.execute("plan", Command.PlanFollowUp("plan", "pause", start.plusSeconds(days * 86400),
        "Independent observation", "unfamiliar-family", "Synthetic review timing"))
    clock.advanceDays(days)
    val improved = wrong.copy(id = "improved", question = Revision("synthetic-unfamiliar", 1), familyId = "unfamiliar-family",
        criteria = wrong.criteria.map { it.copy(result = Result.CORRECT) }, answer = "Synthetic improved reasoning")
    engine.execute("improved", Command.SubmitResponse(improved))
    engine.execute("outcome", Command.RecordOutcome("outcome", "plan", listOf(improved.id), "Improved observation, no causal claim"))
    engine.execute("review-episode", Command.ReviewEpisode("episode", reviewer.id, EpisodeFinding.INCONCLUSIVE,
        listOf(wrong.id, improved.id), "Safety review remains pending"))
    return engine
}

fun main(args: Array<String>) {
    require(args.size == 1)
    val temp = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize()
    require(!temp.toString().startsWith("\\\\") && !temp.toString().contains("onedrive", ignoreCase = true)) { "Use a local, unsynchronized temporary directory" }
    val directory = Files.createTempDirectory(temp, "PAT-M2B1-fictional-")
    println("Retained synthetic test databases (including deliberate corruption): $directory")
    var passed = 0; var failed = 0; var file = 0
    fun path() = directory.resolve("journal-${++file}.sqlite")
    fun create(path: Path, mode: ClockMode = ClockMode.SIMULATED) = SQLiteJournal.create(path, mode, "synthetic-test-build", start)
    fun registered(): Path = path().also { create(it).use { journal -> engine(journal).execute("register", learner) } }
    fun test(name: String, block: () -> Unit) {
        try { block(); passed++; println("PASS $name") }
        catch (failure: Throwable) { failed++; println("FAIL $name: $failure"); failure.printStackTrace() }
    }

    test("checksum v1 fixed independent identity genesis and consecutive batch golden vectors") {
        val identity = JournalIdentity("12345678-1234-4234-8234-123456789abc", ClockMode.REAL_UTC,
            Instant.ofEpochSecond(-123, 987654321), "synthetic-Ω-😀")
        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        val digest = ChecksumV1.identity(identity)
        check(digest.hex() == "152ea06a6bcaf1075b3a952762911c4872d8c1e0276e9d7b90479cbf5fd90d5e")
        val genesis = ChecksumV1.genesis(digest)
        check(genesis.hex() == "95aec96283ac69c745d09b532c3b4098029c233d9cabe1efdf67da77e71f7d3e")
        val first = Files.readAllLines(Path.of(args[0]).resolve("real-registration-batch-v1.json"), Charsets.UTF_8).single().toByteArray(Charsets.UTF_8)
        val second = first.toString(Charsets.UTF_8).replace("fictional-a", "fictional-b").replace("Fictional A", "Fictional Ω 😀")
            .replace("command-1", "command-2").replace("\"sequence\":\"1\"", "\"sequence\":\"2\"")
            .replace("123456789", "123456790").toByteArray(Charsets.UTF_8)
        val h1 = ChecksumV1.batch(digest, 1, 1, 1, 1, genesis, first)
        val h2 = ChecksumV1.batch(digest, 2, 2, 1, 1, h1, second)
        check(h1.hex() == "cd983f86d1cbc78a5a4dd17aaa546d1230b22bbee33e0f27c66c8e564cec8de7")
        check(h2.hex() == "dae0f0c3b83aea6d1826d4c7afc4c6a0a803c621a4bcd552b7107dfaf5107e6a")
        check(WireCodec.decodeBatch(second).batch.occurredAt == start.plusNanos(1))
        check(!ChecksumV1.identity(identity.copy(createdAt = identity.createdAt.plusNanos(1))).contentEquals(digest))
        check(!ChecksumV1.identity(identity.copy(creatorBuild = "synthetic-Ω-😁")).contentEquals(digest))
        check(!ChecksumV1.batch(digest, 2, 2, 1, 1, h1, first).contentEquals(h2))
        check(!ChecksumV1.batch(digest, 1, 2, 1, 1, h1, second).contentEquals(h2))
        check(!ChecksumV1.batch(digest, 2, 1, 1, 1, h1, second).contentEquals(h2))
        check(!ChecksumV1.batch(digest, 2, 2, 2, 1, h1, second).contentEquals(h2))
        check(!ChecksumV1.batch(digest, 2, 2, 1, 2, h1, second).contentEquals(h2))
        check(!ChecksumV1.batch(digest, 2, 2, 1, 1, genesis, second).contentEquals(h2))
    }
    test("explicit creation creates exactly three tables and validates an empty genesis on reopen") {
        val p = path()
        val identity = create(p).use { check(it.batches().isEmpty()); it.identity }
        check(Files.size(p) > 0)
        SQLiteJournal.open(p).use { check(it.identity == identity && it.batches().isEmpty()) }
        raw(p) { connection -> connection.createStatement().use {
            it.executeQuery("SELECT count(*) FROM sqlite_master WHERE type='table'").use { r -> check(r.next() && r.getInt(1) == 3) }
        } }
    }
    test("creation refuses existing files and opening never creates missing or replaces invalid files") {
        val missing = path()
        rejects<IllegalArgumentException> { SQLiteJournal.open(missing) }
        check(!Files.exists(missing))
        val empty = path(); Files.createFile(empty)
        rejects<FileAlreadyExistsException> { create(empty) }
        rejects<IncompatibleJournalException> { SQLiteJournal.open(empty) }
        check(Files.size(empty) == 0L)
        val garbage = path(); val bytes = "synthetic non-database".toByteArray(); Files.write(garbage, bytes)
        val failure = rejects<CorruptJournalException> { SQLiteJournal.open(garbage) }
        check(failure.cause is SQLException && ((failure.cause as SQLException).errorCode and 255) == 26)
        check(Files.readAllBytes(garbage).contentEquals(bytes))
    }
    test("complete batches timestamps and contiguous event sequences survive close and reopen") {
        val p = path()
        val original = create(p).use { journal ->
            val e = safetySetup(journal); e.execute("answer", Command.SubmitResponse(wrong)); e.batches()
        }
        check(original.last().entries.size == 2)
        SQLiteJournal.open(p).use { journal ->
            check(journal.batches() == original)
            val entries = journal.batches().flatMap { it.entries }
            check(entries.map { it.sequence } == (1L..entries.size.toLong()).toList())
            check(entries.all { it.occurredAt == start && it.policyVersion == Policy.VERSION })
            check(EvidenceEngine.replay(journal.batches(), LearningClock { start }).safetyConcerns("fictional-a", true).size == 1)
        }
    }
    test("identical retries precede backward timestamp checks and never rerun callback after reopen") {
        val p = registered()
        SQLiteJournal.open(p).use { journal ->
            val original = journal.batches().single()
            val result = journal.transact("register", learner, start.minusSeconds(100)) { error("Retry invoked callback") }
            check(result == original && journal.batches() == listOf(original))
            rejects<IllegalArgumentException> {
                journal.transact("register", learner.copy(learner = learner.learner.copy(label = "Fictional changed")), start) { error("Conflict invoked callback") }
            }
            check(journal.batches() == listOf(original))
        }
    }
    test("new backward timestamps reject while equal timestamps append in order") {
        val p = registered()
        SQLiteJournal.open(p).use { journal ->
            val command = Command.RegisterLearner(FictionalLearner("fictional-b", "Fictional B"))
            rejects<IllegalArgumentException> { journal.transact("second", command, start.minusNanos(1)) { error("Backward timestamp invoked callback") } }
            EvidenceEngine(journal, LearningClock { start }).execute("second", command)
            check(journal.batches().map { it.occurredAt } == listOf(start, start))
        }
    }
    test("real and simulated stores preserve nanoseconds without reading or advancing a clock") {
        ClockMode.entries.forEach { mode ->
            val p = path()
            create(p, mode).use { journal ->
                val e = EvidenceEngine(journal, LearningClock { start.minusSeconds(999) })
                e.execute("register", learner)
            }
            val clock = SimulatedClock(start)
            SQLiteJournal.open(p).use { journal ->
                check(journal.identity.mode == mode)
                check(WireCodec.decodeBatch(payload(p)).mode == mode)
                val replay = EvidenceEngine.replay(journal.batches(), clock)
                check(replay.history().single().occurredAt == start.minusSeconds(999))
                check(clock.now() == start)
            }
        }
    }
    listOf(0L, 1L, 14L, 60L).forEach { days ->
        test("day-$days history reconstructs assistance interventions reviews outcomes and pending safety") {
            val p = path()
            val expected = history(InMemoryJournal(), days)
            create(p).use { check(history(it, days).batches() == expected.batches()) }
            SQLiteJournal.open(p).use { journal ->
                val actual = EvidenceEngine.replay(journal.batches(), LearningClock { start.plusSeconds(days * 86400) })
                check(actual.batches() == expected.batches() && actual.history() == expected.history())
                check(actual.responses("fictional-a") == expected.responses("fictional-a"))
                check(actual.assistanceHistory("wrong") == expected.assistanceHistory("wrong"))
                check(actual.assistanceHistory("wrong").size == 2)
                check(actual.evidence("wrong") == expected.evidence("wrong"))
                check(actual.evidence("wrong").single().languageAssisted && !actual.evidence("wrong").single().independentAssessment)
                check(actual.evidence("improved") == expected.evidence("improved"))
                check(actual.evidence("improved").single().independentAssessment)
                check(actual.evidence("improved").single().delayed == (days >= 1))
                check(actual.episodeHistory("episode") == expected.episodeHistory("episode"))
                check(actual.episodeHistory("episode").count { it.event is Event.InterventionRecorded } == 3)
                check(actual.hypotheses("episode").single().status == HypothesisStatus.INCONCLUSIVE)
                check(actual.latestFinding("episode") == EpisodeFinding.INCONCLUSIVE)
                check(actual.outstandingFollowUps().isEmpty())
                check(actual.safetyConcerns(pendingOnly = true) == expected.safetyConcerns(pendingOnly = true))
                check(actual.safetyConcerns(pendingOnly = true).single().flag.urgency == Urgency.HIGH_CONFIDENCE_CONCERN)
                check(actual.batches().last().occurredAt == start.plusSeconds(days * 86400))
            }
        }
    }
    listOf(WritePoint.AFTER_INSERT, WritePoint.AFTER_HEAD, WritePoint.BEFORE_COMMIT).forEach { point ->
        test("failure at $point rolls back response safety events metadata and endpoint together") {
            val p = path()
            val original = create(p).use { journal ->
                val e = safetySetup(journal); val before = e.batches()
                journal.fault = { if (it == point) throw SyntheticFailure() }
                rejects<SyntheticFailure> { e.execute("answer", Command.SubmitResponse(wrong)) }
                journal.fault = {}
                check(e.batches() == before && e.safetyConcerns().isEmpty())
                before
            }
            SQLiteJournal.open(p).use { journal ->
                check(journal.batches() == original)
                val result = engine(journal).execute("answer", Command.SubmitResponse(wrong))
                check(result.entries.size == 2 && result.entries.first().sequence == 4L)
            }
        }
    }
    test("lost acknowledgement invalidates connection and reopening resolves original command once") {
        val p = path()
        create(p).use { journal ->
            journal.fault = { if (it == WritePoint.AFTER_COMMIT) throw SyntheticFailure() }
            val failure = rejects<CommitOutcomeUnknownException> { engine(journal).execute("register", learner) }
            check(failure.commandId == "register")
            rejects<IllegalStateException> { journal.batches() }
        }
        SQLiteJournal.open(p).use { journal ->
            val original = journal.batches().single()
            check(journal.transact("register", learner, start.minusSeconds(1)) { error("Must not decide again") } == original)
            check(journal.batches().size == 1)
        }
    }
    test("failed callbacks empty events and policy-inconsistent events append nothing") {
        val p = path()
        create(p).use { journal ->
            rejects<SyntheticFailure> { journal.transact("register", learner, start) { throw SyntheticFailure() } }
            rejects<IllegalArgumentException> { journal.transact("register", learner, start) { emptyList() } }
            rejects<IllegalArgumentException> { journal.transact("register", learner, start) {
                listOf(Event.LearnerRegistered(FictionalLearner("fictional-b", "Fictional B")))
            } }
            check(journal.batches().isEmpty())
        }
        SQLiteJournal.open(p).use { check(it.batches().isEmpty()) }
    }
    test("strict Unicode and oversized complete batch reject without truncation or partial evidence") {
        val p = path()
        create(p).use { journal ->
            val e = safetySetup(journal); val before = e.batches()
            listOf("Synthetic \uD800", "S".repeat(WireCodec.MAX_BYTES / 2 + 1)).forEachIndexed { index, answer ->
                val command = Command.SubmitResponse(wrong.copy(answer = answer))
                if (index == 1) {
                    check(WireCodec.encodeCommand(command).size < WireCodec.MAX_BYTES)
                    check(Policy.decide(command, e.history(), start).size == 2)
                }
                val failure = rejects<IllegalArgumentException> { e.execute("answer", command) }
                if (index == 1) check(failure.stackTrace.any { it.className == "pat.storage.WireCodec" && it.methodName == "bytes" } &&
                    failure.message?.contains("size limit") == true)
                check(e.batches() == before && e.safetyConcerns().isEmpty())
            }
        }
        SQLiteJournal.open(p).use { check(it.batches().size == 3) }
    }
    test("exact 16 MiB complete batch is accepted and one answer byte beyond rejects before INSERT") {
        val p = path()
        create(p).use { journal ->
            val e = safetySetup(journal)
            val before = e.batches()
            fun endpoint(): String {
                var value = ""
                raw(p) { c -> c.createStatement().use { s ->
                    s.executeQuery("SELECT batch_count,last_event_sequence,hex(head_digest) FROM journal_head").use { r ->
                        check(r.next()); value = "${r.getLong(1)}:${r.getLong(2)}:${r.getString(3)}"
                    }
                } }
                return value
            }
            val originalEndpoint = endpoint()
            var id = "boundary"
            fun candidate(answer: String): ClockedBatch {
                val command = Command.SubmitResponse(wrong.copy(answer = answer))
                val events = Policy.decide(command, before.flatMap { it.entries }, start)
                return ClockedBatch(ClockMode.SIMULATED, Batch(id, command, start,
                    events.mapIndexed { index, event -> Entry(4L + index, id, start, Policy.VERSION, event) }))
            }
            var baseSize = WireCodec.encodeBatch(candidate("S")).size
            // Answer occurs twice; command ID occurs three times. Select matching byte parity.
            if ((WireCodec.MAX_BYTES - baseSize) % 2 != 0) { id += "x"; baseSize = WireCodec.encodeBatch(candidate("S")).size }
            val length = 1 + (WireCodec.MAX_BYTES - baseSize) / 2
            val atLimit = candidate("S".repeat(length))
            val bytes = WireCodec.encodeBatch(atLimit)
            check(bytes.size == WireCodec.MAX_BYTES && WireCodec.decodeBatch(bytes) == atLimit)
            var inserted = false
            journal.fault = { if (it == WritePoint.AFTER_INSERT) inserted = true }
            val over = (atLimit.batch.command as Command.SubmitResponse).copy(response = wrong.copy(answer = "S".repeat(length + 1)))
            val failure = rejects<IllegalArgumentException> { e.execute(id, over) }
            check(failure.message?.contains("size limit") == true && !inserted)
            check(e.batches() == before && e.responses("fictional-a").isEmpty() && e.safetyConcerns().isEmpty())
            check(endpoint() == originalEndpoint)
            check(e.execute(id, atLimit.batch.command) == atLimit.batch && inserted)
        }
        SQLiteJournal.open(p).use { journal ->
            check(journal.batches().size == 4 && engine(journal).safetyConcerns().size == 1)
            check(payload(p, 4).size == WireCodec.MAX_BYTES)
        }
    }
    test("SQL classification recognizes only corruption families and preserves original causes") {
        listOf(11, 26, 267, 523, 779).forEach { code ->
            val original = SQLException("Synthetic integrity error", "synthetic", code)
            val classified = classifySQLiteFailure(original)
            check(classified is CorruptJournalException && classified.cause === original)
        }
        listOf(0, 1, 3, 5, 6, 8, 10, 13, 14, 19, 261, 1034).forEach { code ->
            val original = SQLException("Synthetic operational error", "synthetic", code)
            check(classifySQLiteFailure(original) === original)
        }
        val bug = NullPointerException("Synthetic programming error")
        check(classifySQLiteFailure(bug) === bug)
    }
    test("integrity code after COMMIT retains uncertain-outcome precedence and original cause") {
        val p = path()
        val original = SQLException("Synthetic lost acknowledgement", "synthetic", 11)
        create(p).use { journal ->
            journal.fault = { if (it == WritePoint.AFTER_COMMIT) throw original }
            val failure = rejects<CommitOutcomeUnknownException> { engine(journal).execute("register", learner) }
            check(failure.cause === original && failure.commandId == "register")
            rejects<IllegalStateException> { journal.batches() }
        }
        SQLiteJournal.open(p).use { check(it.batches().single().command == learner) }
    }
    test("stored payload mutation fails closed without rewriting the altered bytes") {
        val p = registered(); val changed = payload(p).toString(Charsets.UTF_8).replace("Fictional A", "Fictional Z").toByteArray(Charsets.UTF_8)
        replacePayload(p, changed)
        rejects<CorruptJournalException> { SQLiteJournal.open(p) }
        check(payload(p).contentEquals(changed))
    }
    listOf("batch_digest", "previous_digest").forEach { column ->
        test("$column corruption is rejected") {
            val p = registered(); corrupt(p) { execute(it, "UPDATE command_batches SET $column=zeroblob(32)") }
            rejects<CorruptJournalException> { SQLiteJournal.open(p) }
        }
    }
    test("endpoint and identity digest corruption are rejected") {
        val p = registered(); raw(p) { execute(it, "UPDATE journal_head SET head_digest=zeroblob(32)") }
        rejects<CorruptJournalException> { SQLiteJournal.open(p) }
        val q = registered(); corrupt(q) { execute(it, "UPDATE journal_identity SET identity_digest=zeroblob(32)") }
        rejects<CorruptJournalException> { SQLiteJournal.open(q) }
    }
    test("missing suffix and reordered batch metadata cannot masquerade as complete history") {
        val p = path(); create(p).use { safetySetup(it) }
        corrupt(p) { execute(it, "DELETE FROM command_batches WHERE batch_number=3") }
        rejects<CorruptJournalException> { SQLiteJournal.open(p) }
        val q = registered(); corrupt(q) { execute(it, "UPDATE command_batches SET batch_number=2") }
        rejects<CorruptJournalException> { SQLiteJournal.open(q) }
    }
    test("unsupported schema versions fail explicitly") {
        val p = registered(); raw(p) { execute(it, "PRAGMA user_version=2") }
        rejects<IncompatibleJournalException> { SQLiteJournal.open(p) }
        val q = registered(); corrupt(q) { execute(it, "UPDATE journal_identity SET schema_version=2") }
        rejects<IncompatibleJournalException> { SQLiteJournal.open(q) }
    }
    test("unsupported indexed format wire version policy and clock mode fail explicitly") {
        val p = registered(); corrupt(p) { execute(it, "UPDATE command_batches SET batch_format_version=2") }
        rejects<IncompatibleJournalException> { SQLiteJournal.open(p) }
        listOf("\"version\":\"1\"" to "\"version\":\"2\"", Policy.VERSION to "future-policy",
            "SIMULATED" to "FUTURE_CLOCK").forEach { (from, to) ->
            val q = registered(); val original = payload(q).toString(Charsets.UTF_8)
            check(from in original)
            replacePayload(q, original.replace(from, to).toByteArray(Charsets.UTF_8))
            rejects<IncompatibleJournalException> { SQLiteJournal.open(q) }
        }
        val q = registered(); corrupt(q) { execute(it, "UPDATE journal_identity SET clock_mode='FUTURE_CLOCK'") }
        rejects<IncompatibleJournalException> { SQLiteJournal.open(q) }
    }
    test("malformed and incomplete payloads fail closed") {
        listOf(byteArrayOf(0xc3.toByte(), 0x28), "{".toByteArray(), "[]".toByteArray()).forEach { bytes ->
            val p = registered(); replacePayload(p, bytes)
            rejects<CorruptJournalException> { SQLiteJournal.open(p) }
        }
    }
    test("ordinary SQL update deletion and replacement of history are blocked") {
        val p = registered(); val before = payload(p)
        raw(p) { connection ->
            listOf("UPDATE command_batches SET command_id='changed'", "DELETE FROM command_batches",
                "INSERT OR REPLACE INTO command_batches SELECT * FROM command_batches",
                "UPDATE journal_identity SET creator_build='changed'", "DELETE FROM journal_identity",
                "INSERT OR REPLACE INTO journal_identity SELECT * FROM journal_identity", "DELETE FROM journal_head").forEach {
                rejects<SQLException> { execute(connection, it) }
            }
        }
        check(payload(p).contentEquals(before))
        SQLiteJournal.open(p).use { check(it.batches().size == 1) }
    }
    test("missing guard or unexpected schema objects are detected") {
        val p = registered(); raw(p) { execute(it, "DROP TRIGGER command_batches_no_update") }
        rejects<CorruptJournalException> { SQLiteJournal.open(p) }
        val q = registered(); raw(q) { execute(it, "CREATE TABLE unexpected(value TEXT)") }
        rejects<CorruptJournalException> { SQLiteJournal.open(q) }
    }
    test("missing safety event is rejected by replay even with recomputed valid chain and endpoint") {
        val p = path()
        val identity = create(p).use { journal -> safetySetup(journal).execute("wrong", Command.SubmitResponse(wrong)); journal.identity }
        val original = WireCodec.decodeBatch(payload(p, 4))
        val omitted = original.copy(batch = original.batch.copy(entries = original.batch.entries.filterNot { it.event is Event.SafetyFlagRaised }))
        check(original.batch.entries.size == 2 && omitted.batch.entries.size == 1)
        val bytes = WireCodec.encodeBatch(omitted)
        corrupt(p) { connection ->
            val previous = connection.createStatement().use { it.executeQuery("SELECT previous_digest FROM command_batches WHERE batch_number=4").use { r -> check(r.next()); r.getBytes(1) } }
            val digest = ChecksumV1.batch(ChecksumV1.identity(identity), 4, 4, 1, 1, previous, bytes)
            connection.prepareStatement("UPDATE command_batches SET event_count=1, payload=?, batch_digest=? WHERE batch_number=4").use {
                it.setBytes(1, bytes); it.setBytes(2, digest); it.executeUpdate()
            }
            connection.prepareStatement("UPDATE journal_head SET last_event_sequence=4, head_digest=?").use { it.setBytes(1, digest); it.executeUpdate() }
        }
        rejects<CorruptJournalException> { SQLiteJournal.open(p) }
    }
    test("decoded output cannot mutate committed nested evidence") {
        val p = path(); create(p).use { history(it, 14) }
        SQLiteJournal.open(p).use { journal ->
            val batches = journal.batches()
            rejects<UnsupportedOperationException> { (batches as MutableList<Batch>).clear() }
            val response = (batches.first { it.command is Command.SubmitResponse }.command as Command.SubmitResponse).response
            rejects<UnsupportedOperationException> { (response.criteria as MutableList<CriterionResult>).clear() }
            rejects<UnsupportedOperationException> { (response.assistance.single().impacts as MutableList<AssistanceImpact>).clear() }
            check(journal.batches() == batches)
        }
    }
    test("separate journal instances observe committed state without stale sequence allocation") {
        val p = registered()
        SQLiteJournal.open(p).use { first -> SQLiteJournal.open(p).use { second ->
            engine(first).execute("b", Command.RegisterLearner(FictionalLearner("fictional-b", "Fictional B")))
            engine(second).execute("c", Command.RegisterLearner(FictionalLearner("fictional-c", "Fictional C")))
            check(first.batches() == second.batches())
            check(first.batches().last().entries.single().sequence == 3L)
        } }
    }
    test("busy BEGIN does not decide or append and the same command can be retried") {
        val p = registered()
        SQLiteJournal.open(p).use { journal ->
            val command = Command.RegisterLearner(FictionalLearner("fictional-b", "Fictional B"))
            raw(p) { blocker ->
                execute(blocker, "BEGIN IMMEDIATE")
                try {
                    rejects<JournalBusyException> { journal.transact("second", command, start) { error("Busy writer invoked callback") } }
                } finally { execute(blocker, "ROLLBACK") }
            }
            check(journal.batches().size == 1)
            check(engine(journal).execute("second", command).entries.single().sequence == 2L)
        }
    }
    test("busy COMMIT is explicitly rolled back and does not leave a partial response or held transaction") {
        val p = path()
        create(p).use { journal ->
            val e = safetySetup(journal); val before = e.batches()
            raw(p) { reader ->
                execute(reader, "BEGIN")
                reader.createStatement().use { it.executeQuery("SELECT * FROM journal_head").use { rows -> check(rows.next()) } }
                try {
                    rejects<JournalBusyException> { e.execute("answer", Command.SubmitResponse(wrong)) }
                } finally { execute(reader, "ROLLBACK") }
            }
            check(e.batches() == before && e.safetyConcerns().isEmpty())
            check(e.execute("answer", Command.SubmitResponse(wrong)).entries.size == 2)
        }
        SQLiteJournal.open(p).use { check(it.batches().size == 4) }
    }
    test("canonical bytes and NUL Unicode command identifiers are preserved without extra text restrictions") {
        val p = path(); val commandId = "\u0000Ω😀"
        val original = create(p).use { engine(it).execute(commandId, learner) }
        check(payload(p).contentEquals(WireCodec.encodeBatch(ClockedBatch(ClockMode.SIMULATED, original))))
        SQLiteJournal.open(p).use { journal ->
            check(journal.batches().single() == original)
            check(journal.transact(commandId, learner, start.minusSeconds(1)) { error("Retry called callback") } == original)
        }
    }
    test("caller mutation after submission cannot change input snapshots or persisted response lists") {
        val p = path()
        val criteria = wrong.criteria.toMutableList()
        create(p).use { journal ->
            val e = safetySetup(journal)
            e.execute("answer", Command.SubmitResponse(wrong.copy(criteria = criteria)))
            criteria.clear()
            check(e.responses("fictional-a").single().criteria == wrong.criteria)
        }
        SQLiteJournal.open(p).use { check(engine(it).responses("fictional-a").single() == wrong) }
    }
    test("real UTC action recorder supports actual observations without simulation advances") {
        val p = path()
        create(p, ClockMode.REAL_UTC).use { journal ->
            val before = Instant.now()
            val batch = ActionRecorder(journal).record("register") { learner }
            val after = Instant.now()
            check(!batch.occurredAt.isBefore(before) && !batch.occurredAt.isAfter(after))
        }
        SQLiteJournal.open(p).use { check(it.identity.mode == ClockMode.REAL_UTC && it.batches().size == 1) }
    }
    test("closed journal rejects further operations") {
        val journal = create(path()); journal.close(); journal.close()
        rejects<IllegalStateException> { journal.batches() }
        rejects<IllegalStateException> { engine(journal).execute("register", learner) }
    }
    processRecoveryTests(directory, ::test)
    println("SQLite journal tests: $passed passed, $failed failed. Fictional data only. Retained files: $directory")
    check(failed == 0) { "SQLite journal verification failed" }
}

private class SyntheticFailure : RuntimeException("Injected test failure")

private val recoveryAt = start.plusSeconds(61 * 86400)
private val recoveryCommand = Command.SubmitResponse(wrong.copy(
    id = "interrupted-response", question = Revision("synthetic-recovery", 1),
    familyId = "recovery-family", assistance = listOf(language)))

/** Child-only entry point: no acknowledgement is emitted until execute returns. */
object RecoveryWriter {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 3)
        val point = WritePoint.valueOf(args[1])
        SQLiteJournal.open(Path.of(args[0])).use { journal ->
            journal.fault = { reached ->
                if (reached == point) {
                    val signal = Path.of(args[2])
                    val stagedSignal = signal.resolveSibling(signal.fileName.toString() + ".staged")
                    Files.writeString(stagedSignal, "READY:$point")
                    Files.move(stagedSignal, signal, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    // The parent terminates this exact process. Never unwind/rollback here.
                    while (true) Thread.sleep(1000)
                }
            }
            EvidenceEngine(journal, LearningClock { recoveryAt }).execute("interrupted-command", recoveryCommand)
            error("Unexpected acknowledgement: boundary was not reached")
        }
    }
}

private fun endpoint(path: Path): List<String> {
    var result = emptyList<String>()
    raw(path) { c -> c.createStatement().use { s ->
        s.executeQuery("SELECT singleton, batch_count, last_event_sequence, hex(head_digest) FROM journal_head").use { r ->
            check(r.next())
            result = (1..4).map { r.getString(it) }
            check(!r.next())
        }
    } }
    return result
}

private fun processRecoveryTests(directory: Path, test: (String, () -> Unit) -> Unit) {
    listOf(WritePoint.AFTER_INSERT, WritePoint.AFTER_HEAD, WritePoint.AFTER_COMMIT).forEach { point ->
        test("actual writer termination at $point preserves and reconciles complete learning history") {
            val path = directory.resolve("process-$point.sqlite")
            val ready = directory.resolve("process-$point.ready")
            val log = directory.resolve("process-$point.log")
            val expected = history(InMemoryJournal(), 60)
            val identity = SQLiteJournal.create(path, ClockMode.SIMULATED, "synthetic-recovery", start).use {
                check(history(it, 60).batches() == expected.batches())
                it.identity
            }
            val beforeHead = endpoint(path)
            val expectedBatch = EvidenceEngine.replay(expected.batches(), LearningClock { recoveryAt })
                .execute("interrupted-command", recoveryCommand)
            val full = expected.batches() + expectedBatch
            val child = ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-cp", System.getProperty("java.class.path"), "pat.storage.RecoveryWriter",
                path.toString(), point.name, ready.toString()
            ).redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30)
                while (!Files.exists(ready) && child.isAlive && System.nanoTime() < deadline) Thread.sleep(20)
                check(Files.exists(ready) && child.isAlive) { "Child did not reach $point; see $log" }
                check(Files.readString(ready) == "READY:$point")
                // AFTER_COMMIT hook is reached only after SQL COMMIT returns; a separate
                // reader additionally proves the committed batch is externally visible.
                if (point == WritePoint.AFTER_COMMIT) {
                    SQLiteJournal.open(path).use { check(it.batches() == full && it.identity == identity) }
                }
                child.destroyForcibly()
                check(child.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) { "Child termination timed out" }
                check(child.exitValue() != 0)
            } finally {
                if (child.isAlive) {
                    child.destroyForcibly()
                    check(child.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) { "Child cleanup timed out" }
                }
            }
            SQLiteJournal.open(path).use { journal ->
                check(journal.identity == identity)
                val committed = point == WritePoint.AFTER_COMMIT
                check(journal.batches() == if (committed) full else expected.batches())
                if (!committed) check(endpoint(path) == beforeHead)
                val recoveredHead = endpoint(path)
                val retry = EvidenceEngine(journal, LearningClock { recoveryAt }).execute("interrupted-command", recoveryCommand)
                check(retry == expectedBatch && journal.batches() == full)
                if (committed) check(endpoint(path) == recoveredHead)
                val afterRetry = endpoint(path)
                check(journal.transact("interrupted-command", recoveryCommand, start) { error("Duplicate callback") } == expectedBatch)
                rejects<IllegalArgumentException> {
                    journal.transact("interrupted-command", recoveryCommand.copy(response = recoveryCommand.response.copy(answer = "Conflicting synthetic answer")), recoveryAt) { error("Conflict callback") }
                }
                check(journal.batches() == full && endpoint(path) == afterRetry)
                val actual = EvidenceEngine.replay(journal.batches(), LearningClock { recoveryAt })
                val reference = EvidenceEngine.replay(full, LearningClock { recoveryAt })
                check(actual.history() == reference.history())
                check(actual.history().map { it.sequence } == (1L..actual.history().size.toLong()).toList())
                check(actual.assistanceHistory("wrong") == expected.assistanceHistory("wrong"))
                check(actual.evidence("wrong") == expected.evidence("wrong"))
                check(actual.evidence("wrong").single().languageAssisted)
                check(!actual.evidence("wrong").single().independentAssessment)
                check(actual.evidence("improved") == expected.evidence("improved"))
                check(actual.evidence("improved").single().eligibleIndependentSuccess)
                check(actual.episodeHistory("episode") == expected.episodeHistory("episode"))
                check(actual.episodeHistory("episode").count { it.event is Event.InterventionRecorded } == 3)
                check(actual.outstandingFollowUps().isEmpty())
                check(actual.safetyConcerns(pendingOnly = true) == reference.safetyConcerns(pendingOnly = true))
                check(actual.safetyConcerns(pendingOnly = true).size == 2)
                check(actual.evidence("interrupted-response").single().languageAssisted)
                check(!actual.evidence("interrupted-response").single().independentAssessment)
                check(actual.batches().last().occurredAt == recoveryAt)
                check(afterRetry[1].toLong() == full.size.toLong())
                check(afterRetry[2].toLong() == actual.history().size.toLong())
            }
            SQLiteJournal.open(path).use { check(it.batches() == full && it.identity == identity) }
        }
    }
}
