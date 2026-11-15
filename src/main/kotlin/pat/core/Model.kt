package pat.core

import java.time.Instant

/** Synthetic identifiers and content only. This milestone has no credential verification. */
data class FictionalLearner(val id: String, val label: String)
enum class ReviewerRole { INSTRUCTOR, SUBJECT_MATTER_EXPERT }
data class FictionalReviewer(val id: String, val role: ReviewerRole)
enum class Dimension { ROTE, UNDERSTANDING, APPLICATION, CORRELATION }
data class Revision(val id: String, val version: Int)
data class Target(val objective: Revision, val dimension: Dimension, val criterionId: String)
enum class Confidence { GUESSING, UNSURE, CONFIDENT, OMITTED }
enum class Result { CORRECT, INCORRECT, NOT_ASSESSED }
enum class ResponseFormat { SELECTED, SELECTED_WITH_REASON, GENERATED }
enum class Familiarity { NEW_FAMILY, NEW_VARIANT_KNOWN_FAMILY, FAMILIAR_ITEM }
enum class AssistanceKind { LANGUAGE, SUBJECT_HINT, WORKED_EXAMPLE, ANSWER_REVEAL }
enum class AssistancePhase { BEFORE_SUBMISSION, DURING_ASSESSMENT, AFTER_FEEDBACK }
enum class CriterionRelevance { UNRELATED, RELEVANT, MAY_REVEAL_ANSWER, UNKNOWN }
data class AssistanceImpact(val target: Target, val relevance: CriterionRelevance)
/** Availability is not usage. A used resource must have both a timestamp and a phase. */
data class Assistance(
    val kind: AssistanceKind,
    val resource: Revision,
    val availableAt: Instant,
    val impacts: List<AssistanceImpact>,
    val usedAt: Instant? = null,
    val phase: AssistancePhase? = null
)
enum class AssessmentPurpose { PRACTICE, INDEPENDENT_ASSESSMENT, UNSPECIFIED }
data class CriterionResult(val target: Target, val result: Result, val rubric: Revision)

/** Criterion results are supplied by a scorer; this core does not grade aviation answers. */
data class Response(
    val id: String,
    val learnerId: String,
    val question: Revision,
    val familyId: String,
    val answer: String,
    val confidence: Confidence,
    val format: ResponseFormat,
    val criteria: List<CriterionResult>,
    val assistance: List<Assistance> = emptyList(),
    val familiarity: Familiarity = Familiarity.NEW_FAMILY,
    val lastRelevantExposureAt: Instant? = null,
    val purpose: AssessmentPurpose = AssessmentPurpose.UNSPECIFIED
)

data class SafetyDesignation(
    val id: String,
    val target: Target,
    val safetyCritical: Boolean,
    val reviewerId: String,
    val rationale: String
)
enum class Urgency { REVIEW, HIGH_CONFIDENCE_CONCERN }
enum class SafetyDisposition { INVESTIGATING, CLOSED_NO_DEFICIENCY, CLOSED_CONTENT_PROBLEM, CLOSED_AFTER_INTERVENTION }
enum class HypothesisKind {
    CONCEPTUAL_MISUNDERSTANDING, MISSING_PREREQUISITE, APPLICATION_DIFFICULTY,
    QUESTION_QUALITY, LANGUAGE_COMPREHENSION, POSSIBLE_FATIGUE,
    POSSIBLE_FRUSTRATION, POSSIBLE_OVERLOAD, UNKNOWN
}
/** SUPPORTED means the review supports a hypothesis, not that a cause is proven. */
enum class HypothesisStatus { UNCONFIRMED, SUPPORTED, NOT_SUPPORTED, INCONCLUSIVE }
enum class ActorKind { LEARNER, REVIEWER }
data class Actor(val kind: ActorKind, val id: String)
enum class InterventionType { EXPLANATION, WORKED_EXAMPLE, PREREQUISITE_PRACTICE, LANGUAGE_SUPPORT, BREAK }
enum class InterventionStage { OFFERED, STARTED, COMPLETED }
enum class EpisodeFinding { OBSERVED_DIFFICULTY, CORROBORATED_DIFFICULTY, CONFIRMED_DEFICIENCY, INCONCLUSIVE, ASSESSMENT_PROBLEM, RESOLVED }

sealed interface Command {
    data class RegisterLearner(val learner: FictionalLearner) : Command
    data class RegisterReviewer(val reviewer: FictionalReviewer) : Command
    data class DesignateSafety(val designation: SafetyDesignation) : Command
    data class SubmitResponse(val response: Response) : Command
    data class RecordFeedback(val responseId: String, val resource: Revision) : Command
    data class RecordPostFeedbackAssistance(val id: String, val responseId: String, val assistance: Assistance) : Command
    data class ReviewSafety(val flagId: String, val reviewerId: String, val disposition: SafetyDisposition, val rationale: String) : Command
    data class OpenEpisode(val id: String, val learnerId: String, val target: Target, val responseIds: List<String>) : Command
    data class SuggestCause(
        val id: String, val episodeId: String, val kind: HypothesisKind, val source: Actor,
        val supportingResponseIds: List<String>, val contraryResponseIds: List<String>, val note: String,
        val limitations: String = "Not independently verified", val uncertainty: String = "Unknown"
    ) : Command
    data class ReviewHypothesis(
        val hypothesisId: String, val reviewerId: String, val status: HypothesisStatus,
        val supportingResponseIds: List<String>, val contraryResponseIds: List<String>,
        val limitations: String, val uncertainty: String, val rationale: String
    ) : Command
    data class RecordIntervention(
        val id: String, val episodeId: String, val type: InterventionType,
        val stage: InterventionStage, val actor: Actor, val resource: Revision?, val note: String
    ) : Command
    data class PauseAndRotate(
        val id: String, val episodeId: String, val actor: Actor, val reason: String,
        val destination: String, val responseIds: List<String>, val interventionIds: List<String>
    ) : Command
    data class PlanFollowUp(
        val id: String, val pauseId: String, val dueAt: Instant, val purpose: String,
        val preferredFamilyId: String, val rationale: String, val replacesPlanId: String? = null
    ) : Command
    data class RecordOutcome(val id: String, val planId: String, val responseIds: List<String>, val note: String) : Command
    data class ReviewEpisode(
        val episodeId: String, val reviewerId: String, val finding: EpisodeFinding,
        val responseIds: List<String>, val rationale: String
    ) : Command
}

sealed interface Event {
    data class LearnerRegistered(val learner: FictionalLearner) : Event
    data class ReviewerRegistered(val reviewer: FictionalReviewer) : Event
    data class SafetyDesignated(val designation: SafetyDesignation) : Event
    data class ResponseRecorded(val response: Response) : Event
    data class FeedbackRecorded(val feedback: Command.RecordFeedback) : Event
    data class PostFeedbackAssistanceRecorded(val record: Command.RecordPostFeedbackAssistance) : Event
    data class SafetyFlagRaised(
        val id: String, val learnerId: String, val responseId: String,
        val target: Target, val designationId: String, val urgency: Urgency,
        val reason: String
    ) : Event
    data class SafetyReviewed(val review: Command.ReviewSafety) : Event
    data class EpisodeOpened(val episode: Command.OpenEpisode) : Event
    data class CauseSuggested(val hypothesis: Command.SuggestCause) : Event
    data class HypothesisReviewed(val review: Command.ReviewHypothesis) : Event
    data class InterventionRecorded(val intervention: Command.RecordIntervention) : Event
    data class RotationRecorded(val rotation: Command.PauseAndRotate, val target: Target) : Event
    data class FollowUpPlanned(val plan: Command.PlanFollowUp, val target: Target) : Event
    data class OutcomeRecorded(val outcome: Command.RecordOutcome) : Event
    data class EpisodeReviewed(val review: Command.ReviewEpisode) : Event
}

data class Entry(val sequence: Long, val commandId: String, val occurredAt: Instant, val policyVersion: String, val event: Event)
data class Batch(val commandId: String, val command: Command, val occurredAt: Instant, val entries: List<Entry>)

/** An evidence description, never a mastery, language-proficiency, or operational-readiness score. */
data class Evidence(
    val responseId: String, val target: Target, val result: Result, val format: ResponseFormat,
    val languageAssisted: Boolean, val subjectAssisted: Boolean, val delayed: Boolean,
    val familiarity: Familiarity, val eligibleIndependentSuccess: Boolean,
    val independentAssessment: Boolean,
    val lastInstructionalExposureAt: Instant?, val lastRetrievalAt: Instant?,
    val answerRelevantAssistance: Boolean
)

