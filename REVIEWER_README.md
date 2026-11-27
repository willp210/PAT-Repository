# PAT: independent engineering review guide

Pocket Aviation Trainer (PAT) aims to improve aviation learning, retention,
application and instructor decision-making. It distinguishes rote knowledge,
understanding, application and correlation through appropriate evidence, rather
than treating quiz scores as proof of competency. The authoritative mission and
development priorities are in the [PAT Development Charter](docs/development-charter.md).

The founder is a professional aviation instructor developing PAT with AI coding
assistance. Independent human engineering review is requested to challenge the
implementation, assumptions and engineering choices. Aviation expertise and
AI-generated work both require critical evaluation.

## Review baseline and implemented scope

The completed Milestone 2C-1 baseline is commit
`734033f4a1fe64d28b9f51516b8e957ead82e8b6` on
`milestone-2-storage-contract`. This guide is a subsequent documentation addition.

- A deterministic Kotlin/JVM learning-evidence and safety core records responses,
  assistance, interventions, follow-up and safety-review concerns. A concern is
  not a confirmed deficiency; later correctness does not silently clear it.
- Versioned canonical serialization and separate real/simulated clock contexts
  preserve command identity, timestamps and evidence meaning.
- A desktop SQLite journal implements atomic append-only history, idempotent
  retries, validation, replay and conservative recovery.
- An isolated Android journal proof uses AndroidX BundledSQLiteDriver with
  explicit transactions while preserving the existing contracts. It is not a
  production Android application.
- Historical reports, diagnostic databases and recovery evidence have been
  preserved separately. Raw logs, APKs, databases, earlier diagnostic packages
  and local dependencies are not included in the committed source checkout;
  request the relevant retained evidence from the owner when needed.

All learner records and assessment fixtures are fictional or synthetic. There is
no production learner UI, instructor dashboard, validated automated question
generation, production deployment or demonstrated educational effectiveness.
Adaptive scheduling and production Android lifecycle integration are not complete.

## Historical verification and its limits

The [Android journal proof report](android-proof/journal-proof/README.md) records:

| Suite | Historical result |
| --- | --- |
| JVM regressions | 109 passed, zero failed: 42 core, 25 storage-contract, 42 journal |
| Android compatibility checks | 51 passed, zero failed: 39 adapted journal tests, two Android boundary tests, seven golden-file comparisons, three process-recovery cases |

The three Android cases interrupted the application after INSERT, after journal
endpoint update and after COMMIT, then verified recovery in a different process.
Four independent checksum reference vectors also matched. These are historical
results, not tests rerun when this guide was created.

Android execution covered one API 37/x86_64 emulator with bundled SQLite 3.50.1.
Process termination is not hardware power-loss testing. Passing these tests does
not establish broad device compatibility, production readiness, authenticated
integrity, real-learner privacy or educational effectiveness. The adapted tests
share substantial logic with the desktop suite; please assess their independence.

## Where to start

| Location | Purpose |
| --- | --- |
| [Root README](README.md) | Core behavior, policy limitations and JVM test instructions |
| [AGENTS.md](AGENTS.md) and [charter](docs/development-charter.md) | Project guidance and instructional mission |
| [Architecture guardrails](docs/architecture/air-gapped-first-guardrails.md) | Offline operation, future air-gapped deployments and trust boundaries |
| `src/main/kotlin/pat/core/` and `src/test/kotlin/pat/core/` | Engine, model, policy, journal contract and core tests |
| [storage-contract](storage-contract/README.md) | WireCodec, clock provenance, golden fixtures and dependency manifest |
| [sqlite-journal](sqlite-journal/README.md) | Desktop adapter, schema, checksum specification and journal tests |
| [Desktop recovery validation](docs/milestone-2b-2-recovery-validation.md) | JVM subprocess recovery evidence |
| [Android environment](android-proof/README.md) | Pinned build environment and verification limitations |
| [Android journal proof](android-proof/journal-proof/README.md) | Adapter, BundledConnection, AndroidJournalTests, runner, recovery harness and recorded results |

Milestone documents retain historical status statements, including old HEADs and
references to files being untracked. Use Git for current checkpoint status; do not
interpret those snapshots as the present repository state.

## Build prerequisites and reproduction

The existing JVM runners are `scripts/test.ps1`,
`scripts/test-storage-contract.ps1` and `scripts/test-sqlite-journal.ps1`.
They use PowerShell, an installed Kotlin compiler/JDK and, where required,
separately provisioned JARs verified against `storage-contract/dependencies.sha256`.
They accept `-KotlinHome` and `-JavaHome`; follow the linked module instructions.
The independent checksum procedure is `sqlite-journal/golden/reference-checksums.ps1`.

The documented Android environment pins Gradle 9.9.1, AGP 9.1.1, Kotlin 2.2.10,
JDK 25.0.4, SDK 37 and Build Tools 36.0.0. The journal proof uses AndroidX SQLite
2.7.1, annotations 1.9.1 and serialization JSON/core 1.9.0. Follow its README for
local artifact paths, strict dependency verification, offline build and emulator
execution instructions. Do not substitute newer tools merely to obtain a build.

A clean checkout alone cannot build the Android proof offline: the pinned SDK,
toolchain, Wrapper distribution, local Maven artifacts, serialization JARs and
required Gradle resolution metadata must be separately provisioned. Lockfiles and
hashes do not supply those artifacts or authenticate publisher signatures. Source
and verified backups do not by themselves prove clean-machine offline build
reproducibility. Runtime reproduction also requires an appropriate emulator.

## Requested assessment

Please begin with a read-only assessment before proposing substantial changes.
In particular, review:

- Architecture and unnecessary complexity: does the design serve the smallest
  useful instructional cycle, or add infrastructure without present value?
- Kotlin and Android quality: ownership, API boundaries, lifecycle assumptions,
  maintainability and the risks of duplicated desktop/Android journal logic.
- SQLite integrity: atomicity, retry identity, busy-COMMIT rollback, uncertain
  outcomes, error classification, schema validation and fail-closed recovery.
- Test independence and meaningful coverage: shared assumptions, omitted failure
  modes, assertions that may mirror implementation and limits of injected faults.
- Security and future privacy: trust boundaries, plaintext evidence, unauthenticated
  checksums, reviewer identity and requirements before admitting real learner data.
- Established alternatives and simplification: recommend changes only with a
  concrete benefit, migration cost and implications for evidence preservation.
- Readiness for the first functional UI: can this foundation support presenting
  versioned material, collecting an answer and confidence, preserving evidence,
  providing feedback and recovering after restart? Identify genuine blockers.

Distinguish confirmed defects, material risks, engineering preferences and
nonblocking improvements. For each significant finding, cite the file/function,
supporting evidence or reproduction, likely impact and smallest practical remedy.
Separate changes required before the first functional UI from work that can wait.
Please challenge the approach without weakening established evidence safeguards
or assuming that further infrastructure is automatically the next best step.
