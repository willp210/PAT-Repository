package pat.storage

import kotlinx.serialization.json.*
import pat.core.*
import pat.core.Target
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.util.Collections

/** Format 1 is explicit JSON, not Kotlin class-name or reflection serialization. */
object WireCodec {
    const val FORMAT_VERSION = "1"
    const val MAX_BYTES = 16 * 1024 * 1024
    const val MAX_DEPTH = 64
    private val json = Json { isLenient = false; ignoreUnknownKeys = false }

    fun encodeCommand(command: Command): ByteArray = bytes(envelope("pat.command", commandNode(command)))
    fun decodeCommand(bytes: ByteArray): Command = decode(bytes, "pat.command", ::readCommand, ::encodeCommand)
    fun encodeEvent(event: Event): ByteArray = bytes(envelope("pat.event", eventNode(event)))
    fun decodeEvent(bytes: ByteArray): Event = decode(bytes, "pat.event", ::readEvent, ::encodeEvent)
    fun encodeBatch(value: ClockedBatch): ByteArray {
        validateBatch(value.batch)
        return bytes(envelope("pat.batch", obj("clockMode" to text(value.mode.name), "batch" to batchNode(value.batch))))
    }
    fun decodeBatch(bytes: ByteArray): ClockedBatch = decode(bytes, "pat.batch", { node ->
        ClockedBatch(enumeration(node, "clockMode"), readBatch(field(node, "batch")))
    }, ::encodeBatch)

    private fun envelope(kind: String, payload: JsonElement) = obj("format" to text(kind), "version" to text(FORMAT_VERSION), "payload" to payload)
    private fun bytes(node: JsonElement): ByteArray {
        val encoded = canonical(node).toByteArray(Charsets.UTF_8)
        require(encoded.size <= MAX_BYTES) { "Payload exceeds format-1 size limit" }
        checkDepth(encoded.toString(Charsets.UTF_8))
        return encoded
    }
    private fun <T> decode(input: ByteArray, kind: String, read: (JsonElement) -> T, encode: (T) -> ByteArray): T {
        require(input.size <= MAX_BYTES) { "Payload exceeds format-1 size limit" }
        val source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(input)).toString()
        checkDepth(source)
        val root = json.parseToJsonElement(source)
        require(string(root, "format") == kind) { "Unexpected payload format" }
        require(string(root, "version") == FORMAT_VERSION) { "Unsupported payload version" }
        val result = read(field(root, "payload"))
        // Also rejects unknown fields, duplicate keys, omitted defaults, alternate escapes,
        // whitespace, BOMs, and noncanonical numeric strings. Nothing is silently discarded.
        require(input.contentEquals(encode(result))) { "Noncanonical or unrecognized payload fields" }
        return result
    }
    private fun checkDepth(source: String) {
        var depth = 0; var inString = false; var escaped = false
        source.forEach { ch ->
            if (inString) {
                if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') inString = false
            } else when (ch) {
                '"' -> inString = true
                '{', '[' -> { depth++; require(depth <= MAX_DEPTH) { "Payload nesting exceeds limit" } }
                '}', ']' -> { depth--; require(depth >= 0) { "Unbalanced payload" } }
            }
        }
        require(depth == 0 && !inString) { "Incomplete payload" }
    }
    private fun canonical(node: JsonElement): String = when (node) {
        is JsonObject -> node.keys.sorted().joinToString(",", "{", "}") { quote(it) + ":" + canonical(node.getValue(it)) }
        is JsonArray -> node.joinToString(",", "[", "]") { canonical(it) }
        JsonNull -> "null"
        is JsonPrimitive -> if (node.isString) quote(node.content) else {
            require(node.content == "true" || node.content == "false") { "Only strings, booleans, and null are scalar wire values" }
            node.content
        }
    }
    private fun quote(value: String): String {
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            if (ch.isHighSurrogate()) {
                require(index + 1 < value.length && value[index + 1].isLowSurrogate()) { "Unpaired Unicode surrogate" }; index++
            } else require(!ch.isLowSurrogate()) { "Unpaired Unicode surrogate" }
            index++
        }
        return buildString {
            append('"')
            value.forEach { ch -> when (ch) {
                '"' -> append("\\\""); '\\' -> append("\\\\"); '\b' -> append("\\b"); '\u000C' -> append("\\f")
                '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
                else -> if (ch < ' ') append("\\u" + ch.code.toString(16).padStart(4, '0')) else append(ch)
            } }
            append('"')
        }
    }
    private fun obj(vararg fields: Pair<String, JsonElement>) = JsonObject(linkedMapOf(*fields))
    private fun text(value: String) = JsonPrimitive(value)
    private fun number(value: Number) = text(value.toString())
    private fun flag(value: Boolean) = JsonPrimitive(value)
    private fun <T> list(values: List<T>, write: (T) -> JsonElement) = JsonArray(values.map(write))
    private fun strings(values: List<String>) = list(values, ::text)
    private fun <T : Any> optional(value: T?, write: (T) -> JsonElement): JsonElement = value?.let(write) ?: JsonNull
    private fun field(node: JsonElement, key: String): JsonElement = requireNotNull((node as? JsonObject)?.get(key)) { "Missing object field: $key" }
    private fun string(node: JsonElement, key: String): String {
        val value = field(node, key) as? JsonPrimitive
        require(value != null && value.isString) { "Expected string: $key" }; return value.content
    }
    private fun long(node: JsonElement, key: String): Long {
        val value = string(node, key)
        val result = requireNotNull(value.toLongOrNull()) { "Invalid integer: $key" }
        require(result.toString() == value) { "Noncanonical integer: $key" }; return result
    }
    private fun int(node: JsonElement, key: String): Int {
        val value = long(node, key); require(value in Int.MIN_VALUE..Int.MAX_VALUE); return value.toInt()
    }
    private fun boolean(node: JsonElement, key: String): Boolean {
        val value = field(node, key) as? JsonPrimitive
        require(value != null && !value.isString && value.booleanOrNull != null) { "Expected boolean: $key" }
        return value.boolean
    }
    private inline fun <reified T : Enum<T>> enumeration(node: JsonElement, key: String): T = enumValueOf(string(node, key))
    private fun <T> array(node: JsonElement, key: String, read: (JsonElement) -> T): List<T> {
        val values = field(node, key) as? JsonArray ?: error("Expected array: $key")
        return Collections.unmodifiableList(values.map(read))
    }
    private fun readStrings(node: JsonElement, key: String): List<String> = array(node, key) {
        require(it is JsonPrimitive && it.isString); it.content
    }
    private fun <T> nullable(node: JsonElement, key: String, read: (JsonElement) -> T): T? = field(node, key).let { if (it == JsonNull) null else read(it) }
    private fun instant(value: Instant) = obj("seconds" to number(value.epochSecond), "nanos" to number(value.nano))
    private fun readInstant(node: JsonElement): Instant {
        val nanos = int(node, "nanos"); require(nanos in 0..999_999_999) { "Invalid nanoseconds" }
        return Instant.ofEpochSecond(long(node, "seconds"), nanos.toLong())
    }
    private fun revision(value: Revision) = obj("id" to text(value.id), "version" to number(value.version))
    private fun readRevision(node: JsonElement) = Revision(string(node, "id"), int(node, "version"))
    private fun target(value: Target) = obj("objective" to revision(value.objective), "dimension" to text(value.dimension.name), "criterionId" to text(value.criterionId))
    private fun readTarget(node: JsonElement) = Target(readRevision(field(node, "objective")), enumeration(node, "dimension"), string(node, "criterionId"))
    private fun actor(value: Actor) = obj("kind" to text(value.kind.name), "id" to text(value.id))
    private fun readActor(node: JsonElement) = Actor(enumeration(node, "kind"), string(node, "id"))
    private fun assistance(value: Assistance) = obj(
        "kind" to text(value.kind.name), "resource" to revision(value.resource), "availableAt" to instant(value.availableAt),
        "usedAt" to optional(value.usedAt, ::instant), "phase" to optional(value.phase) { text(it.name) },
        "impacts" to list(value.impacts) { obj("target" to target(it.target), "relevance" to text(it.relevance.name)) })
    private fun readAssistance(node: JsonElement) = Assistance(enumeration(node, "kind"), readRevision(field(node, "resource")),
        readInstant(field(node, "availableAt")), array(node, "impacts") { AssistanceImpact(readTarget(field(it, "target")), enumeration(it, "relevance")) },
        nullable(node, "usedAt", ::readInstant), nullable(node, "phase") { require(it is JsonPrimitive && it.isString); enumValueOf<AssistancePhase>(it.content) })
    private fun response(value: Response) = obj(
        "id" to text(value.id), "learnerId" to text(value.learnerId), "question" to revision(value.question), "familyId" to text(value.familyId),
        "answer" to text(value.answer), "confidence" to text(value.confidence.name), "format" to text(value.format.name),
        "criteria" to list(value.criteria) { obj("target" to target(it.target), "result" to text(it.result.name), "rubric" to revision(it.rubric)) },
        "assistance" to list(value.assistance, ::assistance), "familiarity" to text(value.familiarity.name),
        "lastRelevantExposureAt" to optional(value.lastRelevantExposureAt, ::instant), "purpose" to text(value.purpose.name))
    private fun readResponse(node: JsonElement) = Response(string(node, "id"), string(node, "learnerId"), readRevision(field(node, "question")),
        string(node, "familyId"), string(node, "answer"), enumeration(node, "confidence"), enumeration(node, "format"),
        array(node, "criteria") { CriterionResult(readTarget(field(it, "target")), enumeration(it, "result"), readRevision(field(it, "rubric"))) },
        array(node, "assistance", ::readAssistance), enumeration(node, "familiarity"), nullable(node, "lastRelevantExposureAt", ::readInstant), enumeration(node, "purpose"))
    private fun designation(value: SafetyDesignation) = obj("id" to text(value.id), "target" to target(value.target), "safetyCritical" to flag(value.safetyCritical),
        "reviewerId" to text(value.reviewerId), "rationale" to text(value.rationale))
    private fun readDesignation(node: JsonElement) = SafetyDesignation(string(node, "id"), readTarget(field(node, "target")), boolean(node, "safetyCritical"), string(node, "reviewerId"), string(node, "rationale"))

    private fun commandNode(value: Command): JsonElement = when (value) {
        is Command.RegisterLearner -> obj("type" to text("register_learner"), "id" to text(value.learner.id), "label" to text(value.learner.label))
        is Command.RegisterReviewer -> obj("type" to text("register_reviewer"), "id" to text(value.reviewer.id), "role" to text(value.reviewer.role.name))
        is Command.DesignateSafety -> obj("type" to text("designate_safety"), "designation" to designation(value.designation))
        is Command.SubmitResponse -> obj("type" to text("submit_response"), "response" to response(value.response))
        is Command.RecordFeedback -> obj("type" to text("record_feedback"), "responseId" to text(value.responseId), "resource" to revision(value.resource))
        is Command.RecordPostFeedbackAssistance -> obj("type" to text("post_feedback_assistance"), "id" to text(value.id), "responseId" to text(value.responseId), "assistance" to assistance(value.assistance))
        is Command.ReviewSafety -> obj("type" to text("review_safety"), "flagId" to text(value.flagId), "reviewerId" to text(value.reviewerId), "disposition" to text(value.disposition.name), "rationale" to text(value.rationale))
        is Command.OpenEpisode -> obj("type" to text("open_episode"), "id" to text(value.id), "learnerId" to text(value.learnerId), "target" to target(value.target), "responseIds" to strings(value.responseIds))
        is Command.SuggestCause -> obj("type" to text("suggest_cause"), "id" to text(value.id), "episodeId" to text(value.episodeId), "kind" to text(value.kind.name),
            "source" to actor(value.source), "supportingResponseIds" to strings(value.supportingResponseIds), "contraryResponseIds" to strings(value.contraryResponseIds),
            "note" to text(value.note), "limitations" to text(value.limitations), "uncertainty" to text(value.uncertainty))
        is Command.ReviewHypothesis -> obj("type" to text("review_hypothesis"), "hypothesisId" to text(value.hypothesisId), "reviewerId" to text(value.reviewerId), "status" to text(value.status.name),
            "supportingResponseIds" to strings(value.supportingResponseIds), "contraryResponseIds" to strings(value.contraryResponseIds), "limitations" to text(value.limitations), "uncertainty" to text(value.uncertainty), "rationale" to text(value.rationale))
        is Command.RecordIntervention -> obj("type" to text("record_intervention"), "id" to text(value.id), "episodeId" to text(value.episodeId), "interventionType" to text(value.type.name),
            "stage" to text(value.stage.name), "actor" to actor(value.actor), "resource" to optional(value.resource, ::revision), "note" to text(value.note))
        is Command.PauseAndRotate -> obj("type" to text("pause_and_rotate"), "id" to text(value.id), "episodeId" to text(value.episodeId), "actor" to actor(value.actor),
            "reason" to text(value.reason), "destination" to text(value.destination), "responseIds" to strings(value.responseIds), "interventionIds" to strings(value.interventionIds))
        is Command.PlanFollowUp -> obj("type" to text("plan_follow_up"), "id" to text(value.id), "pauseId" to text(value.pauseId), "dueAt" to instant(value.dueAt),
            "purpose" to text(value.purpose), "preferredFamilyId" to text(value.preferredFamilyId), "rationale" to text(value.rationale), "replacesPlanId" to optional(value.replacesPlanId, ::text))
        is Command.RecordOutcome -> obj("type" to text("record_outcome"), "id" to text(value.id), "planId" to text(value.planId), "responseIds" to strings(value.responseIds), "note" to text(value.note))
        is Command.ReviewEpisode -> obj("type" to text("review_episode"), "episodeId" to text(value.episodeId), "reviewerId" to text(value.reviewerId), "finding" to text(value.finding.name), "responseIds" to strings(value.responseIds), "rationale" to text(value.rationale))
    }
    private fun readCommand(node: JsonElement): Command = when (string(node, "type")) {
        "register_learner" -> Command.RegisterLearner(FictionalLearner(string(node, "id"), string(node, "label")))
        "register_reviewer" -> Command.RegisterReviewer(FictionalReviewer(string(node, "id"), enumeration(node, "role")))
        "designate_safety" -> Command.DesignateSafety(readDesignation(field(node, "designation")))
        "submit_response" -> Command.SubmitResponse(readResponse(field(node, "response")))
        "record_feedback" -> Command.RecordFeedback(string(node, "responseId"), readRevision(field(node, "resource")))
        "post_feedback_assistance" -> Command.RecordPostFeedbackAssistance(string(node, "id"), string(node, "responseId"), readAssistance(field(node, "assistance")))
        "review_safety" -> Command.ReviewSafety(string(node, "flagId"), string(node, "reviewerId"), enumeration(node, "disposition"), string(node, "rationale"))
        "open_episode" -> Command.OpenEpisode(string(node, "id"), string(node, "learnerId"), readTarget(field(node, "target")), readStrings(node, "responseIds"))
        "suggest_cause" -> Command.SuggestCause(string(node, "id"), string(node, "episodeId"), enumeration(node, "kind"), readActor(field(node, "source")),
            readStrings(node, "supportingResponseIds"), readStrings(node, "contraryResponseIds"), string(node, "note"), string(node, "limitations"), string(node, "uncertainty"))
        "review_hypothesis" -> Command.ReviewHypothesis(string(node, "hypothesisId"), string(node, "reviewerId"), enumeration(node, "status"),
            readStrings(node, "supportingResponseIds"), readStrings(node, "contraryResponseIds"), string(node, "limitations"), string(node, "uncertainty"), string(node, "rationale"))
        "record_intervention" -> Command.RecordIntervention(string(node, "id"), string(node, "episodeId"), enumeration(node, "interventionType"), enumeration(node, "stage"),
            readActor(field(node, "actor")), nullable(node, "resource", ::readRevision), string(node, "note"))
        "pause_and_rotate" -> Command.PauseAndRotate(string(node, "id"), string(node, "episodeId"), readActor(field(node, "actor")), string(node, "reason"), string(node, "destination"), readStrings(node, "responseIds"), readStrings(node, "interventionIds"))
        "plan_follow_up" -> Command.PlanFollowUp(string(node, "id"), string(node, "pauseId"), readInstant(field(node, "dueAt")), string(node, "purpose"), string(node, "preferredFamilyId"), string(node, "rationale"),
            nullable(node, "replacesPlanId") { require(it is JsonPrimitive && it.isString); it.content })
        "record_outcome" -> Command.RecordOutcome(string(node, "id"), string(node, "planId"), readStrings(node, "responseIds"), string(node, "note"))
        "review_episode" -> Command.ReviewEpisode(string(node, "episodeId"), string(node, "reviewerId"), enumeration(node, "finding"), readStrings(node, "responseIds"), string(node, "rationale"))
        else -> error("Unsupported command type")
    }
    private fun eventNode(value: Event): JsonElement = when (value) {
        is Event.LearnerRegistered -> obj("type" to text("learner_registered"), "record" to commandNode(Command.RegisterLearner(value.learner)))
        is Event.ReviewerRegistered -> obj("type" to text("reviewer_registered"), "record" to commandNode(Command.RegisterReviewer(value.reviewer)))
        is Event.SafetyDesignated -> obj("type" to text("safety_designated"), "record" to commandNode(Command.DesignateSafety(value.designation)))
        is Event.ResponseRecorded -> obj("type" to text("response_recorded"), "record" to commandNode(Command.SubmitResponse(value.response)))
        is Event.FeedbackRecorded -> obj("type" to text("feedback_recorded"), "record" to commandNode(value.feedback))
        is Event.PostFeedbackAssistanceRecorded -> obj("type" to text("post_feedback_assistance_recorded"), "record" to commandNode(value.record))
        is Event.SafetyFlagRaised -> obj("type" to text("safety_flag_raised"), "id" to text(value.id), "learnerId" to text(value.learnerId), "responseId" to text(value.responseId),
            "target" to target(value.target), "designationId" to text(value.designationId), "urgency" to text(value.urgency.name), "reason" to text(value.reason))
        is Event.SafetyReviewed -> obj("type" to text("safety_reviewed"), "record" to commandNode(value.review))
        is Event.EpisodeOpened -> obj("type" to text("episode_opened"), "record" to commandNode(value.episode))
        is Event.CauseSuggested -> obj("type" to text("cause_suggested"), "record" to commandNode(value.hypothesis))
        is Event.HypothesisReviewed -> obj("type" to text("hypothesis_reviewed"), "record" to commandNode(value.review))
        is Event.InterventionRecorded -> obj("type" to text("intervention_recorded"), "record" to commandNode(value.intervention))
        is Event.RotationRecorded -> obj("type" to text("rotation_recorded"), "record" to commandNode(value.rotation), "target" to target(value.target))
        is Event.FollowUpPlanned -> obj("type" to text("follow_up_planned"), "record" to commandNode(value.plan), "target" to target(value.target))
        is Event.OutcomeRecorded -> obj("type" to text("outcome_recorded"), "record" to commandNode(value.outcome))
        is Event.EpisodeReviewed -> obj("type" to text("episode_reviewed"), "record" to commandNode(value.review))
    }
    private inline fun <reified T : Command> record(node: JsonElement): T {
        val command = readCommand(field(node, "record"))
        require(command is T) { "Event record has wrong command type" }; return command
    }
    private fun readEvent(node: JsonElement): Event = when (string(node, "type")) {
        "learner_registered" -> Event.LearnerRegistered(record<Command.RegisterLearner>(node).learner)
        "reviewer_registered" -> Event.ReviewerRegistered(record<Command.RegisterReviewer>(node).reviewer)
        "safety_designated" -> Event.SafetyDesignated(record<Command.DesignateSafety>(node).designation)
        "response_recorded" -> Event.ResponseRecorded(record<Command.SubmitResponse>(node).response)
        "feedback_recorded" -> Event.FeedbackRecorded(record(node))
        "post_feedback_assistance_recorded" -> Event.PostFeedbackAssistanceRecorded(record(node))
        "safety_flag_raised" -> Event.SafetyFlagRaised(string(node, "id"), string(node, "learnerId"), string(node, "responseId"), readTarget(field(node, "target")), string(node, "designationId"), enumeration(node, "urgency"), string(node, "reason"))
        "safety_reviewed" -> Event.SafetyReviewed(record(node))
        "episode_opened" -> Event.EpisodeOpened(record(node))
        "cause_suggested" -> Event.CauseSuggested(record(node))
        "hypothesis_reviewed" -> Event.HypothesisReviewed(record(node))
        "intervention_recorded" -> Event.InterventionRecorded(record(node))
        "rotation_recorded" -> Event.RotationRecorded(record(node), readTarget(field(node, "target")))
        "follow_up_planned" -> Event.FollowUpPlanned(record(node), readTarget(field(node, "target")))
        "outcome_recorded" -> Event.OutcomeRecorded(record(node))
        "episode_reviewed" -> Event.EpisodeReviewed(record(node))
        else -> error("Unsupported event type")
    }
    private fun entryNode(value: Entry) = obj("sequence" to number(value.sequence), "commandId" to text(value.commandId), "occurredAt" to instant(value.occurredAt), "policyVersion" to text(value.policyVersion), "event" to eventNode(value.event))
    private fun batchNode(value: Batch) = obj("commandId" to text(value.commandId), "command" to commandNode(value.command), "occurredAt" to instant(value.occurredAt), "entries" to list(value.entries, ::entryNode))
    private fun readBatch(node: JsonElement): Batch = Batch(string(node, "commandId"), readCommand(field(node, "command")), readInstant(field(node, "occurredAt")), array(node, "entries") {
        Entry(long(it, "sequence"), string(it, "commandId"), readInstant(field(it, "occurredAt")), string(it, "policyVersion"), readEvent(field(it, "event")))
    }).also(::validateBatch)
    private fun validateBatch(batch: Batch) {
        require(batch.commandId.isNotBlank() && batch.entries.isNotEmpty()) { "Incomplete batch" }
        var sequence = batch.entries.first().sequence
        require(sequence > 0)
        batch.entries.forEachIndexed { index, entry ->
            require(entry.sequence == sequence && entry.commandId == batch.commandId && entry.occurredAt == batch.occurredAt) { "Inconsistent batch envelope" }
            require(entry.policyVersion == Policy.VERSION) { "Unsupported historical policy" }
            if (index < batch.entries.lastIndex) sequence = Math.addExact(sequence, 1)
        }
    }
}
