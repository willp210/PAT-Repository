# Milestone 2C-1 isolated Android journal proof

Completed runtime verification on 2026-11-23 (Asia/Dubai). Fictional data only.
This is a compatibility proof, not a production application or an authorization to
change PAT's journal, learning policies, schema, serialization or evidence rules.

## Baseline and implementation boundary

Branch: `milestone-2-storage-contract`; HEAD:
`520f19563b15d70284fe166282494e3c4099414e`. All 44 tracked files remain unchanged.
The two earlier diagnostics remain intact, including all 394 files in the saved
hash inventory (their sources, ignored artifacts and retained host evidence).
No commits, tags, pushes, backup operations or dependency downloads were performed.

Eight protected files are copied byte-for-byte into an ignored generated source
directory and compiled together: Model, Policy, Journal, Engine, ClockContext,
WireCodec, JournalSchema and ChecksumV1. Same-module compilation preserves internal
visibility without changing public APIs. Generated copies were hash-compared with
their protected originals. All seven protected golden files are packaged as assets.

`AndroidSQLiteJournal.kt` retains the desktop journal's validation, replay, SQL,
sequence allocation and recovery logic. A source comparison confirmed only the
documented transport substitutions, class rename and read-only `proofSettings`
observation hook differ. `BundledConnection.kt` is a small owned-connection facade
over AndroidX prepared statements. It preserves the desktop binding/result access
conventions so the reviewed SQL and test assertions remain directly comparable.
It does not implement JDBC, pool connections, manage framework transactions, cache
authoritative evidence, or introduce another representation of evidence.

The implementation directly executes BEGIN, BEGIN IMMEDIATE, COMMIT and ROLLBACK
on the bundled driver. SQLITE_OPEN_READWRITE without CREATE prevents open from
silently creating a missing file. Create reserves a new path exclusively first.
There is no Android framework corruption handler that can delete/recreate a file.

Critical engineering tradeoffs:

- The tiny facade is retained for proof traceability; adding Room, repositories,
  coroutines, projections or a general SQL abstraction would expand this task.
- The journal port duplicates desktop storage logic. Future changes require an
  explicit parity review; no protected-source refactoring is authorized here.
- Pinned AndroidX 2.7.1 exposes native error codes in exception text on Android.
  Only its exact numeric prefix is parsed into the transport exception; unknown
  messages remain ordinary operational failures. Native causes are retained.
  Native NOTADB and busy failures plus synthetic primary/extended-code matrices
  are tested. This is a version-sensitive boundary requiring review on upgrades.

## Build and dependencies

Gradle/Wrapper 9.9.1, AGP 9.1.1, Kotlin/stdlib 2.2.10, installed JDK 25.0.4,
SDK 37, Build Tools 36.0.0 and JVM target 17 are unchanged. Bundled SQLite 2.7.1
and annotations 1.9.1 use the previously verified local Google Maven artifact
mirror. Serialization JSON/core JVM 1.9.0 reuse the existing local JARs; the new
build verifies their approved SHA-256 values before compilation. Gradle's strict
verification covers module artifacts; the explicit task covers local file JARs.
No JDBC binary is packaged. No dependencies were added or upgraded during this proof.

Builds used `--offline --dependency-verification strict`. The resumed integration
build passed with 38 actionable tasks (12 executed, 26 up-to-date). Earlier preflight
build-script mistakes were corrected only in this isolated project. In particular,
an early NO-SOURCE build was not accepted as source-compatibility evidence. The
final registration uses Android's built-in Kotlin source set, and Kotlin compilation
and DEX generation executed. The actual emulator tests subsequently exercised it.

The APK requests no permissions, has no UI, and sets allowBackup=false. Only the
x86_64 native library is packaged. minSdk 35 is a proof configuration, not a PAT
device-support commitment. Only API 37 was executed. No largeHeap override is used.

## Executed results

Actual environment: Medium_Phone_API_37.0 / emulator-5554, x86_64, API 37.
Fingerprint: `google/sdk_gphone64_x86_64/emu64xa:17/CE2A.260420.051.A2/16418371:user/release-keys`.
Normal application max heap: 201,326,592 bytes (192 MiB).
Bundled SQLite runtime: **3.50.1**.

Schema 1 is exactly the protected JournalSchema definitions: three STRICT tables
(`journal_identity`, `command_batches`, `journal_head`) and seven immutability
triggers. Unexpected, missing or altered schema objects reject. Format 1, checksum
V1 and policy `evidence-safety-m1-v2` remain unchanged.

The owned journal connection read back:

| Setting | Actual value |
| --- | --- |
| journal_mode | delete |
| synchronous | 3 (EXTRA) |
| foreign_keys | 1 |
| busy_timeout | 5000 ms |
| recursive_triggers | 1 |
| trusted_schema | 0 |
| user_version | 1 |

| Required compatibility check | Outcome |
| --- | --- |
| Exact schema and required PRAGMAs | PASS |
| Exclusive creation, validated reopen, missing/invalid-file refusal | PASS |
| Seven protected canonical golden payloads | PASS; exact re-encoded bytes |
| Four fixed independent checksum vectors | PASS |
| Atomic response and associated safety flags | PASS; rollback injections after INSERT, endpoint update and before COMMIT |
| Event ordering and nanosecond timestamps | PASS; real and simulated modes |
| Identical command retry | PASS; original batch/timestamp, no callback or duplicate |
| Conflicting command-ID reuse | PASS; rejects without mutation |
| Busy BEGIN/COMMIT | PASS; real independent connection contention, explicit rollback, same journal remains usable |
| Unknown commit outcome | PASS; injected post-COMMIT lost acknowledgement invalidates connection; reopening reconciles original ID |
| Corrupt/incompatible history | PASS; no repair, including missing safety event with recomputed chain |
| Instructional evidence and pending safety after reopen | PASS; day 0/1/14/60 histories, language assistance, interventions, hypotheses and follow-up |
| Exact 16 MiB batch boundary | PASS; exactly 16,777,216 bytes accepted/reopened; extra answer character rejects before insertion |
| Actual process interruption | PASS at AFTER_INSERT, AFTER_HEAD and AFTER_COMMIT |

Android totals: **51 passed, zero failed**: 39 adapted non-process journal tests,
two Android boundary tests, seven golden-file comparisons and three process tests.
The 39 test bodies were mechanically compared with the approved desktop suite:
assertions are unchanged; only entry point, transport names, fixture paths and
logging were adapted. Exact test names/results appear below.

JVM totals from the pre-interruption portion of this assignment: **109 passed,
zero failed** (42 core, 25 contract/dependency, 42 journal). Their retained logs
were inspected on resume; they were not unnecessarily rerun on 2026-11-23 because
no protected JVM files changed. The independent PowerShell reference also matched:

| Vector | SHA-256 |
| --- | --- |
| Identity | 152ea06a6bcaf1075b3a952762911c4872d8c1e0276e9d7b90479cbf5fd90d5e |
| Genesis | 95aec96283ac69c745d09b532c3b4098029c233d9cabe1efdf67da77e71f7d3e |
| Batch 1 | cd983f86d1cbc78a5a4dd17aaa546d1230b22bbee33e0f27c66c8e564cec8de7 |
| Batch 2 | dae0f0c3b83aea6d1826d4c7afc4c6a0a803c621a4bcd552b7107dfaf5107e6a |

## Actual process recovery and retained evidence

The host waits for a boundary marker and checks the live writer PID, force-stops
only `pat.journalproof`, confirms termination, then launches verification in a
different PID. Each case has a unique app-private database. No test deletes evidence.

| Boundary | Writer / verifier PID | Result |
| --- | --- | --- |
| AFTER_INSERT | 4202 / 4249 | Prior complete history recovered; original command appends once |
| AFTER_HEAD | 4279 / 4324 | Prior complete history recovered; original command appends once |
| AFTER_COMMIT | 4354 / 4400 | Committed batch recovered; retry returns it without another append |

Reopening validates the complete chain and endpoint; exact batches are compared
with the reference history before and after reconciliation. Repeated retry and
conflicting input are checked. Assistance, independent improvement, episode history,
completed follow-up and two pending safety concerns remain intact.

An initial host attempt stopped because Windows PowerShell treated an expected
missing-marker stderr message as fatal. Only the polling error handling was fixed.
That database/log remained intact, its waiting proof process was stopped, and all
three cases were rerun in new directories. No journal-test failure was hidden.

Retained host evidence (ignored under `build/`):

- `integration-build.txt`
- `android-suite-first.txt`
- `process-recovery.txt` (initial host harness failure)
- `process-recovery-corrected.txt`
- `recovery-e2cb0a1171f4405ea1143762765a62cc/` (successful writer/verification logs)
- `recovery-52f030b5f9fd4527b943784447a1d379/` (initial host attempt)
- `jvm-core.txt`, `jvm-contract.txt`, `jvm-journal.txt`, `reference-checksums.txt`
- `preserved-diagnostic-hashes.json`

Device suite evidence:
`/data/user/0/pat.journalproof/files/journal-3b6bc80e-be45-4f5f-9c3f-c59c63e47690/`.
Process-test database directory identifiers and reports are in the corrected host
transcript. The emulator was shut down after testing. All packages/data are retained.

| Artifact | SHA-256 |
| --- | --- |
| Proof APK | 9f27ea25cbfc802e6ab775c18c5b32e4de9baae56e9699c9e3d4d6815988f4a0 |
| Android suite transcript | c011f11bbe0d490fe88485d7d50155aa223d8ab975efeae05114659d74f60155 |
| Corrected recovery transcript | 5d85b9263458c4ad7bb5034659eccce6beffc92a4479e7c1adff1143e524189b |

## Files and reproduction

All 13 proposed proof files are untracked under `android-proof/journal-proof/`:

```text
README.md
build.gradle.kts
settings.gradle.kts
gradle.properties
gradle/verification-metadata.xml
environment-check/build.gradle.kts
environment-check/gradle.lockfile
environment-check/src/main/AndroidManifest.xml
environment-check/src/main/kotlin/pat/storage/AndroidSQLiteJournal.kt
environment-check/src/main/kotlin/pat/storage/BundledConnection.kt
environment-check/src/main/kotlin/pat/storage/AndroidJournalTests.kt
environment-check/src/main/kotlin/pat/storage/JournalProofRunner.kt
test-process-recovery.ps1
```

During the resumed session, only AndroidJournalTests.kt and JournalProofRunner.kt
were modified; test-process-recovery.ps1 and this README were added. Existing proof
implementation/build work was preserved. Generated build output, local.properties,
caches and debug signing material remain ignored. No protected file was staged.

Build from the repository root:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.local-deps/android-build/gradle-user-home'
$env:TEMP = Join-Path (Get-Location) '.local-deps/android-build/temp'
$env:TMP = $env:TEMP
$env:ANDROID_USER_HOME = Join-Path (Get-Location) '.local-deps/android-build/android-user-home'
.\android-proof\gradlew.bat -p android-proof/journal-proof --offline --no-daemon --dependency-verification strict :environment-check:assembleDebug
```

After separately authorized launch of the named AVD on emulator-5554:

```powershell
$adb = 'C:\Users\USER\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb -s emulator-5554 emu avd name
& $adb -s emulator-5554 install -r android-proof/journal-proof/environment-check/build/outputs/apk/debug/environment-check-debug.apk
& $adb -s emulator-5554 shell am instrument -w pat.journalproof/pat.storage.JournalProofRunner
powershell -NoProfile -ExecutionPolicy Bypass -File .\android-proof\journal-proof\test-process-recovery.ps1
```

Require explicit JOURNAL PROOF PASS, not merely ADB exit status. The process harness
checks pass markers and PID separation. Do not run it on a physical device. Restoring
source alone does not provision SDK/dependencies or establish an offline build.

## Remaining limits

Only this API 37/x86_64 emulator image and debug build were tested. Full-history
validation is deliberately expensive; no production performance claim is made.
The 16 MiB test passes with this heap but does not prove every evidence shape fits
every phone. No physical power loss, storage exhaustion, hardware faults, broad
concurrency stress, authenticated integrity, encryption or operational qualification
has been established. Process termination is not power-loss durability. No UI,
adaptive scheduling, Android lifecycle integration or real learner data is included.

Known build warnings: SDK XML parser/version mismatch, Gradle deprecations, and a
redundant payload-null check inherited from JDBC (the native facade returns non-null
bytes). No warning suppression or toolchain upgrade was used. The diagnostic build
uses the existing experimental policy unchanged; no claim of learning efficacy.

The completed proof is ready for independent review, not automatic production use
or a checkpoint. No additional implementation is authorized by these results.

## Individual Android suite outcomes

- PASS protected golden exact bytes assisted-response-command-v1.json
- PASS protected golden exact bytes hypothesis-review-event-v1.json
- PASS protected golden exact bytes real-registration-batch-v1.json
- PASS protected golden exact bytes registration-command-v1.json
- PASS protected golden exact bytes registration-event-v1.json
- PASS protected golden exact bytes safety-flag-event-v1.json
- PASS protected golden exact bytes simulated-registration-batch-v1.json
- PASS checksum v1 fixed independent identity genesis and consecutive batch golden vectors
- PASS explicit creation creates exactly three tables and validates an empty genesis on reopen
- PASS creation refuses existing files and opening never creates missing or replaces invalid files
- PASS complete batches timestamps and contiguous event sequences survive close and reopen
- PASS identical retries precede backward timestamp checks and never rerun callback after reopen
- PASS new backward timestamps reject while equal timestamps append in order
- PASS real and simulated stores preserve nanoseconds without reading or advancing a clock
- PASS day-0 history reconstructs assistance interventions reviews outcomes and pending safety
- PASS day-1 history reconstructs assistance interventions reviews outcomes and pending safety
- PASS day-14 history reconstructs assistance interventions reviews outcomes and pending safety
- PASS day-60 history reconstructs assistance interventions reviews outcomes and pending safety
- PASS failure at AFTER_INSERT rolls back response safety events metadata and endpoint together
- PASS failure at AFTER_HEAD rolls back response safety events metadata and endpoint together
- PASS failure at BEFORE_COMMIT rolls back response safety events metadata and endpoint together
- PASS lost acknowledgement invalidates connection and reopening resolves original command once
- PASS failed callbacks empty events and policy-inconsistent events append nothing
- PASS strict Unicode and oversized complete batch reject without truncation or partial evidence
- PASS exact 16 MiB complete batch is accepted and one answer byte beyond rejects before INSERT
- PASS SQL classification recognizes only corruption families and preserves original causes
- PASS integrity code after COMMIT retains uncertain-outcome precedence and original cause
- PASS stored payload mutation fails closed without rewriting the altered bytes
- PASS batch_digest corruption is rejected
- PASS previous_digest corruption is rejected
- PASS endpoint and identity digest corruption are rejected
- PASS missing suffix and reordered batch metadata cannot masquerade as complete history
- PASS unsupported schema versions fail explicitly
- PASS unsupported indexed format wire version policy and clock mode fail explicitly
- PASS malformed and incomplete payloads fail closed
- PASS ordinary SQL update deletion and replacement of history are blocked
- PASS missing guard or unexpected schema objects are detected
- PASS missing safety event is rejected by replay even with recomputed valid chain and endpoint
- PASS decoded output cannot mutate committed nested evidence
- PASS separate journal instances observe committed state without stale sequence allocation
- PASS busy BEGIN does not decide or append and the same command can be retried
- PASS busy COMMIT is explicitly rolled back and does not leave a partial response or held transaction
- PASS canonical bytes and NUL Unicode command identifiers are preserved without extra text restrictions
- PASS caller mutation after submission cannot change input snapshots or persisted response lists
- PASS real UTC action recorder supports actual observations without simulation advances
- PASS closed journal rejects further operations
- PASS Android owned connection exact schema and all required PRAGMAs
- PASS Android native error transport preserves code cause and unknown-message distinction
