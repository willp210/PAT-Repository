package pat.storage

/** Schema 1 is checked exactly; a different definition requires explicit review, not migration. */
internal object JournalSchema {
    val definitions: Map<String, String> = linkedMapOf(
        "journal_identity" to """CREATE TABLE journal_identity (
singleton INTEGER PRIMARY KEY CHECK(singleton=1),
journal_id TEXT NOT NULL UNIQUE,
schema_version INTEGER NOT NULL CHECK(schema_version=1),
clock_mode TEXT NOT NULL CHECK(clock_mode IN ('REAL_UTC','SIMULATED')),
data_classification TEXT NOT NULL CHECK(data_classification='FICTIONAL_ONLY'),
created_seconds INTEGER NOT NULL,
created_nanos INTEGER NOT NULL CHECK(created_nanos BETWEEN 0 AND 999999999),
creator_build TEXT NOT NULL CHECK(length(creator_build)>0),
identity_digest BLOB NOT NULL CHECK(length(identity_digest)=32)
) STRICT""",
        "command_batches" to """CREATE TABLE command_batches (
batch_number INTEGER PRIMARY KEY CHECK(batch_number>0),
command_id TEXT NOT NULL UNIQUE CHECK(length(CAST(command_id AS BLOB))>0),
first_event_sequence INTEGER NOT NULL UNIQUE CHECK(first_event_sequence>0),
event_count INTEGER NOT NULL CHECK(event_count>0),
batch_format_version INTEGER NOT NULL CHECK(batch_format_version=1),
payload BLOB NOT NULL CHECK(length(payload) BETWEEN 1 AND 16777216),
previous_digest BLOB NOT NULL CHECK(length(previous_digest)=32),
batch_digest BLOB NOT NULL CHECK(length(batch_digest)=32)
) STRICT""",
        "journal_head" to """CREATE TABLE journal_head (
singleton INTEGER PRIMARY KEY CHECK(singleton=1) REFERENCES journal_identity(singleton),
batch_count INTEGER NOT NULL CHECK(batch_count>=0),
last_event_sequence INTEGER NOT NULL CHECK(last_event_sequence>=0),
head_digest BLOB NOT NULL CHECK(length(head_digest)=32)
) STRICT"""
    ) + listOf("journal_identity", "command_batches").flatMap { table ->
        listOf("UPDATE", "DELETE").map { operation ->
            val name = "${table}_no_${operation.lowercase()}"
            name to "CREATE TRIGGER $name BEFORE $operation ON $table BEGIN SELECT RAISE(ABORT, 'Append-only evidence'); END"
        }
    }.toMap() + mapOf(
        "journal_identity_no_replace" to "CREATE TRIGGER journal_identity_no_replace BEFORE INSERT ON journal_identity WHEN EXISTS (SELECT 1 FROM journal_identity) BEGIN SELECT RAISE(ABORT, 'Immutable identity'); END",
        "command_batches_no_replace" to "CREATE TRIGGER command_batches_no_replace BEFORE INSERT ON command_batches WHEN EXISTS (SELECT 1 FROM command_batches WHERE batch_number=NEW.batch_number OR command_id=NEW.command_id OR first_event_sequence=NEW.first_event_sequence) BEGIN SELECT RAISE(ABORT, 'Existing evidence'); END",
        "journal_head_no_delete" to "CREATE TRIGGER journal_head_no_delete BEFORE DELETE ON journal_head BEGIN SELECT RAISE(ABORT, 'Required endpoint'); END"
    )
}
