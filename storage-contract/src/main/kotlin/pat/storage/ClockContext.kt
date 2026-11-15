package pat.storage

import pat.core.Batch
import pat.core.LearningClock
import pat.core.Command
import pat.core.EvidenceEngine
import pat.core.Journal
import java.time.Clock
import java.time.Instant

/** Provenance only. Real-time records never require a simulation cursor. */
enum class ClockMode { REAL_UTC, SIMULATED }
data class ClockedBatch(val mode: ClockMode, val batch: Batch)

/** Wall-clock observations are never adjusted to force chronological order. */
class RealUtcClock(private val clock: Clock = Clock.systemUTC()) : LearningClock {
    override fun now(): Instant = clock.instant()
}

/** Capture one genuine observation instant for a newly observed action, not a simulation cursor.
 * This lets timestamp-bearing commands share that instant with the existing engine boundary.
 * Never use this to replace a previously recorded occurrence time with a newer one.
 */
class ActionRecorder(private val journal: Journal, private val clock: LearningClock = RealUtcClock()) {
    fun record(commandId: String, observedAction: (Instant) -> Command): Batch {
        val observedAt = clock.now()
        val command = observedAction(observedAt)
        return EvidenceEngine(journal, LearningClock { observedAt }).execute(commandId, command)
    }
}
