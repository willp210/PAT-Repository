package pat.storage

import pat.core.*
import java.time.Instant

internal val at: Instant = Instant.parse("2026-01-01T00:00:00.123456789Z")
internal val target = Target(Revision("synthetic-objective", 1), Dimension.APPLICATION, "synthetic-criterion")
internal val actor = Actor(ActorKind.REVIEWER, "fictional-reviewer")
internal val help = Assistance(AssistanceKind.LANGUAGE, Revision("synthetic-resource", 2), at,
    listOf(AssistanceImpact(target, CriterionRelevance.MAY_REVEAL_ANSWER)), at, AssistancePhase.DURING_ASSESSMENT)
internal val response = Response("synthetic-response", "fictional-a", Revision("synthetic-question", 3), "synthetic-family",
    "Synthetic answer: \"A\"\nΩ 😀", Confidence.OMITTED, ResponseFormat.SELECTED_WITH_REASON,
    listOf(CriterionResult(target, Result.INCORRECT, Revision("synthetic-rubric", 4))), listOf(help),
    Familiarity.NEW_VARIANT_KNOWN_FAMILY, null, AssessmentPurpose.PRACTICE)

internal fun commandCatalog(): List<Command> = listOf(
    Command.RegisterLearner(FictionalLearner("fictional-a", "Fictional A")),
    Command.RegisterReviewer(FictionalReviewer("fictional-reviewer", ReviewerRole.SUBJECT_MATTER_EXPERT)),
    Command.DesignateSafety(SafetyDesignation("designation", target, true, actor.id, "Synthetic rationale")),
    Command.SubmitResponse(response),
    Command.RecordFeedback(response.id, Revision("feedback", 1)),
    Command.RecordPostFeedbackAssistance("post", response.id, help.copy(phase = AssistancePhase.AFTER_FEEDBACK)),
    Command.ReviewSafety("flag", actor.id, SafetyDisposition.INVESTIGATING, "Review only"),
    Command.OpenEpisode("episode", response.learnerId, target, listOf("r-first", response.id)),
    Command.SuggestCause("hypothesis", "episode", HypothesisKind.UNKNOWN, actor, listOf("support"), listOf("contrary"), "Unknown cause", "Synthetic only", "Uncertain"),
    Command.ReviewHypothesis("hypothesis", actor.id, HypothesisStatus.INCONCLUSIVE, listOf("support"), listOf("contrary"), "No diagnosis", "Unknown", "Review rationale"),
    Command.RecordIntervention("intervention", "episode", InterventionType.BREAK, InterventionStage.OFFERED, actor, null, "Optional break"),
    Command.PauseAndRotate("pause", "episode", actor, "Reported difficulty", "Different synthetic task", listOf("r-first", response.id), listOf("i-first", "intervention")),
    Command.PlanFollowUp("plan", "pause", at.plusSeconds(86_400), "Verification", "new-family", "Experimental follow-up", null),
    Command.RecordOutcome("outcome", "plan", listOf("r-first", response.id), "Observed result, not causation"),
    Command.ReviewEpisode("episode", actor.id, EpisodeFinding.INCONCLUSIVE, listOf("r-first", response.id), "Review finding only")
)

internal fun eventCatalog(): List<Event> = commandCatalog().map { command -> when (command) {
    is Command.RegisterLearner -> Event.LearnerRegistered(command.learner)
    is Command.RegisterReviewer -> Event.ReviewerRegistered(command.reviewer)
    is Command.DesignateSafety -> Event.SafetyDesignated(command.designation)
    is Command.SubmitResponse -> Event.ResponseRecorded(command.response)
    is Command.RecordFeedback -> Event.FeedbackRecorded(command)
    is Command.RecordPostFeedbackAssistance -> Event.PostFeedbackAssistanceRecorded(command)
    is Command.ReviewSafety -> Event.SafetyReviewed(command)
    is Command.OpenEpisode -> Event.EpisodeOpened(command)
    is Command.SuggestCause -> Event.CauseSuggested(command)
    is Command.ReviewHypothesis -> Event.HypothesisReviewed(command)
    is Command.RecordIntervention -> Event.InterventionRecorded(command)
    is Command.PauseAndRotate -> Event.RotationRecorded(command, target)
    is Command.PlanFollowUp -> Event.FollowUpPlanned(command, target)
    is Command.RecordOutcome -> Event.OutcomeRecorded(command)
    is Command.ReviewEpisode -> Event.EpisodeReviewed(command)
} } + Event.SafetyFlagRaised("flag", response.learnerId, response.id, target, "designation", Urgency.HIGH_CONFIDENCE_CONCERN, "Investigation only")

internal fun registrationBatch(mode: ClockMode): ClockedBatch {
    val command = Command.RegisterLearner(FictionalLearner("fictional-a", "Fictional A"))
    return ClockedBatch(mode, Batch("command-1", command, at,
        listOf(Entry(1, "command-1", at, Policy.VERSION, Event.LearnerRegistered(command.learner)))))
}
