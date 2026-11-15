# Pocket Aviation Trainer — Milestone 1

Pure Kotlin/JVM deterministic evidence-and-safety core. **Fictional profiles and
synthetic assessment criteria only.** There is no Android application, approved
VRS teaching content, flight-proficiency assessment, or educational efficacy claim.

The Milestone 2 development branch includes the reviewed
[versioned codecs and dependency verification](storage-contract/README.md), plus
the uncommitted Milestone 2B-1 [SQLite evidence journal](sqlite-journal/README.md).
The latter provides explicit local creation/opening, atomic batches, checksum
validation, and replay. Milestone 1 domain sources, tests, and baseline remain intact.
The sections below describe the original Milestone 1 in-memory core; its persistence
limitations do not describe the new SQLite implementation. See the journal document
for its separate test command, limitations, and short-course design requirement.

## Scope implemented

- Versioned objectives, questions, rubrics, explicit criterion/dimension results,
  pre-feedback confidence values, assessment purpose, and timestamped assistance
  availability/use with resource revisions and per-criterion relevance.
- Append-only in-memory command batches and event history, with atomic response
  plus safety-flag recording, idempotent retries, and defensive collection copies.
- Fictional instructor/SME safety designations, scoped to exact objective revision,
  dimension, and criterion. The latest designation applies to new submissions;
  old responses and flags retain their original designation and content versions.
- Immediate review flags for each incorrect safety-critical criterion, including
  assisted attempts and omitted confidence. Confident errors get elevated urgency.
  A flag is an investigation request, never an automatically confirmed deficiency.
- Explicit reviewer actions that preserve earlier dispositions. Later correctness,
  episode resolution, and designation changes do not automatically close a flag.
- Difficulty episodes, competing unconfirmed cause hypotheses, supporting and
  contrary response references, individual hypothesis review status, limitations,
  uncertainty, attributable instructor findings, and append-only revisions.
- Explicit feedback-exposure and post-feedback assistance records. These record
  synthetic exposure metadata; they do not deliver instructional content.
- Intervention lifecycle (offered, started, completed), pause/rotate records,
  versioned follow-up plans, and subsequent outcome links.
- Retrieval by learner and exact target; complete episode timelines; pending safety
  concerns, unresolved episodes, overdue follow-ups, and rotations awaiting planning.
- Evidence descriptions separating language assistance, subject assistance,
  response format, familiarity, and delayed versus immediate performance.
- An injected simulated clock, deterministic replay, and automated fictional A/B/C
  histories with 90- and 180-day time advances.

No dependencies were installed. No cloud, telemetry, network, publishing, or external
data-transmission functionality exists in this core or its test runner.

## Run tests on Windows

Prerequisites: an existing Kotlin/JVM compiler and JDK 17 or newer. The script defaults
to the compiler and Java runtime bundled with Android Studio on this machine.
It performs no dependency resolution or downloads.

From this project directory:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test.ps1
```

`Bypass` applies only to that PowerShell process; it does not change machine or user
execution-policy settings. If your policy already permits scripts, `./scripts/test.ps1`
is sufficient. Organizational policy may still require an approved script runner.

To use other existing installations:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test.ps1 -KotlinHome 'C:\tools\kotlinc' -JavaHome 'C:\tools\jdk'
```

The runner compiles all main/test sources with Kotlin warnings treated as errors,
targets JVM 17, writes `build/pat-core-tests.jar`, and executes a dependency-free
test harness. A failed assertion or compilation returns a nonzero exit code.
The ignored `build/` directory contains generated output only.

Verified here with Kotlin 2.4.0 and Android Studio's OpenJDK 25.0.4. That compiler
currently prints a JDK Unsafe deprecation warning; this is separate from the test
results. No compiler/SDK is bundled into this repository, and no Gradle setup or
Android dependencies have been introduced.

## Source layout

| File | Responsibility |
| --- | --- |
| `src/main/kotlin/pat/core/Model.kt` | Commands, events, versioned references, and evidence types. |
| `src/main/kotlin/pat/core/Policy.kt` | Deterministic validation and event decisions. |
| `src/main/kotlin/pat/core/Journal.kt` | Atomic in-memory batches, snapshots, and simulated clock. |
| `src/main/kotlin/pat/core/Engine.kt` | Command boundary, retrieval, evidence descriptions, and replay. |
| `src/test/kotlin/pat/core/CoreTests.kt` | Fictional fixtures and automated behavior tests. |
| `scripts/test.ps1` | Offline compile-and-test entry point. |

## Behavioral boundaries

Use `EvidenceEngine.execute` as the command boundary. Callers supply a stable command
ID and stable entity IDs. Retrying the same command ID and input returns the original
batch, including its timestamp. Reusing that ID with changed input is rejected.
Reusing an entity ID under a new command is rejected where the entity is unique.
An intervention intentionally reuses its ID through its lifecycle.

All writes validate against the committed history before publishing a whole batch.
Referenced evidence must belong to the episode's learner and exact target. Follow-up
outcomes must reference responses recorded after the plan. Superseding a plan must
explicitly reference its predecessor. A rotation without a plan is retained and
retrievable as awaiting planning; it is not an assessed failure.

History contains observations; projections interpret them. Nothing automatically
confirms a knowledge deficiency or a causal hypothesis. Only a registered fictional
reviewer can record an explicit finding; the core checks evidence linkage, not the
quality of the reviewer's educational judgment. Review findings can be revised while
retaining their predecessors. Reviewer registration is simulation metadata, **not
authentication or credential verification**. The fictional naming checks prevent
accidental fixture mix-ups; they do not detect whether arbitrary text describes a
real person. Do not enter real student data.

`Evidence.eligibleIndependentSuccess` is a conservative **experimental evidence
description**, not an interval advancement, mastery estimate, or certificate. It
requires a correct criterion, explicitly declared independent assessment, no actual
assistance use, at least 24 hours after the latest known relevant encounter, a new
family, and no reported guessing/uncertainty.
Omitted confidence alone does not disqualify evidence. Actual prior item/family
exposure overrides a caller's claim of novelty. A question revision does not erase
familiarity with its stable question ID.

Completed non-break interventions for the objective count as known exposure across
dimensions. The optional response exposure timestamp represents supplied fictional
context. Unknown encounter timing does not qualify as delayed evidence. Actual
language support is kept distinct from subject help; this milestone conservatively
excludes both from unaided success eligibility. Available-but-unused resources do
not count as help. Supported correctness remains recorded.
Selected reasoning does not become generated understanding. Dimension evidence
exists only for explicit scorer-supplied criteria; no other dimension is promoted.

Advancing time alone writes no events, invents no failure, and changes no response.
Backward clock writes and future exposure timestamps are rejected, rather than
silently reinterpreted. Replaying stored batches recomputes their decisions and
rejects altered output, duplicate commands, and unsupported policy versions.
This is validation of an in-memory journal, not disk backup/restore or cryptographic
tamper protection.

## Milestone 1 correction policy (v2)

### Assistance circumstances

`Assistance` records availability time, optional actual-use time, use phase, exact
resource revision, and relevance for every assessed criterion. Relevance is one of
unrelated, relevant, may reveal the answer, or unknown. All criteria must be covered
once, so an unclassified criterion cannot silently be treated as unrelated.

Availability alone is not use. Actual use requires both a valid timestamp and a
phase: before submission, during assessment, or after feedback. Submission records
can include the first two phases. `RecordFeedback` appends feedback exposure, and
`RecordPostFeedbackAssistance` appends actual later use at the current clock time.
The core rejects post-feedback use without a preceding feedback record, backdated
post-feedback use, or post-feedback help embedded into an earlier submission.
This keeps the submitted response immutable; `assistanceHistory` retrieves the
combined original availability/use and later help.

`languageAssisted` and `subjectAssisted` reflect actual pre-submission/during-assessment
use, not availability or later feedback. `answerRelevantAssistance` additionally
reports whether actual help was relevant, potentially answer revealing, or unknown
for that criterion. Even declared unrelated help excludes the response from unaided
eligibility under this conservative baseline. A future study may justify a less
restrictive criterion-specific rule; no such relaxation is implemented here.

### Individual causal-hypothesis review

Each hypothesis starts `UNCONFIRMED`, including an unknown-cause hypothesis. Its
record preserves supporting/contrary evidence, source, limitations, and uncertainty.
A registered fictional reviewer can append `SUPPORTED`, `NOT_SUPPORTED`, or
`INCONCLUSIVE` reviews. Each review carries its own evidence, limitations,
uncertainty, and rationale. Later reviews do not replace earlier events.
`hypotheses(episodeId)` exposes the latest status and full review history.

`SUPPORTED` means a reviewer considers the hypothesis supported, not that its cause
is scientifically proven. Hypothesis review never changes an episode finding,
confirms an aviation knowledge deficiency, or closes a safety concern. Those remain
separate explicit review processes. Unknown/competing hypotheses can coexist.

### Delayed evidence, practice, and feedback

The engine distinguishes **instructional exposure** from **retrieval encounters**:

| Earlier event on the same objective revision and learner | Interpretation for later evidence |
| --- | --- |
| Independent assessment response, without recorded feedback | Retrieval encounter; does not automatically become instruction. |
| Practice response | Practice exposure and retrieval encounter. |
| Unspecified-purpose response | Conservatively treated as practice; cannot itself qualify as independent assessment. |
| Corrective/explanatory feedback | Instructional exposure at its recorded delivery time. |
| Relevant, answer-revealing, or unknown-relevance actual help | Exposure at actual use time. Availability and declared unrelated help do not add instructional exposure. |
| Completed non-break intervention | Objective-wide instructional exposure, as before. |
| Unassessed criterion | Not a retrieval attempt; its later feedback can still supply exposure. |

`lastInstructionalExposureAt` and `lastRetrievalAt` remain separate evidence fields.
`delayed` requires at least 24 hours since the latest of either. Consequently, two
different question families answered two minutes apart can both be administered
independently without feedback, but the second is not another delayed success.
`independentAssessment` describes declared purpose and unaided administration;
it does not assert statistical independence between attempts.

This conservative separation recognizes that retrieval itself can affect learning,
even without feedback, while avoiding the assumption that every assessment supplies
corrective instruction. See Roediger & Karpicke (2006),
[Test-Enhanced Learning](https://doi.org/10.1111/j.1467-9280.2006.01693.x).
The 24-hour cutoff and objective-wide encounter boundary are experimental PAT
choices, not findings established by that study and not permanent mastery rules.

Evidence is projected from information recorded by submission time. Later help
cannot retrospectively make the original answer assisted. For subsequent answers,
previous practice, feedback, actual help, interventions, and retrieval encounters
override an older supplied exposure timestamp. Different learners and objective
revisions do not reset each other's timing. Cross-dimension encounters on the same
objective revision do affect the timing; scored dimension results remain separate.
Question-family diversity and stable question-ID familiarity are still checked.

### Remaining policy limits

- Purpose, resource relevance, phase, and external exposure timestamps are supplied
  fictional metadata. The core validates consistency; it cannot infer semantic
  answer leakage, verify human use, or detect unreported outside study/feedback.
- The before-submission/during-assessment phase is explicitly reported; no UI
  presentation-start tracking is implemented in this milestone.
- Feedback recording represents a corrective/explanatory resource exposure, not
  proof it was read or understood. Result-only feedback is not modeled separately.
- Timing is conservatively objective-wide. Whether unrelated sub-concepts should
  share that boundary requires content review and educational testing.
- Hypothesis confidence is qualitative. Reviewer judgments are not automatically
  validated causal diagnoses.
- Policy version is now `evidence-safety-m1-v2`. Replay rejects unsupported older
  versions rather than silently reinterpreting them. No v1 migration/compatibility
  layer is provided; there is still no persistent store to migrate.

## Automated coverage

The suite covers:

- Single safety errors at all confidence levels, assistance, exact version scope,
  criterion-level flags, original evidence preservation, review history, and no
  automatic closure after later success.
- Correct conclusions versus incorrect reasoning, all four dimensions, language
  versus aviation assistance, guessing, uncertain/unknown delay, and familiarity.
- Competing cause hypotheses, explicit/revised instructor findings, learner isolation,
  intervention stages, rotations without failure, superseded follow-up plans,
  missed follow-ups, immediate recovery, and delayed outcomes.
- Atomic rejection, immutable snapshots, idempotent/concurrent submission,
  deterministic A/B/C histories, validated replay, and clock anomalies.
- Assistance timing/relevance validation, availability versus use, post-feedback
  histories, individual hypothesis reviews/revisions, two-minute novel scenarios,
  practice versus no-feedback assessment, feedback timing, the experimental
  24-hour boundary, and criterion/learner/objective isolation.

These are software-policy tests. They establish neither educational effectiveness
nor correctness of aviation doctrine. Safety designation and scoring inputs are
synthetic fixtures, not approved aviation interpretations.

## Unfinished — further authorization required

- Room/SQLite persistence, process-death recovery, migrations, disk backup/restore.
  **All data is lost when the current process/journal is discarded.**
- Android/Compose screens, phone packaging, feedback delivery, and approved VRS
  content or answer scoring. Assistance and exposure are recorded inputs here;
  no actual language resource, translation, audio, or study material is delivered.
- Adaptive interval progression (1/3/7/14/30 days), learning-condition estimation,
  automatic corroboration rules, scaffolding selection/fading, inactivity/re-entry
  recommendations, and item selection. Time-based tests only verify evidence
  preservation and follow-up retrieval, not those future algorithms.
- Instructor dashboards, class-level analytics, real identity/qualification checks,
  notifications, and institutional access control.
- Human-subject research, independent assessment banks, educational validation,
  and any claim about operational competence.

The next proposed milestone is durable local storage with transaction/interruption
tests. It has **not** been implemented. This work stops at the authorized core.
