# Milestone 2B-1: minimal persistent SQLite evidence journal

Implemented for independent review; not staged or committed. Desktop Kotlin/JVM,
fictional learners and synthetic evidence only. The original `Journal` interface,
Milestone 1 policy and tests, approved `WireCodec`, and `ClockContext` are unchanged.
The earlier `storage-contract/README.md` describes the completed 2A increment;
this document describes the additional, separately authorized storage increment.

## Run verification

From the repository root:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-storage-contract.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-sqlite-journal.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\sqlite-journal\golden\reference-checksums.ps1
```

The dedicated SQLite runner compiles core main sources, contract main sources, and
the new journal sources/tests. It verifies all existing dependency SHA-256 pins
before compiling; it neither downloads nor installs anything. Compiler/runtime
defaults and `-KotlinHome`/`-JavaHome` overrides match the 2A runner. Kotlin 2.4.0,
JVM target 17, Java 25.0.4, sqlite-jdbc 3.54.1.0 (SQLite 3.54.1), and serialization
JSON/core 1.9.0 remain the approved environment. Existing JDK Unsafe deprecation
and SQLite native-access warnings remain; they are not assertion failures.

Build JARs go into ignored `build/`. Dedicated integration databases go into a
uniquely named `PAT-M2B1-fictional-*` directory under the JVM local temporary
directory, outside project artifacts. The runner prints its location and retains
files, including intentional corruption fixtures. It does not delete databases or
SQLite recovery files. UNC and visibly OneDrive-named temporary paths are rejected;
this is not a general synchronization-service detector. Use a local unsynchronized
temporary directory. The original 2A dependency smoke test still uses its existing
ignored, schema-free scratch database in `build/`.

## API and schema

`SQLiteJournal.create(path, mode, creatorBuild, createdAt, journalId)` reserves a
new file exclusively. The final two arguments default to genuine current UTC and
a random UUID; tests can provide fixed identity values. `open(path)` requires an
existing regular file and uses SQLite URI `mode=rw`, preventing accidental creation.
Neither operation creates parent directories. Existing files are never overwritten.
Failed initialization leaves the reserved file for investigation; do not call create
again expecting it to replace the file. Investigate using explicit open. No cleanup
or automatic recreation is attempted. `close()` releases the owned connection.

Exactly three STRICT tables comprise schema 1:

| Table | Content and constraints |
| --- | --- |
| `journal_identity` | Singleton key 1; unique canonical UUID; schema 1; fixed REAL_UTC or SIMULATED mode; FICTIONAL_ONLY classification; creation seconds/nanos; nonblank build identifier; 32-byte identity digest. |
| `command_batches` | Positive contiguous batch number; unique command ID (binary text equality); unique first sequence; positive event count; batch format 1; exact canonical BLOB, 1..16 MiB; previous/current 32-byte digests. |
| `journal_head` | Singleton key referencing identity; batch count, last sequence, chain head. Starts at count/sequence zero and genesis digest. |

Triggers reject ordinary UPDATE/DELETE of identity and batches, and INSERT OR
REPLACE collisions even on external connections without recursive triggers enabled.
Endpoint deletion is blocked. The endpoint is updated only inside the append
transaction through the application API. Exact table/trigger SQL is checked against
schema 1, including the absence of unexpected objects; equivalent hand-edited schema
is intentionally not silently accepted. SQL constraints complement application checks
for canonical identity, cross-row sequencing, endpoint consistency, and domain validity.
Foreign keys are enabled and checked. There are no independently writable evidence
projections. No migrations, auxiliary audit tables, or simulation cursor exist.

## Transactions, retries, and failure behavior

Each instance owns one synchronized connection. Settings are applied/read back:
DELETE journal, EXTRA synchronous (3), foreign keys enabled, busy timeout 5000 ms,
recursive triggers enabled. Trusted schema is disabled. Existing non-DELETE stores
are rejected rather than converted. There is no connection pool or OS writer lease.

Every submission snapshots input, starts BEGIN IMMEDIATE, validates the current
stored snapshot, and checks command identity before new-command timestamp validation
or the supplied decision callback. Identical input returns the original batch,
including original timestamp. Conflicting reuse rejects. New commands retain the
unchanged equal/backward-time rules and event sequencing beginning at one.

For a new command, the existing callback supplies events; the complete candidate is
encoded/decoded with the unchanged codec and checked using existing deterministic
replay. In one transaction, the canonical BLOB, all batch metadata, checksum, and
endpoint are written. Only successful COMMIT permits acknowledgement. No safety or
instructional decisions are implemented by storage.

All reads and appends validate schema, identity, bounded canonical payloads, clock
provenance, indexed metadata, sequence, checksums, endpoint, SQLite integrity, and
foreign keys within one transaction snapshot. Opening always replays the full
history. A digest marker remembers the last semantically verified chain only;
unchanged chains need not rerun policy replay on retries. The entire stored chain
is still read and verified each time. A changed chain from another connection is
replayed before use. The marker contains no evidence and cannot authorize a chain
whose bytes or metadata fail validation. New candidates are replayed before writing.

| Failure | Behavior |
| --- | --- |
| Busy at BEGIN | No callback or append; report `JournalBusyException`. Caller may retry unchanged command ID/input. |
| Busy at COMMIT | Explicit ROLLBACK before reporting busy; no automatic rerun of the callback. |
| Callback, validation, encoding, insert, or endpoint failure | Roll back the transaction; preserve prior committed history. |
| Non-busy commit failure or lost acknowledgement | Close/invalidate the suspect connection and throw `CommitOutcomeUnknownException` carrying the original command ID. Reopen, validate, and resolve that ID by retrieving/retrying the exact original command. No automatic resubmission. |
| Rollback failure | Invalidate conservatively and require the same reconciliation workflow. |
| Corrupt records, identity, chain, endpoint, or semantic replay | Refuse normal operation; no repair, truncation, rewriting, or manufactured events. |
| Unsupported schema, format, policy, or clock mode | Explicit `IncompatibleJournalException`; no migration or fallback. |
| Missing/invalid file | Reject; do not create a replacement. SQLite CORRUPT (11) and NOTADB (26), including extended codes, become CorruptJournalException with the original SQLException as cause. Other operational SQL errors remain unchanged. Busy and uncertain-commit handling takes precedence. |

SQLite performs its own rollback-journal recovery. This module never deletes or
renames recovery files. Reopening is not a read-only forensic operation: normal
SQLite recovery can write. No separate recovery, backup, or restoration feature is
implemented. SQLite's transaction rules explain why busy COMMIT needs explicit
handling: <https://www.sqlite.org/lang_transaction.html>. Synchronization settings
are documented at <https://www.sqlite.org/pragma.html#pragma_synchronous>.

## Approved representability boundary

Persistent commands must produce a complete batch representable by the unchanged
2A codec: strict Unicode, exact format 1, depth 64, maximum 16 MiB **for the whole
serialized batch**, including repeated command/event data. Reject before INSERT,
never truncate or modify answers. The in-memory engine remains unrestricted by
this storage boundary. Command IDs retain Unicode and embedded NUL support; SQL
byte-length checks avoid introducing SQLite's NUL-sensitive text-length restriction.

Follow-up verification confirms there is no independent string-length ceiling in
the approved codec. Canonical UTF-8 encoding precedes the total-byte size check;
depth validation follows it. The original ASCII answer of MAX_BYTES/2 + 1 appears
in both command and response event, so those two copies alone exceed 16 MiB.
The strengthened test verifies standalone command encoding and policy acceptance,
then checks that batch rejection originates at the codec's byte-size guard.
A separate deterministic test accepts exactly 16,777,216 serialized bytes and
rejects one extra answer character (two extra serialized bytes) before INSERT.
It checks unchanged batches, responses, safety concerns, and all endpoint fields,
then commits/reopens the exact-limit batch. No codec restrictions were changed.

## Exact checksum specification, version 1

`||` denotes concatenation. UTF8 is strict, without BOM, terminator, or normalization.
U32 is unsigned four-byte big-endian. U64 is unsigned eight-byte big-endian, restricted
to 0..Long.MAX_VALUE for counters/lengths. I64 is signed two's-complement eight-byte
big-endian. LP(bytes) = U64(byte length) || bytes. All digests below are raw 32 bytes,
not hexadecimal text. SHA256 denotes the standard SHA-256 digest.

```
I = SHA256(
    LP(UTF8("PAT/JOURNAL-IDENTITY/v1")) ||
    LP(UTF8(canonical_lowercase_hyphenated_journal_uuid)) ||
    LP(UTF8(clock_mode)) || LP(UTF8("FICTIONAL_ONLY")) ||
    I64(created_seconds) || U32(created_nanos) || LP(UTF8(creator_build)))

G = SHA256(LP(UTF8("PAT/BATCH-GENESIS/v1")) || I)

H[n] = SHA256(
    LP(UTF8("PAT/BATCH-CHECKSUM/v1")) || I ||
    U64(batch_number) || U64(first_event_sequence) || U64(event_count) ||
    U32(batch_format_version) || previous_digest || LP(exact_canonical_batch_blob))
```

Previous digest is G for batch 1 and H[n-1] thereafter. Schema version is separately
validated, not part of I. All other identity fields are included. Command identifiers,
timestamps, policy versions, responses, assistance, and event order are covered by
the exact BLOB; indexed SQL fields must match its decoded contents.

Fixed vectors are asserted in the Kotlin tests and independently reproducible with
`golden/reference-checksums.ps1`, using .NET SHA-256 and explicit endian framing.
The script does not invoke Kotlin or rewrite expected values. It now requires
exactly one nonblank fixture line rather than silently taking the first. Its identity uses
UUID `12345678-1234-4234-8234-123456789abc`, REAL_UTC, creation seconds -123/nanos
987654321, and build `synthetic-Ω-😀`. Batch 1 uses the existing 2A real-registration
golden line without its terminator. Batch 2 changes command ID/sequence to 2, learner
to fictional-b, label to `Fictional Ω 😀`, and both timestamp nanos to 123456790.

| Vector | SHA-256 |
| --- | --- |
| I | `152ea06a6bcaf1075b3a952762911c4872d8c1e0276e9d7b90479cbf5fd90d5e` |
| G | `95aec96283ac69c745d09b532c3b4098029c233d9cabe1efdf67da77e71f7d3e` |
| H1 | `cd983f86d1cbc78a5a4dd17aaa546d1230b22bbee33e0f27c66c8e564cec8de7` |
| H2 | `dae0f0c3b83aea6d1826d4c7afc4c6a0a803c621a4bcd552b7107dfaf5107e6a` |

Tests also change identity nanoseconds/Unicode, payload, sequence, count, format,
previous digest, and ordering to verify digest sensitivity. Checksums detect
corruption/inconsistency; they do not authenticate reviewers or defend against an
attacker rewriting a consistent database. An older valid complete database cannot
be identified as a rollback without an independent trusted anchor.

## Evidence and course-duration requirement

PAT must support assessment throughout short refresher courses, two-week courses,
60-day transition courses, and longer programs. Storage imposes no waiting period
before recording or reconstructing evidence. The existing experimental 24-hour
delayed-evidence classification is unchanged. Software simulations at 90, 180,
and 270 days are not mandatory instructional assessment intervals.

Future course reporting must distinguish assisted performance, independent
understanding, application to unfamiliar situations, and retention supported by
appropriate follow-up evidence. It must examine the existing delayed-evidence
definition before using it for course-duration reporting and must not claim
long-term retention without follow-up evidence. No reporting or progression
features are implemented here.

The integration histories exercise absolute days 0, 1, 14, and 60. They compare
complete persisted/reopened batches and replay against the unchanged in-memory
engine, including language assistance, subsequent feedback assistance, independent
improvement, intervention lifecycle, pause/rotate, follow-up outcome, hypothesis
review, and pending safety concerns. Improvement never clears a safety flag.
Clocks are caller-supplied observations; opening never reads/advances a simulated
clock. REAL_UTC is provenance, not authentication of a timestamp.

## Verification scope and remaining work

The 39 integration tests include exclusive creation/open refusal, exact reopen,
sequence/time preservation, duplicate/conflict handling, rollback at three write
boundaries, lost acknowledgement, actual local BEGIN/COMMIT lock contention,
corruption/version failures, immutability, serialization boundary rejection,
golden checksums, and rejection of a missing safety event even after its chain
and endpoint are recomputed. Test-only internal hooks throw at explicit transaction
boundaries; these are not process-kill or hardware fault simulations.
The follow-up adds exact-size boundary coverage, a narrow SQLite primary/extended
error-code classification matrix, and a check that integrity-coded errors after
COMMIT still produce an uncertain-outcome failure with the original cause.
Error-code definitions: <https://www.sqlite.org/rescode.html>.

Full-history validation is deliberately simple and expensive. Replay and existing
policy scans do not establish production-scale performance; there is no projection
cache, incremental policy engine, connection pool, or exclusive process ownership.
Runtime exceptions and SQL errors are surfaced rather than silently coerced into
new evidence. Exact schema matching intentionally requires review for any changes.

Not implemented or established: subprocess interruption stress, real power-loss
durability, extensive competing-process tests (2B-2), migrations, backup/restore
features, encryption, authenticated reviewers, signatures, Android integration,
adaptive scheduling, dashboards, operational qualification, or learning efficacy.
Storage is plaintext and inherits local filesystem permissions. Use fictional data
only. Drive failure protection and real-data privacy require later approved work.
