package pat.core

import java.time.Duration
import java.time.Instant

data class SafetyConcern(
    val raised: Entry,
    val flag: Event.SafetyFlagRaised,
    val response: Response,
    val designation: SafetyDesignation,
    val reviews: List<Entry>
) {
    val pending: Boolean
        get() = (reviews.lastOrNull()?.event as? Event.SafetyReviewed)?.review?.disposition
            .let { it == null || it == SafetyDisposition.INVESTIGATING }
}

data class HypothesisReview(
    val hypothesis: Command.SuggestCause,
    val reviews: List<Entry>
) {
    val status: HypothesisStatus
        get() = (reviews.lastOrNull()?.event as? Event.HypothesisReviewed)?.review?.status
            ?: HypothesisStatus.UNCONFIRMED
}

class EvidenceEngine(private val journal: Journal, private val clock: LearningClock) {
    fun execute(commandId: String, command: Command): Batch {
        val safe = command.snapshot()
        val at = clock.now()
        return journal.transact(commandId, safe, at) { history ->
            Policy.decide(safe, history, at)
        }
    }

    fun batches(): List<Batch> = journal.batches()
    fun history(): List<Entry> = frozen(batches().flatMap { it.entries })

    fun responses(learnerId: String): List<Response> = frozen(history().mapNotNull {
        (it.event as? Event.ResponseRecorded)?.response?.takeIf { response -> response.learnerId == learnerId }
    })

    fun safetyConcerns(learnerId: String? = null, pendingOnly: Boolean = false): List<SafetyConcern> {
        val all = history()
        return frozen(all.mapNotNull { entry ->
            val flag = entry.event as? Event.SafetyFlagRaised ?: return@mapNotNull null
            if (learnerId != null && flag.learnerId != learnerId) return@mapNotNull null
            val response = all.mapNotNull { (it.event as? Event.ResponseRecorded)?.response }.single { it.id == flag.responseId }
            val designation = all.mapNotNull { (it.event as? Event.SafetyDesignated)?.designation }.single { it.id == flag.designationId }
            val reviews = frozen(all.filter { (it.event as? Event.SafetyReviewed)?.review?.flagId == flag.id })
            SafetyConcern(entry, flag, response, designation, reviews).takeIf { !pendingOnly || it.pending }
        })
    }

    fun episodes(learnerId: String? = null, target: Target? = null): List<Command.OpenEpisode> = frozen(
        history().mapNotNull { (it.event as? Event.EpisodeOpened)?.episode }
            .filter { (learnerId == null || it.learnerId == learnerId) && (target == null || it.target == target) }
    )

    fun hypotheses(episodeId: String): List<HypothesisReview> {
        val all = episodeHistory(episodeId)
        return frozen(all.mapNotNull { (it.event as? Event.CauseSuggested)?.hypothesis }.map { hypothesis ->
            HypothesisReview(hypothesis, frozen(all.filter { (it.event as? Event.HypothesisReviewed)?.review?.hypothesisId == hypothesis.id }))
        })
    }

    /** Later use is appended; the assistance conditions committed with the answer remain intact. */
    fun assistanceHistory(responseId: String): List<Assistance> {
        val all = history()
        val response = requireNotNull(all.mapNotNull { (it.event as? Event.ResponseRecorded)?.response }.singleOrNull { it.id == responseId }) { "Unknown response" }
        return frozen(response.assistance + all.mapNotNull {
            (it.event as? Event.PostFeedbackAssistanceRecorded)?.record?.takeIf { record -> record.responseId == responseId }?.assistance
        })
    }

    /** Complete explicitly linked history, including evidence predating the episode. */
    fun episodeHistory(episodeId: String): List<Entry> {
        val all = history()
        val ep = requireNotNull(episodes().singleOrNull { it.id == episodeId }) { "Unknown episode" }
        val rotations = all.mapNotNull { it.event as? Event.RotationRecorded }.filter { it.rotation.episodeId == episodeId }
        val pauseIds = rotations.map { it.rotation.id }.toSet()
        val plans = all.mapNotNull { it.event as? Event.FollowUpPlanned }.filter { it.plan.pauseId in pauseIds }
        val planIds = plans.map { it.plan.id }.toSet()
        val outcomes = all.mapNotNull { it.event as? Event.OutcomeRecorded }.filter { it.outcome.planId in planIds }
        val causes = all.mapNotNull { it.event as? Event.CauseSuggested }.filter { it.hypothesis.episodeId == episodeId }
        val hypothesisIds = causes.map { it.hypothesis.id }.toSet()
        val hypothesisReviews = all.mapNotNull { it.event as? Event.HypothesisReviewed }.filter { it.review.hypothesisId in hypothesisIds }
        val reviews = all.mapNotNull { it.event as? Event.EpisodeReviewed }.filter { it.review.episodeId == episodeId }
        val responseIds = (ep.responseIds + rotations.flatMap { it.rotation.responseIds } +
            outcomes.flatMap { it.outcome.responseIds } + causes.flatMap { it.hypothesis.supportingResponseIds + it.hypothesis.contraryResponseIds } +
            hypothesisReviews.flatMap { it.review.supportingResponseIds + it.review.contraryResponseIds } +
            reviews.flatMap { it.review.responseIds }).toSet()
        val flagIds = all.mapNotNull { it.event as? Event.SafetyFlagRaised }.filter { it.responseId in responseIds }.map { it.id }.toSet()
        return frozen(all.filter { entry ->
            when (val event = entry.event) {
                is Event.EpisodeOpened -> event.episode.id == episodeId
                is Event.CauseSuggested -> event.hypothesis.episodeId == episodeId
                is Event.HypothesisReviewed -> event.review.hypothesisId in hypothesisIds
                is Event.InterventionRecorded -> event.intervention.episodeId == episodeId
                is Event.RotationRecorded -> event.rotation.id in pauseIds
                is Event.FollowUpPlanned -> event.plan.id in planIds
                is Event.OutcomeRecorded -> event.outcome.planId in planIds
                is Event.EpisodeReviewed -> event.review.episodeId == episodeId
                is Event.ResponseRecorded -> event.response.id in responseIds
                is Event.FeedbackRecorded -> event.feedback.responseId in responseIds
                is Event.PostFeedbackAssistanceRecorded -> event.record.responseId in responseIds
                is Event.SafetyFlagRaised -> event.id in flagIds
                is Event.SafetyReviewed -> event.review.flagId in flagIds
                else -> false
            }
        })
    }

    fun latestFinding(episodeId: String): EpisodeFinding {
        return episodeHistory(episodeId).mapNotNull { (it.event as? Event.EpisodeReviewed)?.review?.finding }
            .lastOrNull() ?: EpisodeFinding.OBSERVED_DIFFICULTY
    }

    fun unresolvedEpisodes(learnerId: String? = null): List<Command.OpenEpisode> = frozen(
        episodes(learnerId).filter { latestFinding(it.id) != EpisodeFinding.RESOLVED }
    )

    fun outstandingFollowUps(asOf: Instant = clock.now()): List<Event.FollowUpPlanned> {
        val all = history().map { it.event }
        val plans = all.filterIsInstance<Event.FollowUpPlanned>()
        val superseded = plans.mapNotNull { it.plan.replacesPlanId }.toSet()
        val completed = all.filterIsInstance<Event.OutcomeRecorded>().map { it.outcome.planId }.toSet()
        return frozen(plans.filter { it.plan.id !in superseded && it.plan.id !in completed && !it.plan.dueAt.isAfter(asOf) })
    }

    /** A rotation can be recorded before follow-up is agreed; never hide that planning gap. */
    fun rotationsAwaitingFollowUp(): List<Event.RotationRecorded> {
        val events = history().map { it.event }
        val planned = events.filterIsInstance<Event.FollowUpPlanned>().map { it.plan.pauseId }.toSet()
        return frozen(events.filterIsInstance<Event.RotationRecorded>().filter { it.rotation.id !in planned })
    }

    /** The 24-hour criterion is experimental; this describes evidence, not progression. */
    fun evidence(responseId: String): List<Evidence> {
        val all = history()
        val entry = requireNotNull(all.singleOrNull { (it.event as? Event.ResponseRecorded)?.response?.id == responseId }) { "Unknown response" }
        val r = (entry.event as Event.ResponseRecorded).response
        // Evaluate conditions known at submission; later feedback cannot change this answer's conditions.
        val prior = all.filter { it.sequence < entry.sequence }
        val priorResponses = prior.mapNotNull { (it.event as? Event.ResponseRecorded)?.response }
            .filter { it.learnerId == r.learnerId }
        val observedFamiliarity = when {
            priorResponses.any { it.question.id == r.question.id } -> Familiarity.FAMILIAR_ITEM
            priorResponses.any { it.familyId == r.familyId } -> Familiarity.NEW_VARIANT_KNOWN_FAMILY
            else -> Familiarity.NEW_FAMILY
        }
        val familiarity = maxOf(r.familiarity, observedFamiliarity)
        val used = r.assistance.filter { it.usedAt != null }
        val language = used.any { it.kind == AssistanceKind.LANGUAGE }
        val subject = used.any { it.kind != AssistanceKind.LANGUAGE }
        val independent = r.purpose == AssessmentPurpose.INDEPENDENT_ASSESSMENT && !language && !subject
        val responseEntries = prior.filter { it.event is Event.ResponseRecorded }
        fun onObjective(response: Response, objective: Revision): Boolean = response.learnerId == r.learnerId &&
            response.criteria.any { it.target.objective == objective }
        fun relevantUse(item: Assistance, objective: Revision): Instant? = item.usedAt?.takeIf {
            item.impacts.any { impact -> impact.target.objective == objective && impact.relevance != CriterionRelevance.UNRELATED }
        }
        return frozen(r.criteria.map { criterion ->
            val objective = criterion.target.objective
            val onObjectiveEntries = responseEntries.filter { onObjective((it.event as Event.ResponseRecorded).response, objective) }
            val relatedResponses = onObjectiveEntries.filter { previous ->
                (previous.event as Event.ResponseRecorded).response.criteria.any { it.target.objective == objective && it.result != Result.NOT_ASSESSED }
            }
            val lastRetrieval = relatedResponses.maxOfOrNull { it.occurredAt }
            val practiceTimes = relatedResponses.filter {
                (it.event as Event.ResponseRecorded).response.purpose != AssessmentPurpose.INDEPENDENT_ASSESSMENT
            }.map { it.occurredAt }
            val instructionTimes = prior.mapNotNull { previous ->
                val intervention = (previous.event as? Event.InterventionRecorded)?.intervention ?: return@mapNotNull null
                val ep = episodes().single { it.id == intervention.episodeId }
                previous.occurredAt.takeIf {
                    ep.learnerId == r.learnerId && ep.target.objective == objective &&
                        intervention.stage == InterventionStage.COMPLETED && intervention.type != InterventionType.BREAK
                }
            }
            val feedbackTimes = prior.mapNotNull { previous ->
                val feedback = (previous.event as? Event.FeedbackRecorded)?.feedback ?: return@mapNotNull null
                previous.occurredAt.takeIf { onObjectiveEntries.any { (it.event as Event.ResponseRecorded).response.id == feedback.responseId } }
            }
            val assistanceTimes = (priorResponses.filter { onObjective(it, objective) }.flatMap { it.assistance } + used)
                .mapNotNull { relevantUse(it, objective) }
            val laterHelpTimes = prior.mapNotNull { previous ->
                val record = (previous.event as? Event.PostFeedbackAssistanceRecorded)?.record ?: return@mapNotNull null
                if (onObjectiveEntries.none { (it.event as Event.ResponseRecorded).response.id == record.responseId }) null
                else relevantUse(record.assistance, objective)
            }
            val lastInstruction = (instructionTimes + practiceTimes + feedbackTimes + assistanceTimes + laterHelpTimes + listOfNotNull(r.lastRelevantExposureAt)).maxOrNull()
            val lastEncounter = listOfNotNull(lastInstruction, lastRetrieval).maxOrNull()
            val delayed = lastEncounter != null && Duration.between(lastEncounter, entry.occurredAt) >= Duration.ofHours(24)
            val answerRelevant = used.any { item -> item.impacts.any { it.target == criterion.target && it.relevance != CriterionRelevance.UNRELATED } }
            Evidence(r.id, criterion.target, criterion.result, r.format, language, subject, delayed, familiarity,
                criterion.result == Result.CORRECT && independent && delayed && familiarity == Familiarity.NEW_FAMILY &&
                    r.confidence != Confidence.GUESSING && r.confidence != Confidence.UNSURE,
                independent, lastInstruction, lastRetrieval, answerRelevant)
        })
    }

    companion object {
        /** Recompute decisions and validate the complete journal. This is in-memory replay, not restore from disk. */
        fun replay(batches: List<Batch>, clock: LearningClock): EvidenceEngine {
            val journal = InMemoryJournal()
            val seen = mutableSetOf<String>()
            batches.forEach { batch ->
                require(seen.add(batch.commandId)) { "Duplicate command in replay" }
                require(batch.entries.isNotEmpty() && batch.entries.all { it.policyVersion == Policy.VERSION }) { "Unsupported policy version" }
                val reproduced = journal.transact(batch.commandId, batch.command.snapshot(), batch.occurredAt) {
                    Policy.decide(batch.command.snapshot(), it, batch.occurredAt)
                }
                require(reproduced == batch) { "Journal does not match deterministic policy output" }
            }
            return EvidenceEngine(journal, clock)
        }
    }
}
