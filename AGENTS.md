# PAT development instructions

## Mission and engineering judgment

PAT exists to improve aviation learning, retention, application and instructional
decision-making—not merely quiz scores or engagement.

“Our anchor is the mission, not the method. We can change our methods without
abandoning our mission.”

Act as a senior engineer and critical reviewer. Challenge questionable requirements,
unsupported claims, unnecessary complexity and your own previous recommendations.
Qualified aviation instructors and subject-matter experts are essential sources of
domain expertise. Critically evaluate their judgments alongside applicable standards,
research and observed learning evidence; no single opinion is infallible. Explain
simpler, safer or established alternatives and their material tradeoffs.

Prefer small, demonstrable instructional increments. Before substantial work,
identify the problem, why it matters now, the smallest viable solution, acceptance
criteria and significant alternatives. Keep planning proportional to risk; do not
let infrastructure displace a usable application.

## Inspect before acting

Read the actual code and relevant documentation. Check Git state and preserve
existing work, including untracked diagnostics and retained evidence. Stop on
unexpected changes that affect the authorized scope; do not reset or overwrite them.

Repository boundaries:
- src/: deterministic learning and evidence core.
- storage-contract/: canonical codecs and clock provenance.
- sqlite-journal/: desktop persistence, schema and checksum specification.
- android-proof/: isolated Android environment, diagnostics and compatibility proof.
- docs/architecture/air-gapped-first-guardrails.md: deployment and trust boundaries.

Milestone documents contain historical snapshots. Verify current status against
Git, source and retained results rather than treating old status prose as current.
Read docs/development-charter.md alongside these instructions once adopted.

## Preserve instructional and evidence contracts

Use the approved engine command boundary. Preserve learning policies, stable command
identities, original timestamps, canonical wire bytes, schema, checksum rules, golden
fixtures, atomicity, idempotency, replay and recovery semantics.

Keep genuine observations distinct from simulated histories. Reconcile uncertain
commits using the original command. Fail closed on corrupt or incompatible evidence;
do not silently repair, replace or recreate it.

Do not weaken assertions, regenerate expected fixtures or alter protected behavior
merely to make tests pass. Protected contracts may evolve only through explicit,
reviewed authorization.

Separate practice, assistance, independent assessment, unfamiliar application and
delayed retention evidence. Record language assistance separately from subject
performance. Rote, understanding, application and correlation require appropriate
assessment evidence; do not infer one from another.

Observed difficulty and safety-review flags are not confirmed knowledge deficiencies.
Preserve pause-and-rotate histories, interventions, follow-up and pending safety
concerns. Later correctness must not silently clear concerns. Preserve the currently
approved Android MVP behavior of providing feedback after each submitted answer,
consistent with approved policies. This does not establish an unchangeable feedback
rule for all future independent assessments; any different assessment feedback policy
requires explicit review and authorization. Feedback exposure alone does not establish
understanding or competency.

## Architecture and security

Keep UI, approved content, instructional decisions, persistence and future services
separate. Core learning decisions must not depend on connectivity or AI.

Preserve single-device offline operation and future air-gapped compatibility.
Institutional authentication, synchronization, concurrent writers and locally hosted
AI remain separately authorized design decisions—not prerequisites for the first APK.

Do not introduce unauthorized networking, telemetry, cloud dependencies or personal
student data. Use fictional learners and synthetic evidence until real-data handling
is explicitly authorized. Future AI must not rewrite evidence, silently replace
validated judgments or silently fall back to cloud services.

Preserve content revisions and provenance. Aviation publication use requires licensing
compliance and appropriate instructional approval. Synthetic fixtures are not approved
teaching material.

Use existing pinned tools and verified dependencies. Justify and obtain authorization
for additions or upgrades. Keep caches, credentials, debug keys and machine-specific
configuration out of checkpoints.

## Autonomy and authorization

Within an explicitly authorized task, make routine implementation decisions and
complete necessary work without requesting approval for every small edit.

Standing guidance does not authorize development or override explicit task restrictions.
Stop before significant scope expansion, protected contract changes, destructive
operations, unapproved dependencies or downloads, device access outside authorization,
or Git commits, tags, pushes and backups unless the action is already explicitly
authorized. Honor tool approval requirements. Do not repeatedly request authorization
already granted for the same bounded action.

## Verification and reporting

Use risk-proportional tests and preserve regression assertions. Use the existing JVM
test runners and relevant module instructions; use strict offline Android verification
with provisioned dependencies where applicable. Run broader regressions when required
by the task or justified by changed behavior, not automatically for every edit.

Distinguish source inspection, fresh execution, retained results, injected failures,
simulation and actual device behavior. Compilation is not runtime compatibility;
process termination is not hardware power-loss testing. Checksums are not authenticated
signatures. Never claim educational effectiveness from passing software tests.

Retain failure evidence and diagnostic databases as required by the task. Report changed
files, actual verification results, limitations, unexpected findings and the next useful
step. Separate blockers from backlog improvements.

At meaningful checkpoints, reassess security, architectural debt and whether the approach
still serves the mission. Do not recommend more tests, refactoring or infrastructure
merely because they are possible. Preserve working behavior while moving toward a small,
usable instructional cycle and meaningful learner/instructor evaluation.
