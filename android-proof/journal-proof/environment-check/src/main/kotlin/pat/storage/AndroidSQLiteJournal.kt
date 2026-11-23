package pat.storage

import kotlinx.serialization.json.*
import pat.core.*
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

open class JournalStorageException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
class IncompatibleJournalException(message: String) : JournalStorageException(message)
class CorruptJournalException(message: String, cause: Throwable? = null) : JournalStorageException(message, cause)
class JournalBusyException(cause: Throwable) : JournalStorageException("Journal busy; retry the unchanged command identifier and input", cause)
class CommitOutcomeUnknownException(val commandId: String?, cause: Throwable) : JournalStorageException(
    "Connection invalidated. Reopen and validate, then resolve the original command identifier; do not invent a new identifier", cause)

internal enum class WritePoint { AFTER_INSERT, AFTER_HEAD, BEFORE_COMMIT, AFTER_COMMIT }

/** Only SQLite CORRUPT (11) and NOTADB (26), including extended codes, indicate database corruption here.
 * Busy/rollback/uncertain-commit handling takes precedence at the transaction boundary.
 */
internal fun classifySQLiteFailure(failure: Throwable): Throwable =
    if (failure is SQLException && (failure.errorCode and 255) in listOf(11, 26))
        CorruptJournalException("SQLite reported corrupt or invalid database (code ${failure.errorCode})", failure)
    else failure

/** One synchronized connection. No cache of authoritative evidence, no clock reads or network use. */
class AndroidSQLiteJournal private constructor(private val connection: Connection, val identity: JournalIdentity) : Journal, AutoCloseable {
    private var closed = false
    private var active = false
    // Only a verification marker, never a substitute for reading and checking the complete stored chain.
    private var replayVerifiedHead: ByteArray? = null
    internal var fault: (WritePoint) -> Unit = {} // Deterministic transaction-boundary tests only.

    @Synchronized override fun close() {
        check(!active) { "Cannot close during a journal operation" }
        if (!closed) { closed = true; connection.close() }
    }

    @Synchronized override fun batches(): List<Batch> = transaction(false, null) { validate().batches }

    /** Read-only proof observation of the owned, configured connection. */
    @Synchronized internal fun proofSettings(): Map<String, String> = transaction(false, null) {
        listOf("journal_mode", "synchronous", "foreign_keys", "busy_timeout", "recursive_triggers", "trusted_schema", "user_version")
            .associateWith { scalar(connection, "PRAGMA $it") } + ("sqlite_version" to scalar(connection, "SELECT sqlite_version()"))
    }

    @Synchronized override fun transact(commandId: String, command: Command, at: Instant,
                                       decide: (List<Entry>) -> List<Event>): Batch {
        require(commandId.isNotBlank()) { "Command ID is required" }
        val safe = command.snapshot()
        return transaction(true, commandId) {
            val state = validate()
            state.batches.firstOrNull { it.commandId == commandId }?.let {
                require(it.command == safe) { "Command ID reused with different input" }
                return@transaction it // Before new timestamp validation or callback.
            }
            require(state.batches.lastOrNull()?.occurredAt?.let { !at.isBefore(it) } != false) { "Clock moved backwards" }
            val prior = frozen(state.batches.flatMap { it.entries })
            val events = decide(prior)
            require(events.isNotEmpty())
            val entries = events.mapIndexed { index, event ->
                Entry(Math.addExact(state.lastSequence, index.toLong() + 1), commandId, at, Policy.VERSION, event)
            }
            val candidate = Batch(commandId, safe, at, entries)
            // Encode completely before INSERT. This is the approved representability boundary.
            val payload = WireCodec.encodeBatch(ClockedBatch(identity.mode, candidate))
            val stable = WireCodec.decodeBatch(payload).batch
            EvidenceEngine.replay(state.batches + stable, LearningClock { at })
            val number = Math.addExact(state.batches.size.toLong(), 1L)
            val checksum = ChecksumV1.batch(ChecksumV1.identity(identity), number, entries.first().sequence,
                entries.size.toLong(), 1, state.head, payload)
            connection.prepareStatement("INSERT INTO command_batches VALUES (?,?,?,?,?,?,?,?)").use { insert ->
                insert.setLong(1, number); insert.setString(2, commandId); insert.setLong(3, entries.first().sequence)
                insert.setLong(4, entries.size.toLong()); insert.setInt(5, 1); insert.setBytes(6, payload)
                insert.setBytes(7, state.head); insert.setBytes(8, checksum)
                check(insert.executeUpdate() == 1)
            }
            fault(WritePoint.AFTER_INSERT)
            connection.prepareStatement("UPDATE journal_head SET batch_count=?, last_event_sequence=?, head_digest=? WHERE singleton=1").use { update ->
                update.setLong(1, number); update.setLong(2, entries.last().sequence); update.setBytes(3, checksum)
                check(update.executeUpdate() == 1)
            }
            fault(WritePoint.AFTER_HEAD)
            replayVerifiedHead = checksum.copyOf() // Candidate was replayed above; rollback cannot make a different chain match this.
            stable
        }
    }

    private fun <T> transaction(write: Boolean, commandId: String?, operation: () -> T): T {
        check(!closed && !active) { "Journal is closed, invalidated, or reentered" }
        active = true
        var began = false
        var committing = false
        try {
            sql(if (write) "BEGIN IMMEDIATE" else "BEGIN")
            began = true
            val result = operation()
            if (write) fault(WritePoint.BEFORE_COMMIT)
            committing = true
            sql("COMMIT")
            if (write) fault(WritePoint.AFTER_COMMIT)
            return result
        } catch (failure: Throwable) {
            val busy = failure is SQLException && (failure.errorCode and 255) in listOf(5, 6)
            if (committing && !busy) {
                invalidate(failure)
                throw CommitOutcomeUnknownException(commandId, failure)
            }
            if (began) {
                try { sql("ROLLBACK") } catch (rollback: Throwable) {
                    failure.addSuppressed(rollback); invalidate(failure)
                    throw CommitOutcomeUnknownException(commandId, failure)
                }
            }
            if (busy) throw JournalBusyException(failure)
            throw classifySQLiteFailure(failure)
        } finally { active = false }
    }

    private fun invalidate(cause: Throwable) {
        closed = true
        try { connection.close() } catch (closing: Throwable) { cause.addSuppressed(closing) }
    }
    private fun sql(value: String) { connection.createStatement().use { it.execute(value) } }
    private data class State(val batches: List<Batch>, val lastSequence: Long, val head: ByteArray)

    /** All queries share the transaction snapshot. Fail closed; never repair stored bytes. */
    private fun validate(): State = stored("Journal validation") {
        validateStructure(connection)
        val actualIdentity = readIdentity(connection)
        valid(actualIdentity == identity, "Journal identity changed")
        val identityDigest = ChecksumV1.identity(identity)
        var previous = ChecksumV1.genesis(identityDigest)
        var sequence = 0L
        val batches = mutableListOf<Batch>()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT *, length(payload) AS payload_length FROM command_batches ORDER BY batch_number").use { rows ->
                while (rows.next()) {
                    val number = rows.getLong("batch_number")
                    valid(number == batches.size.toLong() + 1, "Noncontiguous batch $number")
                    val format = rows.getInt("batch_format_version")
                    if (format != 1) throw IncompatibleJournalException("Unsupported batch format $format at batch $number")
                    val first = rows.getLong("first_event_sequence")
                    val count = rows.getLong("event_count")
                    valid(first == Math.addExact(sequence, 1) && count > 0, "Invalid sequence at batch $number")
                    valid(rows.getLong("payload_length") in 1..WireCodec.MAX_BYTES.toLong(), "Invalid payload size at batch $number")
                    val payload = rows.getBytes("payload")
                    valid(payload != null && payload.size in 1..WireCodec.MAX_BYTES, "Invalid payload size at batch $number")
                    val decoded = stored("Batch $number") { decodeStored(payload) }
                    valid(decoded.mode == identity.mode, "Clock provenance mismatch at batch $number")
                    val batch = decoded.batch
                    valid(batch.commandId == rows.getString("command_id") && batch.entries.first().sequence == first &&
                        batch.entries.size.toLong() == count, "Indexed metadata mismatch at batch $number")
                    valid(previous.contentEquals(rows.getBytes("previous_digest")), "Previous digest mismatch at batch $number")
                    val digest = ChecksumV1.batch(identityDigest, number, first, count, format, previous, payload)
                    valid(digest.contentEquals(rows.getBytes("batch_digest")), "Checksum mismatch at batch $number")
                    previous = digest; sequence = Math.addExact(sequence, count); batches += batch
                }
            }
            statement.executeQuery("SELECT * FROM journal_head").use { head ->
                valid(head.next(), "Missing endpoint")
                valid(head.getInt("singleton") == 1 && head.getLong("batch_count") == batches.size.toLong() &&
                    head.getLong("last_event_sequence") == sequence && previous.contentEquals(head.getBytes("head_digest")), "Endpoint mismatch")
                valid(!head.next(), "Multiple endpoints")
            }
        }
        if (replayVerifiedHead?.contentEquals(previous) != true) {
            EvidenceEngine.replay(batches, LearningClock { identity.createdAt })
        }
        connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA integrity_check").use { valid(it.next() && it.getString(1) == "ok" && !it.next(), "SQLite integrity check failed") }
            statement.executeQuery("PRAGMA foreign_key_check").use { valid(!it.next(), "Foreign key check failed") }
        }
        replayVerifiedHead = previous.copyOf()
        State(frozen(batches), sequence, previous)
    }

    companion object {
        /** Atomically reserve a new path. A failed initialization is retained, never silently replaced. */
        fun create(path: Path, mode: ClockMode, creatorBuild: String,
                   createdAt: Instant = Instant.now(), journalId: String = UUID.randomUUID().toString()): AndroidSQLiteJournal {
            val identity = JournalIdentity(journalId, mode, createdAt, creatorBuild)
            val digest = ChecksumV1.identity(identity) // Validate before reserving a file.
            val absolute = path.toAbsolutePath().normalize()
            Files.createFile(absolute)
            val connection = connect(absolute)
            try {
                configure(connection)
                connection.createStatement().use { statement ->
                    statement.execute("BEGIN IMMEDIATE")
                    try {
                        JournalSchema.definitions.values.forEach { statement.execute(it) }
                        statement.execute("PRAGMA user_version=1")
                        connection.prepareStatement("INSERT INTO journal_identity VALUES (1,?,1,?,'FICTIONAL_ONLY',?,?,?,?)").use {
                            it.setString(1, identity.journalId); it.setString(2, identity.mode.name)
                            it.setLong(3, identity.createdAt.epochSecond); it.setInt(4, identity.createdAt.nano)
                            it.setString(5, identity.creatorBuild); it.setBytes(6, digest); it.executeUpdate()
                        }
                        connection.prepareStatement("INSERT INTO journal_head VALUES (1,0,0,?)").use {
                            it.setBytes(1, ChecksumV1.genesis(digest)); it.executeUpdate()
                        }
                        statement.execute("COMMIT")
                    } catch (failure: Throwable) {
                        try { statement.execute("ROLLBACK") } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                        throw failure
                    }
                }
                return AndroidSQLiteJournal(connection, identity).also { it.batches() }
            } catch (failure: Throwable) { closeFailed(connection, failure); throw classifySQLiteFailure(failure) }
        }

        /** Existing regular files only; Bundled SQLITE_OPEN_READWRITE also prevents creation if the file disappears. */
        fun open(path: Path): AndroidSQLiteJournal {
            val absolute = path.toAbsolutePath().normalize()
            require(Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)) { "Expected existing journal file: $absolute" }
            val connection = connect(absolute)
            try {
                configure(connection)
                // Identity and all subsequent validation are read in one snapshot.
                connection.createStatement().use { it.execute("BEGIN") }
                val identity = stored("Journal identity") { validateStructure(connection); readIdentity(connection) }
                val journal = AndroidSQLiteJournal(connection, identity)
                journal.validate()
                connection.createStatement().use { it.execute("COMMIT") }
                return journal
            } catch (failure: Throwable) { closeFailed(connection, failure); throw classifySQLiteFailure(failure) }
        }

        private fun connect(path: Path): Connection = try { Connection.open(path) }
        catch (failure: SQLException) { throw classifySQLiteFailure(failure) }
        private fun closeFailed(connection: Connection, failure: Throwable) {
            try { connection.close() } catch (closing: Throwable) { failure.addSuppressed(closing) }
        }
        private fun scalar(connection: Connection, query: String): String = connection.createStatement().use {
            it.executeQuery(query).use { rows -> check(rows.next()); rows.getString(1) }
        }
        private fun configure(connection: Connection) {
            connection.createStatement().use {
                it.execute("PRAGMA busy_timeout=5000")
                it.execute("PRAGMA foreign_keys=ON")
                it.execute("PRAGMA recursive_triggers=ON") // REPLACE must not bypass delete protection.
                it.execute("PRAGMA trusted_schema=OFF")
            }
            // Refuse WAL or other persisted modes rather than silently convert an existing store.
            if (scalar(connection, "PRAGMA journal_mode") != "delete") throw IncompatibleJournalException("Expected DELETE journal mode")
            check(scalar(connection, "PRAGMA journal_mode=DELETE") == "delete")
            connection.createStatement().use { it.execute("PRAGMA synchronous=EXTRA") }
            check(scalar(connection, "PRAGMA synchronous") == "3")
            check(scalar(connection, "PRAGMA foreign_keys") == "1")
            check(scalar(connection, "PRAGMA busy_timeout") == "5000")
            check(scalar(connection, "PRAGMA recursive_triggers") == "1")
        }
        private fun validateStructure(connection: Connection) {
            val version = scalar(connection, "PRAGMA user_version")
            if (version != "1") throw IncompatibleJournalException("Unsupported journal schema $version; no automatic migration or replacement")
            val definitions = linkedMapOf<String, String>()
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT name, sql FROM sqlite_master WHERE sql IS NOT NULL ORDER BY name").use {
                    while (it.next()) definitions[it.getString(1)] = it.getString(2)
                }
                valid(definitions == JournalSchema.definitions, "Missing, altered, or unexpected schema definitions")
            }
        }
        private fun readIdentity(connection: Connection): JournalIdentity = connection.createStatement().use { statement ->
            statement.executeQuery("SELECT * FROM journal_identity").use {
                valid(it.next() && it.getInt("singleton") == 1, "Missing identity")
                if (it.getInt("schema_version") != 1) throw IncompatibleJournalException("Unsupported identity schema")
                val modeName = it.getString("clock_mode")
                val mode = ClockMode.entries.singleOrNull { mode -> mode.name == modeName }
                    ?: throw IncompatibleJournalException("Unsupported clock mode: $modeName")
                valid(it.getString("data_classification") == "FICTIONAL_ONLY", "Unsupported data classification")
                val nanos = it.getInt("created_nanos")
                valid(nanos in 0..999_999_999, "Invalid creation nanoseconds")
                val value = JournalIdentity(it.getString("journal_id"), mode,
                    Instant.ofEpochSecond(it.getLong("created_seconds"), nanos.toLong()), it.getString("creator_build"))
                valid(ChecksumV1.identity(value).contentEquals(it.getBytes("identity_digest")), "Identity digest mismatch")
                valid(!it.next(), "Multiple identities")
                value
            }
        }

        /** Compatibility gate only; the unchanged codec still validates every canonical byte. */
        private fun decodeStored(bytes: ByteArray): ClockedBatch {
            val source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            var depth = 0; var quoted = false; var escaped = false
            source.forEach { ch ->
                if (quoted) {
                    if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') quoted = false
                } else when (ch) {
                    '"' -> quoted = true
                    '{', '[' -> { depth++; valid(depth <= WireCodec.MAX_DEPTH, "Stored nesting limit exceeded") }
                    '}', ']' -> { depth--; valid(depth >= 0, "Unbalanced stored JSON") }
                }
            }
            valid(depth == 0 && !quoted, "Incomplete stored JSON")
            val root = Json.parseToJsonElement(source).jsonObject
            fun supported(actual: JsonElement?, expected: String, name: String) {
                if (actual != JsonPrimitive(expected)) throw IncompatibleJournalException("Unsupported or missing $name: $actual")
            }
            supported(root["format"], "pat.batch", "wire format")
            supported(root["version"], "1", "wire version")
            val payload = root.getValue("payload").jsonObject
            val mode = payload["clockMode"]
            if (ClockMode.entries.none { mode == JsonPrimitive(it.name) }) throw IncompatibleJournalException("Unsupported clock mode: $mode")
            payload.getValue("batch").jsonObject.getValue("entries").jsonArray.forEach {
                supported(it.jsonObject["policyVersion"], Policy.VERSION, "policy version")
            }
            return WireCodec.decodeBatch(bytes)
        }
        private fun valid(condition: Boolean, message: String) { if (!condition) throw CorruptJournalException(message) }
        private fun <T> stored(context: String, block: () -> T): T = try { block() }
        catch (failure: JournalStorageException) { throw failure }
        catch (failure: IllegalArgumentException) { throw CorruptJournalException("$context: invalid evidence", failure) }
        catch (failure: IllegalStateException) { throw CorruptJournalException("$context: invalid structure or evidence", failure) }
        catch (failure: CharacterCodingException) { throw CorruptJournalException("$context: invalid UTF-8", failure) }
        catch (failure: ArithmeticException) { throw CorruptJournalException("$context: sequence overflow", failure) }
    }
}
