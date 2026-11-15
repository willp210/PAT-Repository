# Milestone 2, first increment: wire format and dependency verification

This directory adds codecs and clock provenance, **not persistent evidence storage**.
All profiles, criteria, answers, reviewer identities, and golden files are fictional.
Milestone 1 domain sources, policy `evidence-safety-m1-v2`, and its 42 tests are unchanged.

## Clock contract correction

The earlier proposed mandatory simulation clock in every database is withdrawn.

- `REAL_UTC`: real-world operation uses `RealUtcClock`, backed by `Clock.systemUTC()`.
  Submitted instants remain genuine observations. No artificial day advances,
  persisted simulation cursor, or equality with a simulation cursor are required.
- `SIMULATED`: tests use the existing `SimulatedClock`. Its 90-/180-day behavior is
  preserved. Future simulation-only storage may retain a cursor and control history.
- Future store identity should fix its clock mode explicitly. Only simulated stores
  will need optional simulation settings/history; production stores will have none.
- `ClockedBatch` labels provenance outside the existing `Batch` domain type. It
  contains no simulation cursor. The codec never reads a clock, invents a timestamp,
  adjusts time, or advances the learning state.
- An unauthenticated clock-mode label is not proof a timestamp came from trusted
  hardware. Test injection of a fixed `Clock` is supported without changing policy.
- `ActionRecorder` captures one observation instant for a newly observed action and
  passes it to a command factory and the existing engine boundary. This is necessary
  for the unchanged strict rule that post-feedback `usedAt` equals the recorded
  action time: two independent real-clock reads would generally differ. The captured
  instant is genuine, not advanced or persisted simulation state. Do not use the
  factory to replace an earlier actual-use timestamp with a new one. Retries must
  reuse the original command, including its original timestamps, rather than rebuild
  it with the new time. The existing command-ID conflict checks remain unchanged.
- Existing backward-time rejection remains in force. A real system-clock rollback
  may reject a new submission; automatic timestamp smoothing or changing this rule
  would need separate review. Duplicate-command retry still returns the original
  batch before the time check, exactly as in Milestone 1.

There is no fundamental domain change: both clock implementations satisfy the
existing `LearningClock` interface, and the original model is untouched.

## Exact dependency pins and provisioning

| Artifact | Version |
| --- | --- |
| `org.xerial:sqlite-jdbc` | `3.54.1.0` (embedded SQLite `3.54.1`) |
| `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm` | `1.9.0` |
| `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm` | `1.9.0` |

The existing Kotlin 2.4.0 compiler/stdlib, JVM target 17, and Android Studio's Java
25.0.4 runtime were used for verification. No serialization compiler plugin,
Gradle, SLF4J provider, Room, or Android application dependencies were added.

JARs are provisioned in the ignored project-local `.local-deps/` directory. The
approved artifacts were downloaded from these Maven Central paths under
`https://repo.maven.apache.org/maven2/`:

- `org/xerial/sqlite-jdbc/3.54.1.0/sqlite-jdbc-3.54.1.0.jar`
- `org/jetbrains/kotlinx/kotlinx-serialization-json-jvm/1.9.0/kotlinx-serialization-json-jvm-1.9.0.jar`
- `org/jetbrains/kotlinx/kotlinx-serialization-core-jvm/1.9.0/kotlinx-serialization-core-jvm-1.9.0.jar`

Each downloaded JAR matched its published `.sha256` value. The pinned values are
in `dependencies.sha256`. The offline test script checks each JAR against that
manifest before compiling. Wrong or missing JARs stop execution; the script does
not download anything. Checksums detect byte mismatches, not authenticated publisher
identity. Retain upstream licenses if these artifacts are redistributed later.

SQLite may extract its native library into the host's temporary directory as part
of normal local loading. Its availability and permissions remain deployment
requirements; there is no startup network resolution or remote-resource URL use.

## Run verification

From the project root, after local JAR provisioning:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-storage-contract.ps1
```

The first command runs the unchanged original 42-test suite. The second compiles
the original main sources plus this directory with warnings treated as errors, then
runs the new dependency/codec suite. Both scripts accept `-KotlinHome` and `-JavaHome`.
Artifacts and captured output belong in ignored `build/`. A failed assertion or
compilation returns a nonzero exit status.

Dependency smoke tests use one in-memory SQLite connection and one disposable,
schema-free scratch database under `build/` to verify actual `DELETE` journal mode
and `EXTRA` synchronization (read-back value `3`). The scratch file is deleted on
normal completion. This is not a PAT journal or a durability/recovery test.

The installed compiler emits a JDK Unsafe deprecation warning, and SQLite native
loading emits a JDK 25 native-access warning. Those warnings do not establish a test
failure. Future packaging should explicitly address JDK native-access requirements.

## Format 1

`WireCodec` exposes command, event, and complete-batch encode/decode functions.
Every current command and event has an explicit stable discriminator. Renaming a
Kotlin class does not rename its stored discriminator.

Each envelope contains `format`, `payload`, and `version`. Supported formats are
`pat.command`, `pat.event`, and `pat.batch`, with version string `1`.
A batch payload additionally requires `clockMode` and the complete domain batch.
Database-schema version is deliberately absent: no database schema exists yet.
Learning-policy version stays in each original entry, independently of wire version.
Only the reviewed baseline policy is accepted for complete batches in this increment;
there is no historical-policy registry or migration fallback yet.

Canonical byte rules:

- Strict UTF-8 with no BOM; keys sorted in ASCII order (all defined keys are ASCII).
- No whitespace outside strings. All fields, including default values and nulls,
  are explicit. Unknown, omitted, or duplicated fields are rejected.
- Strings use `\"`, `\\`, and the short control escapes `\b`, `\f`, `\n`, `\r`, `\t`.
  Other U+0000–U+001F controls use lowercase `\u00xx`; other characters remain UTF-8.
  Slashes are not escaped, and Unicode is not normalized. Unpaired surrogates fail.
- Integer values are strings with canonical signed decimal spelling, no plus sign,
  leading zeros, or negative zero. Overflow is rejected. Boolean values remain JSON
  booleans. No floating-point payload values are supported.
- Instants use `seconds` and `nanos` integer strings; nanos must be 0–999999999.
  Original nanosecond precision and pre-epoch values are retained.
- Arrays preserve order and empty values. No sorting of response evidence, assistance,
  or event arrays is performed.
- Enum values use the reviewed symbolic names; unknown names fail rather than default.
- Payload limit: 16 MiB. Nesting limit: 64. Limits fail explicitly, without truncation.

Decoding re-encodes and compares exact bytes, so parser map behavior cannot silently
accept duplicate fields, alternate escapes, or unknown fields. Golden byte tests
pin this representation independently of library formatting defaults.

Batch checks require nonempty entries, positive contiguous sequences, matching
command IDs and instants, and supported entry policies. They **do not** establish
that a response was correctly scored, that references exist in an earlier journal,
or that a command generated its events. Existing `EvidenceEngine.replay` performs
the latter semantic validation when supplied the complete decoded history. There
is no checksum/hash-chain implementation or authentication claim in this increment.

Standalone command/event codecs preserve their supplied fields, including combinations
that a domain policy might reject. Wire validity must not be confused with policy
acceptance. No decoding step executes commands or modifies domain history.

## Golden files and tests

Seven handwritten one-line golden files cover registration commands/events, assisted
responses with Unicode and precision timestamps, hypothesis review, safety flags,
and both clock modes. The payload bytes are the single line, excluding the text
file's final line terminator; this keeps source-control CRLF/LF conversion separate
from the canonical wire format. Runtime codecs reject payload line terminators.

Tests additionally cover all 15 command types and all 16 event types, every enum
alternative, populated/null optional fields, immutable decoded collections, lists,
malformed input, resource limits, unknown policy/format values, locale independence,
and decoded-history replay with safety flags and 90-/180-day advances.

Future fixture changes require explicit format review. Tests never regenerate or
rewrite the golden files to accommodate encoder output.

## Deliberately unfinished

- Persistent SQLite journal, store identity tables, migrations, corruption recovery.
- Database batch transactions, durable duplicate handling, or crash/power-loss claims.
- Hash chains, backups, restore activation, authenticated identities, signatures.
- Adaptive learning progression, scheduling changes, VRS content, or real learner data.
- Android/Room integration and packaging decisions.

No production database exists and no simulation state has been imposed on one.
Further implementation requires a separately authorized increment.
