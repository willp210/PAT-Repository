package pat.core

import java.time.Instant
import java.util.Collections

internal fun <T> frozen(items: List<T>): List<T> = Collections.unmodifiableList(ArrayList(items))
private fun Assistance.snapshot(): Assistance = copy(impacts = frozen(impacts))

/** Defensive copies prevent callers changing committed evidence through mutable input lists. */
internal fun Command.snapshot(): Command = when (this) {
    is Command.SubmitResponse -> copy(response = response.copy(criteria = frozen(response.criteria), assistance = frozen(response.assistance.map { it.snapshot() })))
    is Command.RecordPostFeedbackAssistance -> copy(assistance = assistance.snapshot())
    is Command.OpenEpisode -> copy(responseIds = frozen(responseIds))
    is Command.SuggestCause -> copy(supportingResponseIds = frozen(supportingResponseIds), contraryResponseIds = frozen(contraryResponseIds))
    is Command.ReviewHypothesis -> copy(supportingResponseIds = frozen(supportingResponseIds), contraryResponseIds = frozen(contraryResponseIds))
    is Command.PauseAndRotate -> copy(responseIds = frozen(responseIds), interventionIds = frozen(interventionIds))
    is Command.RecordOutcome -> copy(responseIds = frozen(responseIds))
    is Command.ReviewEpisode -> copy(responseIds = frozen(responseIds))
    else -> this
}

/** Atomic append boundary. No disk storage, serialization, or network capability. */
interface Journal {
    fun batches(): List<Batch>
    fun transact(commandId: String, command: Command, at: Instant, decide: (List<Entry>) -> List<Event>): Batch
}

class InMemoryJournal : Journal {
    private val committed = mutableListOf<Batch>()

    @Synchronized
    override fun batches(): List<Batch> = frozen(committed)

    @Synchronized
    override fun transact(commandId: String, command: Command, at: Instant, decide: (List<Entry>) -> List<Event>): Batch {
        require(commandId.isNotBlank()) { "Command ID is required" }
        val safeCommand = command.snapshot()
        committed.firstOrNull { it.commandId == commandId }?.let {
            require(it.command == safeCommand) { "Command ID reused with different input" }
            return it // Retry returns original timestamps and decisions, even after the clock advances.
        }
        require(committed.lastOrNull()?.occurredAt?.let { !at.isBefore(it) } != false) { "Clock moved backwards" }
        val prior = frozen(committed.flatMap { it.entries })
        val events = decide(prior)
        require(events.isNotEmpty())
        val entries = frozen(events.mapIndexed { index, event ->
            Entry(prior.size.toLong() + index + 1, commandId, at, Policy.VERSION, event)
        })
        val batch = Batch(commandId, safeCommand, at, entries)
        committed.add(batch) // Publish once, only after complete validation and decision construction.
        return batch
    }
}

fun interface LearningClock { fun now(): Instant }

class SimulatedClock(initial: Instant) : LearningClock {
    private var current = initial
    override fun now(): Instant = current
    fun advanceSeconds(seconds: Long) {
        require(seconds >= 0) { "Use a new simulation to restart time" }
        current = current.plusSeconds(seconds)
    }
    fun advanceDays(days: Long) {
        require(days >= 0) { "Use a new simulation to restart time" }
        advanceSeconds(Math.multiplyExact(days, 86_400L))
    }
}

