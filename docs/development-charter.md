# PAT Development Charter

## Mission

Pocket Aviation Trainer helps aviation learners retain knowledge, understand concepts,
apply learning in unfamiliar situations and obtain appropriate instructional support.
It helps instructors investigate difficulties using preserved evidence.

“Our anchor is the mission, not the method. We can change our methods without
abandoning our mission.”

Quiz scores, activity counts and engagement are not substitutes for learning.
Optional engagement mechanisms, including scrolling restrictions, must justify their
educational value.

## Instructional commitments

Represent rote knowledge, understanding, application and correlation only where the
assessment design and observed performance support those distinctions. Preserve the
difference between initial learning, knowledge recovery and longer-term retention.

Distinguish assisted practice, independent performance, unfamiliar application and
retention over time. English-comprehension difficulty must not automatically become
an aviation-knowledge deficiency. Feedback and scaffolding support learning but do
not themselves prove independent understanding.

Treat errors, confidence, pause-and-rotate events and recurring difficulty as evidence
for investigation. Preserve intervention histories, follow-up and explicit human
review. A safety flag requests investigation; it does not automatically establish
deficiency, and later correctness does not automatically resolve it.

Instructor expertise informs content and design alongside research and observed
outcomes. Distinguish established findings, uncertain approaches and experimental
PAT rules. Seek additional instructor, instructional-design and research input when
it can resolve consequential uncertainty.

Support courses of different durations. Learners should demonstrate measurable
progress throughout short refreshers, transition courses and longer programs.
The 90-, 180- and 270-day simulations are test scenarios, not mandatory progression
intervals. Long-term retention requires appropriate follow-up evidence. Review the
existing experimental delayed-evidence threshold before designing course-duration
reporting; this charter does not change that policy.

## Architectural commitments

The learning engine and historical evidence remain authoritative and independent of
network services and AI. Single-device Android operation must work offline. Future
institutional deployments may use approved isolated local networks.

Keep presentation, approved versioned content, learning decisions and persistence
distinct. Preserve canonical evidence, command identity, atomic transactions,
deterministic replay and conservative recovery. Never silently rewrite history to
accommodate a platform or feature.

Connected services, institutional administration and AI are optional, separately
reviewed extensions. AI cannot silently replace validated learning judgments or fall
back to cloud services in an air-gapped deployment. Content updates require provenance,
revision control, licensing compliance and instructional approval.

Use fictional records until privacy, security and real-data handling are explicitly
approved. Compatibility proofs do not establish operational qualification, authenticated
reviewer identity, confidentiality or production readiness.

## Development priorities

Build the smallest reliable vertical slice that exposes an instructional cycle:
present versioned material, collect an answer and confidence, preserve evidence,
provide feedback and recover correctly after restart.

Preserve working functionality. Add infrastructure only when it addresses a present
requirement or material risk. Evaluate simpler established approaches before adding
custom mechanisms. Duplication and other technical debt should be assessed for actual
risk, not removed automatically.

Keep approved contracts stable unless an explicit change is reviewed and authorized.
Planning documents and this charter do not authorize implementation, deployment,
dependency changes or Git operations.

## Meaningful progress

An increment is meaningful when it:
- Delivers observable instructional value or removes a demonstrated blocker.
- Has clear acceptance criteria and proportionate verification.
- Preserves evidence and safety safeguards.
- Makes limitations and unresolved questions visible.
- Enables the next useful learner or instructor evaluation.

Passing software tests establishes specified software behavior, not learning efficacy.
Evaluate educational value using delayed retention, conceptual understanding and
application to unfamiliar scenarios, with appropriate comparison conditions and
documented assistance and assessment exposure. Do not infer improvement solely from
repeated-question scores.

Revisit methods as evidence accumulates. Distinguish immediate blockers from work that
can wait, and resist indefinite infrastructure development at the expense of a usable,
evaluated application.
