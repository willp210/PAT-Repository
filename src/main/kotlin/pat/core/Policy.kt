package pat.core

import java.time.Instant

/** Synthetic milestone policy: records evidence and review workflows, not adaptive progression. */
object Policy {
    const val VERSION = "evidence-safety-m1-v2"

    fun decide(command: Command, history: List<Entry>, at: Instant): List<Event> {
        val events = history.map { it.event }
        val responses = events.filterIsInstance<Event.ResponseRecorded>().associate { it.response.id to it.response }
        val episodes = events.filterIsInstance<Event.EpisodeOpened>().associate { it.episode.id to it.episode }
        val rotations = events.filterIsInstance<Event.RotationRecorded>().associate { it.rotation.id to it }
        val plans = events.filterIsInstance<Event.FollowUpPlanned>().associate { it.plan.id to it }
        fun learner(id: String) = require(events.filterIsInstance<Event.LearnerRegistered>().any { it.learner.id == id }) { "Unknown fictional learner" }
        fun reviewer(id: String) = require(events.filterIsInstance<Event.ReviewerRegistered>().any { it.reviewer.id == id }) { "Unknown fictional reviewer" }
        fun episode(id: String) = requireNotNull(episodes[id]) { "Unknown episode" }
        fun actor(actor: Actor, learnerId: String) {
            when (actor.kind) {
                ActorKind.LEARNER -> require(actor.id == learnerId) { "Actor belongs to another learner" }
                ActorKind.REVIEWER -> reviewer(actor.id)
            }
        }
        fun ref(ref: Revision) { require(ref.id.isNotBlank() && ref.version > 0) { "Invalid content revision" } }
        fun target(target: Target) { ref(target.objective); require(target.criterionId.isNotBlank()) }
        fun evidence(ids: List<String>, ep: Command.OpenEpisode) {
            require(ids.distinct().size == ids.size) { "Duplicate evidence references" }
            ids.forEach { id ->
                val response = requireNotNull(responses[id]) { "Unknown response evidence" }
                require(response.learnerId == ep.learnerId && response.criteria.any { it.target == ep.target }) { "Evidence belongs to another learner or target" }
            }
        }
        fun unique(id: String, existing: Collection<String>) {
            require(id.isNotBlank() && id !in existing) { "ID is blank or already used" }
        }
        fun assistance(item: Assistance, response: Response) {
            ref(item.resource)
            require(!item.availableAt.isAfter(at)) { "Assistance availability cannot be in the future" }
            require((item.usedAt == null) == (item.phase == null)) { "Actual use requires both time and phase" }
            item.usedAt?.let { require(!it.isBefore(item.availableAt) && !it.isAfter(at)) { "Invalid assistance use time" } }
            require(item.impacts.map { it.target }.toSet() == response.criteria.map { it.target }.toSet() &&
                item.impacts.map { it.target }.distinct().size == item.impacts.size) { "Declare relevance once for every assessed criterion" }
        }
        return when (command) {
            is Command.RegisterLearner -> {
                require(command.learner.id.startsWith("fictional-") && command.learner.label.startsWith("Fictional ")) { "Only explicitly fictional learner profiles are supported" }
                unique(command.learner.id, events.filterIsInstance<Event.LearnerRegistered>().map { it.learner.id })
                listOf(Event.LearnerRegistered(command.learner))
            }
            is Command.RegisterReviewer -> {
                require(command.reviewer.id.startsWith("fictional-")) { "Only fictional reviewers are supported" }
                unique(command.reviewer.id, events.filterIsInstance<Event.ReviewerRegistered>().map { it.reviewer.id })
                listOf(Event.ReviewerRegistered(command.reviewer))
            }
            is Command.DesignateSafety -> {
                val d = command.designation
                reviewer(d.reviewerId); target(d.target); require(d.rationale.isNotBlank())
                unique(d.id, events.filterIsInstance<Event.SafetyDesignated>().map { it.designation.id })
                listOf(Event.SafetyDesignated(d))
            }
            is Command.SubmitResponse -> {
                val r = command.response
                learner(r.learnerId); unique(r.id, responses.keys); ref(r.question)
                require(r.familyId.isNotBlank() && r.answer.isNotBlank() && r.criteria.isNotEmpty())
                require(r.criteria.map { it.target }.distinct().size == r.criteria.size) { "Duplicate criteria" }
                r.criteria.forEach { target(it.target); ref(it.rubric) }
                r.assistance.forEach {
                    assistance(it, r)
                    require(it.phase != AssistancePhase.AFTER_FEEDBACK) { "Post-feedback use must be appended after feedback, not embedded in a submission" }
                }
                require(r.lastRelevantExposureAt?.isAfter(at) != true) { "Exposure cannot be in the future" }
                // Never emit a deficiency or a scheduling reset from an answer.
                val flags = r.criteria.filter { it.result == Result.INCORRECT }.mapNotNull { criterion ->
                    val d = events.filterIsInstance<Event.SafetyDesignated>()
                        .lastOrNull { it.designation.target == criterion.target }?.designation
                    if (d == null || !d.safetyCritical) null else Event.SafetyFlagRaised(
                        id = "safety:${r.id.length}:${r.id}:${d.id.length}:${d.id}", learnerId = r.learnerId, responseId = r.id,
                        target = criterion.target, designationId = d.id,
                        urgency = if (r.confidence == Confidence.CONFIDENT) Urgency.HIGH_CONFIDENCE_CONCERN else Urgency.REVIEW,
                        reason = "Incorrect safety-critical criterion; instructor investigation required, not a confirmed deficiency."
                    )
                }
                listOf(Event.ResponseRecorded(r)) + flags
            }
            is Command.RecordFeedback -> {
                require(responses.containsKey(command.responseId)) { "Unknown response" }; ref(command.resource)
                require(events.filterIsInstance<Event.FeedbackRecorded>().none { it.feedback.responseId == command.responseId }) { "Feedback already recorded" }
                listOf(Event.FeedbackRecorded(command))
            }
            is Command.RecordPostFeedbackAssistance -> {
                val response = requireNotNull(responses[command.responseId]) { "Unknown response" }
                unique(command.id, events.filterIsInstance<Event.PostFeedbackAssistanceRecorded>().map { it.record.id })
                require(events.filterIsInstance<Event.FeedbackRecorded>().any { it.feedback.responseId == command.responseId }) { "Record feedback before post-feedback assistance" }
                assistance(command.assistance, response)
                // No retroactive reporting: later help cannot rewrite conditions at submission.
                require(command.assistance.phase == AssistancePhase.AFTER_FEEDBACK && command.assistance.usedAt == at) { "Record actual post-feedback use at the current learning time" }
                listOf(Event.PostFeedbackAssistanceRecorded(command))
            }
            is Command.ReviewSafety -> {
                reviewer(command.reviewerId); require(command.rationale.isNotBlank())
                require(events.filterIsInstance<Event.SafetyFlagRaised>().any { it.id == command.flagId }) { "Unknown flag" }
                listOf(Event.SafetyReviewed(command))
            }
            is Command.OpenEpisode -> {
                learner(command.learnerId); target(command.target); unique(command.id, episodes.keys)
                evidence(command.responseIds, command)
                listOf(Event.EpisodeOpened(command))
            }
            is Command.SuggestCause -> {
                val ep = episode(command.episodeId); actor(command.source, ep.learnerId)
                unique(command.id, events.filterIsInstance<Event.CauseSuggested>().map { it.hypothesis.id })
                require(command.note.isNotBlank() && command.limitations.isNotBlank() && command.uncertainty.isNotBlank())
                evidence(command.supportingResponseIds, ep); evidence(command.contraryResponseIds, ep)
                require(command.supportingResponseIds.intersect(command.contraryResponseIds.toSet()).isEmpty())
                listOf(Event.CauseSuggested(command)) // Hypotheses never change scored evidence or confirm a cause.
            }
            is Command.ReviewHypothesis -> {
                val hypothesis = requireNotNull(events.filterIsInstance<Event.CauseSuggested>().singleOrNull {
                    it.hypothesis.id == command.hypothesisId
                }?.hypothesis) { "Unknown hypothesis" }
                val ep = episode(hypothesis.episodeId)
                reviewer(command.reviewerId)
                require(command.status != HypothesisStatus.UNCONFIRMED) { "A review must state a finding" }
                require(command.limitations.isNotBlank() && command.uncertainty.isNotBlank() && command.rationale.isNotBlank())
                evidence(command.supportingResponseIds, ep); evidence(command.contraryResponseIds, ep)
                require(command.supportingResponseIds.intersect(command.contraryResponseIds.toSet()).isEmpty())
                listOf(Event.HypothesisReviewed(command))
            }
            is Command.RecordIntervention -> {
                val ep = episode(command.episodeId); actor(command.actor, ep.learnerId)
                require(command.id.isNotBlank() && command.note.isNotBlank())
                command.resource?.let { ref(it) }
                val previous = events.filterIsInstance<Event.InterventionRecorded>().lastOrNull { it.intervention.id == command.id }?.intervention
                if (previous == null) {
                    require(command.stage == InterventionStage.OFFERED) { "Start intervention history with OFFERED" }
                } else {
                    require(previous.episodeId == command.episodeId && previous.type == command.type && previous.resource == command.resource)
                    require(command.stage.ordinal == previous.stage.ordinal + 1) { "Invalid intervention lifecycle" }
                }
                listOf(Event.InterventionRecorded(command))
            }
            is Command.PauseAndRotate -> {
                val ep = episode(command.episodeId); actor(command.actor, ep.learnerId)
                unique(command.id, rotations.keys); require(command.reason.isNotBlank() && command.destination.isNotBlank())
                evidence(command.responseIds, ep)
                require(command.interventionIds.distinct().size == command.interventionIds.size)
                command.interventionIds.forEach { id ->
                    require(events.filterIsInstance<Event.InterventionRecorded>().any { it.intervention.id == id && it.intervention.episodeId == ep.id }) { "Unknown or unrelated intervention" }
                }
                listOf(Event.RotationRecorded(command, ep.target))
            }
            is Command.PlanFollowUp -> {
                val rotation = requireNotNull(rotations[command.pauseId]) { "Unknown pause" }
                unique(command.id, plans.keys)
                require(!command.dueAt.isBefore(at) && command.purpose.isNotBlank() && command.preferredFamilyId.isNotBlank() && command.rationale.isNotBlank())
                val latest = plans.values.lastOrNull { it.plan.pauseId == command.pauseId }?.plan
                require(command.replacesPlanId == latest?.id) { "Must explicitly supersede latest plan" }
                listOf(Event.FollowUpPlanned(command, rotation.target))
            }
            is Command.RecordOutcome -> {
                unique(command.id, events.filterIsInstance<Event.OutcomeRecorded>().map { it.outcome.id })
                val plan = requireNotNull(plans[command.planId]) { "Unknown follow-up plan" }
                val ep = episode(requireNotNull(rotations[plan.plan.pauseId]).rotation.episodeId)
                require(command.responseIds.isNotEmpty() && command.note.isNotBlank())
                evidence(command.responseIds, ep)
                val planSequence = history.first { it.event == plan }.sequence
                command.responseIds.forEach { id ->
                    require(history.any { it.sequence > planSequence && (it.event as? Event.ResponseRecorded)?.response?.id == id }) { "Outcome must reference a response after the plan" }
                }
                listOf(Event.OutcomeRecorded(command))
            }
            is Command.ReviewEpisode -> {
                val ep = episode(command.episodeId); reviewer(command.reviewerId)
                require(command.rationale.isNotBlank()); evidence(command.responseIds, ep)
                if (command.finding == EpisodeFinding.CONFIRMED_DEFICIENCY || command.finding == EpisodeFinding.CORROBORATED_DIFFICULTY) {
                    require(command.responseIds.any { id -> responses.getValue(id).criteria.any { it.target == ep.target && it.result == Result.INCORRECT } }) { "Finding requires linked incorrect evidence" }
                }
                listOf(Event.EpisodeReviewed(command))
            }
        }
    }
}
