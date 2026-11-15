package pat.core

import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val start: Instant = Instant.parse("2026-01-01T00:00:00Z")
private const val a = "fictional-a"
private const val b = "fictional-b"
private const val c = "fictional-c"
private const val reviewer = "fictional-instructor"
private val targets = Dimension.entries.associateWith { Target(Revision("synthetic-vrs-objective", 1), it, "synthetic-${it.name}") }
private val application = targets.getValue(Dimension.APPLICATION)
private val rote = targets.getValue(Dimension.ROTE)

private fun assistance(
    kind: AssistanceKind, resource: Revision, usedAt: Instant? = start,
    phase: AssistancePhase? = if (usedAt == null) null else AssistancePhase.DURING_ASSESSMENT,
    relevance: CriterionRelevance = CriterionRelevance.UNKNOWN,
    impacts: List<AssistanceImpact> = listOf(AssistanceImpact(application, relevance))
) = Assistance(kind, resource, start, impacts, usedAt, phase)

private class Fixture {
    val clock = SimulatedClock(start)
    val engine = EvidenceEngine(InMemoryJournal(), clock)
    private var next = 0
    init {
        listOf(a, b, c).forEach { send(Command.RegisterLearner(FictionalLearner(it, "Fictional ${it.takeLast(1).uppercase()}"))) }
        send(Command.RegisterReviewer(FictionalReviewer(reviewer, ReviewerRole.INSTRUCTOR)))
    }
    fun send(command: Command): Batch = engine.execute("command-${++next}", command)
    fun designate(id: String = "designation-1", target: Target = application, critical: Boolean = true) =
        send(Command.DesignateSafety(SafetyDesignation(id, target, critical, reviewer, "Synthetic review designation")))
    fun response(
        id: String, learner: String = a, target: Target = application, result: Result = Result.CORRECT,
        confidence: Confidence = Confidence.CONFIDENT, family: String = "family-$id",
        question: Revision = Revision("question-$id", 1), assistance: List<Assistance> = emptyList(),
        exposure: Instant? = start.minusSeconds(172_800), familiarity: Familiarity = Familiarity.NEW_FAMILY,
        purpose: AssessmentPurpose = AssessmentPurpose.INDEPENDENT_ASSESSMENT
    ) = Response(id, learner, question, family, "Synthetic selection", confidence, ResponseFormat.SELECTED_WITH_REASON,
        listOf(CriterionResult(target, result, Revision("synthetic-rubric", 1))), assistance, familiarity, exposure, purpose)
    fun submit(response: Response) = send(Command.SubmitResponse(response))
    fun episode(id: String = "episode-1", learner: String = a, target: Target = application, responses: List<String> = emptyList()) =
        send(Command.OpenEpisode(id, learner, target, responses))
    fun intervention(stage: InterventionStage, id: String = "intervention-1", episode: String = "episode-1", type: InterventionType = InterventionType.WORKED_EXAMPLE) =
        send(Command.RecordIntervention(id, episode, type, stage, Actor(ActorKind.REVIEWER, reviewer), Revision("synthetic-example", 1), "Synthetic intervention"))
    fun pause(id: String = "pause-1", evidence: List<String> = emptyList(), interventions: List<String> = emptyList()) =
        send(Command.PauseAndRotate(id, "episode-1", Actor(ActorKind.LEARNER, a), "Learner requested a pause; cause unknown", "Another synthetic objective", evidence, interventions))
    fun plan(id: String = "plan-1", replaces: String? = null) = send(Command.PlanFollowUp(id, "pause-1", clock.now().plusSeconds(86_400), "Independent verification", "new-family", "Experimental next-day follow-up", replaces))
}

private inline fun <reified T : Throwable> rejects(block: () -> Unit) {
    try { block() } catch (error: Throwable) {
        check(error is T) { "Expected ${T::class.simpleName}, got $error" }
        return
    }
    error("Expected ${T::class.simpleName}")
}

private fun fictionalHistory(): Fixture {
    val f = Fixture()
    f.designate()
    // A: supported acquisition, then independent delayed evidence.
    f.submit(f.response("a-guided", assistance = listOf(assistance(AssistanceKind.WORKED_EXAMPLE, Revision("example", 1))), exposure = start))
    f.clock.advanceDays(1)
    f.submit(f.response("a-delayed", exposure = start))
    // B: historical success, then a 90-day gap and targeted rebuilding history.
    f.submit(f.response("b-history", learner = b))
    f.clock.advanceDays(90)
    f.submit(f.response("b-return", learner = b, result = Result.INCORRECT))
    f.episode("b-episode", b, responses = listOf("b-history", "b-return"))
    f.send(Command.SuggestCause("b-hypothesis", "b-episode", HypothesisKind.APPLICATION_DIFFICULTY,
        Actor(ActorKind.REVIEWER, reviewer), listOf("b-return"), listOf("b-history"), "Investigate; not a diagnosed cause"))
    // C: strong synthetic evidence and an isolated error; success does not erase review.
    f.submit(f.response("c-history-1", learner = c))
    f.clock.advanceDays(14)
    f.submit(f.response("c-history-2", learner = c))
    f.submit(f.response("c-slip", learner = c, result = Result.INCORRECT))
    f.clock.advanceDays(1)
    f.submit(f.response("c-verification", learner = c))
    f.clock.advanceDays(180)
    return f
}

fun main() {
    var passed = 0
    fun test(name: String, block: () -> Unit) {
        try { block(); passed++; println("PASS $name") }
        catch (error: Throwable) { throw AssertionError("FAIL $name", error) }
    }

    test("single safety error commits original response and high-confidence review atomically") {
        val f = Fixture(); f.designate()
        val r = f.response("incorrect", result = Result.INCORRECT)
        val batch = f.submit(r)
        check(batch.entries.size == 2)
        check(batch.entries.all { it.occurredAt == start && it.policyVersion == Policy.VERSION })
        val concern = f.engine.safetyConcerns(a, pendingOnly = true).single()
        check(concern.response == r && concern.designation.id == "designation-1")
        check(concern.flag.urgency == Urgency.HIGH_CONFIDENCE_CONCERN)
        check(f.engine.history().none { it.event is Event.EpisodeReviewed })
    }
    test("safety error flags at every confidence level including omission and with assistance") {
        Confidence.entries.forEach { confidence ->
            val f = Fixture(); f.designate()
            f.submit(f.response("error", result = Result.INCORRECT, confidence = confidence,
                assistance = listOf(assistance(AssistanceKind.LANGUAGE, Revision("glossary", 1)))))
            val flag = f.engine.safetyConcerns().single().flag
            check((flag.urgency == Urgency.HIGH_CONFIDENCE_CONCERN) == (confidence == Confidence.CONFIDENT))
        }
    }
    test("correct, unassessed, and noncritical criteria produce no safety flags") {
        val f = Fixture(); f.designate()
        f.submit(f.response("correct")); f.submit(f.response("unassessed", result = Result.NOT_ASSESSED))
        f.submit(f.response("other-dimension", target = rote, result = Result.INCORRECT))
        check(f.engine.safetyConcerns().isEmpty())
    }
    test("criterion-level errors do not fail or promote other instructional dimensions") {
        val f = Fixture(); f.designate()
        val r = f.response("mixed").copy(criteria = Dimension.entries.map { dimension ->
            CriterionResult(targets.getValue(dimension), if (dimension == Dimension.APPLICATION) Result.INCORRECT else Result.CORRECT, Revision("rubric", 1))
        })
        f.submit(r)
        check(f.engine.safetyConcerns().single().flag.target == application)
        check(f.engine.evidence(r.id).count { it.result == Result.CORRECT } == 3)
    }
    test("retry is idempotent across clock advance and rejects changed input") {
        val f = Fixture(); f.designate()
        val command = Command.SubmitResponse(f.response("retry", result = Result.INCORRECT))
        val original = f.engine.execute("stable-command", command)
        f.clock.advanceDays(1)
        check(f.engine.execute("stable-command", command) == original)
        check(f.engine.safetyConcerns().size == 1)
        rejects<IllegalArgumentException> { f.engine.execute("stable-command", command.copy(response = command.response.copy(answer = "Different"))) }
        rejects<IllegalArgumentException> { f.submit(command.response) }
    }
    test("later success and safety designation revision preserve original concern") {
        val f = Fixture(); f.designate()
        f.submit(f.response("error", result = Result.INCORRECT))
        val original = f.engine.safetyConcerns().single()
        f.designate("designation-2", critical = false)
        f.clock.advanceDays(1); f.submit(f.response("verification"))
        f.submit(f.response("later-error", result = Result.INCORRECT))
        check(f.engine.safetyConcerns(pendingOnly = true).single() == original)
        f.send(Command.ReviewSafety(original.flag.id, reviewer, SafetyDisposition.INVESTIGATING, "Check ambiguity"))
        check(f.engine.safetyConcerns(pendingOnly = true).size == 1)
        f.send(Command.ReviewSafety(original.flag.id, reviewer, SafetyDisposition.CLOSED_CONTENT_PROBLEM, "Synthetic item rejected"))
        check(f.engine.safetyConcerns(pendingOnly = true).isEmpty())
        check(f.engine.safetyConcerns().single().reviews.size == 2)
    }
    test("new objective revision does not inherit an old safety designation silently") {
        val f = Fixture(); f.designate()
        f.submit(f.response("new-revision", target = application.copy(objective = Revision(application.objective.id, 2)), result = Result.INCORRECT))
        check(f.engine.safetyConcerns().isEmpty())
    }
    test("language observations and competing hypotheses do not diagnose aviation deficiency") {
        val f = Fixture()
        f.submit(f.response("language-error", result = Result.INCORRECT, assistance = listOf(assistance(AssistanceKind.LANGUAGE, Revision("language-resource", 1)))))
        f.episode(responses = listOf("language-error"))
        listOf(HypothesisKind.LANGUAGE_COMPREHENSION, HypothesisKind.QUESTION_QUALITY, HypothesisKind.UNKNOWN).forEach { kind ->
            f.send(Command.SuggestCause("hypothesis-$kind", "episode-1", kind, Actor(ActorKind.LEARNER, a), listOf("language-error"), emptyList(), "Reported possibility only"))
        }
        val e = f.engine.evidence("language-error").single()
        check(e.languageAssisted && !e.subjectAssisted && !e.eligibleIndependentSuccess)
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.OBSERVED_DIFFICULTY)
        check(f.engine.episodeHistory("episode-1").count { it.event is Event.CauseSuggested } == 3)
    }
    test("guessing, subject help, uncertainty, and unknown delay cannot qualify as independent successes") {
        val f = Fixture()
        val cases = listOf(
            f.response("guess", confidence = Confidence.GUESSING),
            f.response("unsure", confidence = Confidence.UNSURE),
            f.response("hint", assistance = listOf(assistance(AssistanceKind.SUBJECT_HINT, Revision("hint", 1)))),
            f.response("unknown-delay", exposure = null),
            f.response("immediate", exposure = start)
        )
        cases.forEach { f.submit(it); check(!f.engine.evidence(it.id).single().eligibleIndependentSuccess) }
        f.clock.advanceDays(1) // The preceding attempts are now known retrieval encounters.
        f.submit(f.response("omitted", confidence = Confidence.OMITTED))
        check(f.engine.evidence("omitted").single().eligibleIndependentSuccess)
    }
    test("familiar questions and known families are detected despite novelty claims") {
        val f = Fixture(); val first = f.response("first", family = "shared")
        f.submit(first)
        f.submit(f.response("repeat", question = first.question, family = "shared"))
        f.submit(f.response("variant", family = "shared"))
        check(f.engine.evidence("repeat").single().familiarity == Familiarity.FAMILIAR_ITEM)
        check(f.engine.evidence("variant").single().familiarity == Familiarity.NEW_VARIANT_KNOWN_FAMILY)
        check(!f.engine.evidence("variant").single().eligibleIndependentSuccess)
    }
    test("correct conclusion does not automatically provide understanding evidence") {
        val f = Fixture()
        f.submit(f.response("conclusion", target = rote))
        check(f.engine.evidence("conclusion").map { it.target.dimension } == listOf(Dimension.ROTE))
        f.submit(f.response("bad-reason", target = targets.getValue(Dimension.UNDERSTANDING), result = Result.INCORRECT))
        check(f.engine.evidence("bad-reason").single().result == Result.INCORRECT)
    }
    test("pause without a failed response and repeated rotations add no failures") {
        val f = Fixture(); f.episode(); f.pause(); f.pause("pause-2")
        check(f.engine.responses(a).isEmpty())
        check(f.engine.safetyConcerns().isEmpty())
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.OBSERVED_DIFFICULTY)
        check(f.engine.episodeHistory("episode-1").count { it.event is Event.RotationRecorded } == 2)
        check(f.engine.rotationsAwaitingFollowUp().size == 2)
    }
    test("intervention lifecycle, superseded plans, and delayed outcomes preserve complete history") {
        val f = Fixture(); f.designate()
        f.submit(f.response("prior-error", result = Result.INCORRECT)); f.episode(responses = listOf("prior-error"))
        InterventionStage.entries.forEach { f.intervention(it) }
        f.pause(evidence = listOf("prior-error"), interventions = listOf("intervention-1")); f.plan()
        check(f.engine.rotationsAwaitingFollowUp().isEmpty())
        f.plan("plan-2", "plan-1")
        f.clock.advanceDays(1)
        check(f.engine.outstandingFollowUps().single().plan.id == "plan-2")
        f.submit(f.response("return", exposure = null))
        check(f.engine.evidence("return").single().delayed)
        f.send(Command.RecordOutcome("outcome", "plan-2", listOf("return"), "Delayed independent alternate response; association only"))
        check(f.engine.outstandingFollowUps().isEmpty())
        val timeline = f.engine.episodeHistory("episode-1")
        check(timeline.count { it.event is Event.InterventionRecorded } == 3)
        check(timeline.count { it.event is Event.FollowUpPlanned } == 2)
        check(timeline.any { (it.event as? Event.ResponseRecorded)?.response?.id == "prior-error" })
        check(timeline.any { (it.event as? Event.ResponseRecorded)?.response?.id == "return" })
        check(f.engine.safetyConcerns(pendingOnly = true).size == 1)
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.OBSERVED_DIFFICULTY)
    }
    test("same-session recovery after intervention remains supported/immediate evidence") {
        val f = Fixture(); f.episode()
        InterventionStage.entries.forEach { f.intervention(it) }
        f.submit(f.response("immediate-recovery", exposure = start.minusSeconds(172_800)))
        check(!f.engine.evidence("immediate-recovery").single().delayed)
    }
    test("incorrect independent reasoning is preserved separately from a correct conclusion") {
        val f = Fixture()
        val understanding = targets.getValue(Dimension.UNDERSTANDING)
        f.designate(target = understanding)
        f.submit(f.response("answer-and-reason", target = rote).copy(criteria = listOf(
            CriterionResult(rote, Result.CORRECT, Revision("conclusion-rubric", 1)),
            CriterionResult(understanding, Result.INCORRECT, Revision("reasoning-rubric", 1))
        )))
        check(f.engine.evidence("answer-and-reason").map { it.result } == listOf(Result.CORRECT, Result.INCORRECT))
        check(f.engine.safetyConcerns().single().flag.target == understanding)
    }
    test("episode resolution remains independent from safety review and keeps interventions") {
        val f = Fixture(); f.designate()
        f.submit(f.response("error", result = Result.INCORRECT)); f.episode(responses = listOf("error"))
        f.intervention(InterventionStage.OFFERED)
        f.send(Command.ReviewEpisode("episode-1", reviewer, EpisodeFinding.RESOLVED, listOf("error"), "Fictional review disposition"))
        check(f.engine.unresolvedEpisodes(a).isEmpty())
        check(f.engine.episodeHistory("episode-1").any { it.event is Event.InterventionRecorded })
        check(f.engine.safetyConcerns(pendingOnly = true).size == 1)
    }
    test("missed follow-up after 90 and 180 days remains unassessed, not a failed response") {
        val f = Fixture(); f.submit(f.response("history")); f.episode(responses = listOf("history")); f.pause(); f.plan()
        val before = f.engine.history()
        f.clock.advanceDays(90)
        check(f.engine.outstandingFollowUps().size == 1 && f.engine.history() == before)
        f.clock.advanceDays(90)
        check(f.engine.outstandingFollowUps().size == 1 && f.engine.history() == before)
        check(f.engine.responses(a).single().criteria.single().result == Result.CORRECT)
    }
    test("confirmed findings require an explicit registered reviewer and remain revisable") {
        val f = Fixture(); f.submit(f.response("e1", result = Result.INCORRECT)); f.episode(responses = listOf("e1"))
        f.clock.advanceDays(1); f.submit(f.response("e2", result = Result.INCORRECT))
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.OBSERVED_DIFFICULTY)
        val review = Command.ReviewEpisode("episode-1", reviewer, EpisodeFinding.CONFIRMED_DEFICIENCY, listOf("e1", "e2"), "Fictional instructor decision, not engine diagnosis")
        rejects<IllegalArgumentException> { f.send(review.copy(reviewerId = "unknown")) }
        f.send(review)
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.CONFIRMED_DEFICIENCY)
        f.send(review.copy(finding = EpisodeFinding.INCONCLUSIVE, rationale = "Reviewer reconsidered item ambiguity"))
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.INCONCLUSIVE)
        check(f.engine.episodeHistory("episode-1").count { it.event is Event.EpisodeReviewed } == 2)
    }
    test("invalid references and cross-learner evidence reject the entire transaction") {
        val f = Fixture(); f.submit(f.response("b-only", learner = b)); f.episode()
        val before = f.engine.batches()
        rejects<IllegalArgumentException> { f.pause(evidence = listOf("missing")) }
        rejects<IllegalArgumentException> { f.pause(evidence = listOf("b-only")) }
        rejects<IllegalArgumentException> { f.intervention(InterventionStage.COMPLETED) }
        check(f.engine.batches() == before)
    }
    test("follow-up cannot use old evidence or silently overwrite an existing plan") {
        val f = Fixture(); f.submit(f.response("old")); f.episode(); f.pause(); f.plan()
        val before = f.engine.batches()
        rejects<IllegalArgumentException> { f.plan("replacement-without-link") }
        rejects<IllegalArgumentException> { f.send(Command.RecordOutcome("outcome", "plan-1", listOf("old"), "Invalid old result")) }
        check(f.engine.batches() == before)
    }
    test("committed evidence is protected from mutable input and output collections") {
        val f = Fixture()
        val criteria = mutableListOf(CriterionResult(application, Result.INCORRECT, Revision("rubric", 1)))
        f.submit(f.response("immutable").copy(criteria = criteria))
        criteria.clear()
        check(f.engine.responses(a).single().criteria.size == 1)
        rejects<UnsupportedOperationException> { (f.engine.responses(a).single().criteria as MutableList).clear() }
        rejects<UnsupportedOperationException> { (f.engine.history() as MutableList).clear() }
    }
    test("full synthetic histories replay identically and time does not fabricate events") {
        val first = fictionalHistory(); val second = fictionalHistory()
        check(first.engine.batches() == second.engine.batches())
        val replayed = EvidenceEngine.replay(first.engine.batches(), first.clock)
        check(replayed.history() == first.engine.history())
        check(replayed.safetyConcerns() == first.engine.safetyConcerns())
        check(replayed.episodeHistory("b-episode") == first.engine.episodeHistory("b-episode"))
        check(!replayed.evidence("a-guided").single().eligibleIndependentSuccess)
        check(replayed.evidence("a-delayed").single().eligibleIndependentSuccess)
        check(replayed.safetyConcerns(c, pendingOnly = true).size == 1)
        check(replayed.episodes(a).isEmpty())
    }
    test("tampered, duplicate, and unsupported-policy journals are rejected") {
        val f = Fixture(); val original = f.engine.batches()
        val first = original.first()
        val tampered = first.copy(entries = first.entries.map { it.copy(sequence = 999) })
        rejects<IllegalArgumentException> { EvidenceEngine.replay(listOf(tampered) + original.drop(1), f.clock) }
        rejects<IllegalArgumentException> { EvidenceEngine.replay(original + original.last(), f.clock) }
        val unsupported = first.copy(entries = first.entries.map { it.copy(policyVersion = "unknown") })
        rejects<IllegalArgumentException> { EvidenceEngine.replay(listOf(unsupported), f.clock) }
    }
    test("backward clock and future exposure reject without rewriting history") {
        val f = Fixture(); val before = f.engine.batches()
        rejects<IllegalArgumentException> { f.submit(f.response("future", exposure = start.plusSeconds(1))) }
        rejects<IllegalArgumentException> { f.clock.advanceDays(-1) }
        val replay = EvidenceEngine.replay(before, LearningClock { start.minusSeconds(1) })
        rejects<IllegalArgumentException> { replay.execute("backward", Command.SubmitResponse(f.response("backward"))) }
        check(replay.batches() == before)
    }
    test("concurrent identical submissions commit exactly once") {
        val f = Fixture(); f.designate()
        val command = Command.SubmitResponse(f.response("concurrent", result = Result.INCORRECT))
        val pool = Executors.newFixedThreadPool(4)
        val gate = CountDownLatch(1)
        try {
            val tasks = (1..8).map { pool.submit<Batch> { gate.await(); f.engine.execute("one-command", command) } }
            gate.countDown()
            val batches = tasks.map { it.get(10, TimeUnit.SECONDS) }
            check(batches.distinct().size == 1)
            check(f.engine.responses(a).size == 1 && f.engine.safetyConcerns().size == 1)
        } finally { pool.shutdownNow() }
    }
    test("fictional profile boundary and reviewer registration are enforced") {
        val f = Fixture()
        rejects<IllegalArgumentException> { f.send(Command.RegisterLearner(FictionalLearner("real-id", "Real person"))) }
        rejects<IllegalArgumentException> { f.send(Command.DesignateSafety(SafetyDesignation("bad", application, true, "unregistered", "Reason"))) }
    }
    test("available resources are not used assistance and do not block independent evidence") {
        val f = Fixture()
        val available = assistance(AssistanceKind.LANGUAGE, Revision("glossary", 3), usedAt = null, relevance = CriterionRelevance.RELEVANT)
        f.submit(f.response("available-only", assistance = listOf(available)))
        val evidence = f.engine.evidence("available-only").single()
        check(!evidence.languageAssisted && !evidence.subjectAssisted && !evidence.answerRelevantAssistance)
        check(evidence.independentAssessment && evidence.eligibleIndependentSuccess)
        check(f.engine.assistanceHistory("available-only").single() == available)
    }
    test("actual language and subject help preserve timing, revision, phase, and independent exclusion") {
        listOf(AssistancePhase.BEFORE_SUBMISSION, AssistancePhase.DURING_ASSESSMENT).forEach { phase ->
            listOf(AssistanceKind.LANGUAGE, AssistanceKind.SUBJECT_HINT).forEach { kind ->
                val f = Fixture()
                val item = assistance(kind, Revision("resource", 4), phase = phase, relevance = CriterionRelevance.MAY_REVEAL_ANSWER)
                f.submit(f.response("used", assistance = listOf(item)))
                val evidence = f.engine.evidence("used").single()
                check(evidence.languageAssisted == (kind == AssistanceKind.LANGUAGE))
                check(evidence.subjectAssisted == (kind == AssistanceKind.SUBJECT_HINT))
                check(evidence.answerRelevantAssistance && !evidence.independentAssessment && !evidence.eligibleIndependentSuccess)
                check(f.engine.assistanceHistory("used").single() == item)
            }
        }
    }
    test("criterion relevance is explicit but even unrelated actual help cannot silently become unaided") {
        val f = Fixture()
        val impacts = listOf(AssistanceImpact(application, CriterionRelevance.RELEVANT), AssistanceImpact(rote, CriterionRelevance.UNRELATED))
        val item = assistance(AssistanceKind.LANGUAGE, Revision("support", 1), impacts = impacts)
        f.submit(f.response("multi", assistance = listOf(item)).copy(criteria = listOf(
            CriterionResult(application, Result.CORRECT, Revision("rubric", 1)),
            CriterionResult(rote, Result.CORRECT, Revision("rubric", 1))
        )))
        val evidence = f.engine.evidence("multi")
        check(evidence[0].answerRelevantAssistance && !evidence[1].answerRelevantAssistance)
        check(evidence.all { it.languageAssisted && !it.eligibleIndependentSuccess })
    }
    test("invalid assistance timing and missing or duplicate relevance reject atomically") {
        val f = Fixture(); f.designate()
        val item = assistance(AssistanceKind.LANGUAGE, Revision("support", 1))
        val invalid = listOf(
            item.copy(usedAt = null), item.copy(phase = null),
            item.copy(availableAt = start.plusSeconds(1)), item.copy(usedAt = start.minusSeconds(1)),
            item.copy(usedAt = start.plusSeconds(1)), item.copy(phase = AssistancePhase.AFTER_FEEDBACK),
            item.copy(impacts = emptyList()), item.copy(impacts = item.impacts + item.impacts)
        )
        val before = f.engine.batches()
        invalid.forEachIndexed { index, help ->
            rejects<IllegalArgumentException> { f.submit(f.response("invalid-$index", result = Result.INCORRECT, assistance = listOf(help))) }
        }
        check(f.engine.batches() == before && f.engine.safetyConcerns().isEmpty())
    }
    test("post-feedback assistance is append-only and changes future exposure, not submitted conditions") {
        val f = Fixture(); f.submit(f.response("original")); f.episode(responses = listOf("original"))
        val original = f.engine.evidence("original")
        f.clock.advanceDays(1)
        f.send(Command.RecordFeedback("original", Revision("explanation", 2)))
        val help = assistance(AssistanceKind.LANGUAGE, Revision("support", 5), usedAt = f.clock.now(), phase = AssistancePhase.AFTER_FEEDBACK, relevance = CriterionRelevance.RELEVANT)
        val command = Command.RecordPostFeedbackAssistance("post-help", "original", help)
        val batch = f.engine.execute("post-help-command", command)
        check(f.engine.execute("post-help-command", command) == batch)
        check(f.engine.responses(a).single().assistance.isEmpty())
        check(f.engine.evidence("original") == original)
        check(f.engine.assistanceHistory("original").single() == help)
        check(f.engine.episodeHistory("episode-1").any { it.event is Event.PostFeedbackAssistanceRecorded })
        f.clock.advanceSeconds(120)
        f.submit(f.response("after-help"))
        val next = f.engine.evidence("after-help").single()
        check(!next.delayed && next.lastInstructionalExposureAt == start.plusSeconds(86_400))
        check(next.independentAssessment && !next.languageAssisted)
    }
    test("post-feedback usage requires recorded feedback and cannot be backdated or embedded") {
        val f = Fixture(); f.submit(f.response("answer"))
        val command = Command.RecordPostFeedbackAssistance("post", "answer",
            assistance(AssistanceKind.LANGUAGE, Revision("support", 1), phase = AssistancePhase.AFTER_FEEDBACK))
        val before = f.engine.batches()
        rejects<IllegalArgumentException> { f.send(command) }
        check(f.engine.batches() == before)
        f.send(Command.RecordFeedback("answer", Revision("explanation", 1)))
        f.clock.advanceSeconds(1)
        rejects<IllegalArgumentException> { f.send(command) }
        rejects<IllegalArgumentException> { f.send(command.copy(assistance = command.assistance.copy(usedAt = null, phase = null))) }
        rejects<IllegalArgumentException> { f.send(Command.RecordFeedback("answer", Revision("explanation", 2))) }
    }
    test("two novel no-feedback assessments minutes apart remain independent but not separately delayed") {
        val f = Fixture(); f.submit(f.response("first-independent"))
        val first = f.engine.evidence("first-independent")
        f.clock.advanceSeconds(120); f.submit(f.response("second-independent"))
        val second = f.engine.evidence("second-independent").single()
        check(second.independentAssessment && second.familiarity == Familiarity.NEW_FAMILY)
        check(second.lastInstructionalExposureAt == start.minusSeconds(172_800))
        check(second.lastRetrievalAt == start && !second.delayed && !second.eligibleIndependentSuccess)
        check(f.engine.evidence("first-independent") == first)
        f.clock.advanceDays(1); f.submit(f.response("third-independent"))
        check(f.engine.evidence("third-independent").single().eligibleIndependentSuccess)
    }
    test("practice and unspecified attempts count as practice exposure even without feedback") {
        listOf(AssessmentPurpose.PRACTICE, AssessmentPurpose.UNSPECIFIED).forEach { purpose ->
            val f = Fixture(); f.submit(f.response("practice", purpose = purpose))
            check(!f.engine.evidence("practice").single().independentAssessment)
            f.clock.advanceSeconds(120); f.submit(f.response("new-scenario"))
            val evidence = f.engine.evidence("new-scenario").single()
            check(evidence.lastInstructionalExposureAt == start && evidence.lastRetrievalAt == start)
            check(!evidence.delayed && evidence.familiarity == Familiarity.NEW_FAMILY)
        }
    }
    test("corrective feedback resets instructional exposure at delivery rather than answer time") {
        val f = Fixture(); f.submit(f.response("error", result = Result.INCORRECT))
        f.clock.advanceDays(1); f.send(Command.RecordFeedback("error", Revision("correction", 1)))
        f.clock.advanceSeconds(60); f.submit(f.response("unfamiliar-scenario"))
        val e = f.engine.evidence("unfamiliar-scenario").single()
        check(e.lastRetrievalAt == start && e.lastInstructionalExposureAt == start.plusSeconds(86_400))
        check(!e.delayed && !e.eligibleIndependentSuccess && e.familiarity == Familiarity.NEW_FAMILY)
    }
    test("24-hour boundary applies to the latest retrieval and does not defeat family familiarity") {
        val f = Fixture(); val first = f.response("first", family = "shared")
        f.submit(first); f.clock.advanceSeconds(86_399); f.submit(f.response("too-soon"))
        check(!f.engine.evidence("too-soon").single().delayed)
        f.clock.advanceSeconds(86_400); f.submit(f.response("exactly-due"))
        check(f.engine.evidence("exactly-due").single().eligibleIndependentSuccess)
        f.clock.advanceDays(1); f.submit(f.response("familiar-after-delay", question = first.question, family = "shared"))
        val e = f.engine.evidence("familiar-after-delay").single()
        check(e.delayed && e.familiarity == Familiarity.FAMILIAR_ITEM && !e.eligibleIndependentSuccess)
    }
    test("objective-wide retrieval timing stays isolated by learner and objective revision") {
        val f = Fixture()
        f.submit(f.response("other-student", learner = b))
        f.submit(f.response("other-objective", target = application.copy(objective = Revision("other", 1))))
        f.submit(f.response("revision-two", target = application.copy(objective = Revision(application.objective.id, 2))))
        f.clock.advanceSeconds(120); f.submit(f.response("baseline"))
        check(f.engine.evidence("baseline").single().eligibleIndependentSuccess)
        f.clock.advanceSeconds(120); f.submit(f.response("different-dimension", target = rote))
        val e = f.engine.evidence("different-dimension").single()
        check(e.lastRetrievalAt == start.plusSeconds(120) && !e.delayed)
        check(e.target.dimension == Dimension.ROTE && e.independentAssessment)
    }
    test("unassessed criteria are not retrieval attempts but their feedback still supplies exposure") {
        val f = Fixture(); f.submit(f.response("unassessed", result = Result.NOT_ASSESSED))
        f.clock.advanceSeconds(60); f.submit(f.response("first-attempt"))
        check(f.engine.evidence("first-attempt").single().lastRetrievalAt == null)
        f.clock.advanceDays(1); f.send(Command.RecordFeedback("unassessed", Revision("explanation", 1)))
        f.clock.advanceSeconds(60); f.submit(f.response("after-explanation"))
        check(!f.engine.evidence("after-explanation").single().delayed)
    }
    test("individual hypotheses start unconfirmed and competing unknown causes remain separate") {
        val f = Fixture(); f.submit(f.response("error", result = Result.INCORRECT)); f.episode(responses = listOf("error"))
        listOf(HypothesisKind.LANGUAGE_COMPREHENSION, HypothesisKind.CONCEPTUAL_MISUNDERSTANDING, HypothesisKind.UNKNOWN).forEach { kind ->
            f.send(Command.SuggestCause("hyp-$kind", "episode-1", kind, Actor(ActorKind.LEARNER, a), listOf("error"), emptyList(), "Reported possibility"))
        }
        check(f.engine.hypotheses("episode-1").size == 3)
        check(f.engine.hypotheses("episode-1").all { it.status == HypothesisStatus.UNCONFIRMED && it.reviews.isEmpty() })
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.OBSERVED_DIFFICULTY)
    }
    test("hypothesis reviews preserve attribution, contrary evidence, uncertainty, and earlier interpretations") {
        val f = Fixture(); f.designate()
        f.submit(f.response("error", result = Result.INCORRECT)); f.episode(responses = listOf("error"))
        f.send(Command.SuggestCause("language", "episode-1", HypothesisKind.LANGUAGE_COMPREHENSION, Actor(ActorKind.LEARNER, a), listOf("error"), emptyList(), "Learner report"))
        f.clock.advanceDays(1); f.submit(f.response("contrary"))
        val review = Command.ReviewHypothesis("language", reviewer, HypothesisStatus.SUPPORTED, listOf("error"), listOf("contrary"), "No independent language assessment", "Tentative", "Investigate wording")
        f.send(review)
        check(f.engine.hypotheses("episode-1").single().status == HypothesisStatus.SUPPORTED)
        f.send(review.copy(status = HypothesisStatus.INCONCLUSIVE, rationale = "Contrary evidence remains unresolved"))
        val hypothesis = f.engine.hypotheses("episode-1").single()
        check(hypothesis.status == HypothesisStatus.INCONCLUSIVE && hypothesis.reviews.size == 2)
        check((hypothesis.reviews.first().event as Event.HypothesisReviewed).review == review)
        check(f.engine.latestFinding("episode-1") == EpisodeFinding.OBSERVED_DIFFICULTY)
        check(f.engine.safetyConcerns(pendingOnly = true).size == 1)
        check(f.engine.episodeHistory("episode-1").any { (it.event as? Event.ResponseRecorded)?.response?.id == "contrary" })
    }
    test("hypothesis review rejects unknown reviewers, unrelated evidence, and missing uncertainty") {
        val f = Fixture(); f.episode()
        f.send(Command.SuggestCause("unknown", "episode-1", HypothesisKind.UNKNOWN, Actor(ActorKind.LEARNER, a), emptyList(), emptyList(), "Cause unknown"))
        f.submit(f.response("other", learner = b))
        val review = Command.ReviewHypothesis("unknown", reviewer, HypothesisStatus.INCONCLUSIVE, emptyList(), emptyList(), "No evidence", "Unknown", "Await investigation")
        val before = f.engine.batches()
        listOf(review.copy(reviewerId = "unregistered"), review.copy(hypothesisId = "missing"), review.copy(supportingResponseIds = listOf("other")),
            review.copy(uncertainty = ""), review.copy(limitations = ""), review.copy(status = HypothesisStatus.UNCONFIRMED)).forEach {
            rejects<IllegalArgumentException> { f.send(it) }
        }
        check(f.engine.batches() == before && f.engine.hypotheses("episode-1").single().status == HypothesisStatus.UNCONFIRMED)
    }
    test("new nested metadata and hypothesis reviews are immutable, retryable, and replayable") {
        val f = Fixture()
        val impacts = mutableListOf(AssistanceImpact(application, CriterionRelevance.UNKNOWN))
        f.submit(f.response("error", result = Result.INCORRECT, assistance = listOf(assistance(AssistanceKind.LANGUAGE, Revision("support", 2), impacts = impacts))))
        impacts.clear()
        rejects<UnsupportedOperationException> { (f.engine.assistanceHistory("error").single().impacts as MutableList).clear() }
        f.episode(responses = listOf("error"))
        f.send(Command.SuggestCause("hyp", "episode-1", HypothesisKind.UNKNOWN, Actor(ActorKind.LEARNER, a), listOf("error"), emptyList(), "Cause unknown"))
        val refs = mutableListOf("error")
        val command = Command.ReviewHypothesis("hyp", reviewer, HypothesisStatus.INCONCLUSIVE, refs, emptyList(), "Synthetic evidence only", "High uncertainty", "Await investigation")
        val batch = f.engine.execute("review-retry", command)
        check(f.engine.execute("review-retry", command) == batch)
        refs.clear()
        val stored = (f.engine.hypotheses("episode-1").single().reviews.single().event as Event.HypothesisReviewed).review
        check(stored.supportingResponseIds == listOf("error"))
        rejects<UnsupportedOperationException> { (stored.supportingResponseIds as MutableList).clear() }
        f.send(Command.RecordFeedback("error", Revision("feedback", 1)))
        f.send(Command.RecordPostFeedbackAssistance("post", "error", assistance(AssistanceKind.SUBJECT_HINT, Revision("hint", 1), phase = AssistancePhase.AFTER_FEEDBACK)))
        val replay = EvidenceEngine.replay(f.engine.batches(), f.clock)
        check(replay.history() == f.engine.history())
        check(replay.assistanceHistory("error") == f.engine.assistanceHistory("error"))
        check(replay.hypotheses("episode-1") == f.engine.hypotheses("episode-1"))
        check(replay.evidence("error") == f.engine.evidence("error"))
    }
    println("$passed tests passed. Fictional data only; no persistence or network operations.")
}
