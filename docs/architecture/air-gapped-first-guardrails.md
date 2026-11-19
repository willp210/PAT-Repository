# PAT air-gapped-first architecture guardrails

Recorded 2026-11-19. Requirements and future acceptance criteria, not an
implementation authorization or a claim of deployment readiness. Fictional learners
and synthetic evidence remain mandatory. This document does not supersede approved
engine policies, wire formats, journal schema, or recovery contracts.

## Inspected baseline and verification limits

- Branch: `milestone-2-storage-contract`.
- HEAD: `69273313f569f3f114c774f2d3a77c467af297cc` (Milestone 2B-1).
- Milestone 2A: `83021fa4a30330c4a1df84e364f7d98dd0750a2e`.
- `milestone-1-baseline`: `0118deab379b7743a0705962d20c285aaceb1b0e`.
- Working tree was clean before this document; protected Milestone 1 sources/tests/
  runner and Milestone 2A contract/fixtures/runner matched their checkpoints.
- Latest saved text results located under `build/` were the 2026-11-15 checkpoint
  logs: `milestone2-checkpoint-core.txt` reports 42 passes and
  `milestone2-checkpoint-contract.txt` reports 25 passes, zero failures.
  No saved 2B-1 run transcript was found there. The previously reported 39 journal
  passes and 106 combined passes remain historical reports, not freshly executed
  results. The journal README describes the 39-test coverage and its limitations.
- No tests, builds, dependency downloads, or runtime/network experiments were run
  for this documentation assignment. Source inspection is not deployment validation.

The root and journal READMEs retain stale wording describing 2B-1 as uncommitted.
Git establishes the checkpoint above. Existing files are deliberately untouched;
earlier milestone documents also contain limitations specific to their own scope.

## Deployment requirements

| Mode | Required behavior | Scope |
| --- | --- | --- |
| Single-device offline Android | Bundled versioned fictional content, device-local journal, no account, activation, connectivity, telemetry, or remote-inference dependency | First APK; Android is not implemented yet |
| Institutional air-gapped | Institution-controlled on-premises learning service; wired LAN desktop/browser clients and tablet interface in principle; isolated internal Wi-Fi only where permitted; no cloud identity, internet telemetry, remote inference, or internet dependency | Future separately approved edition; no server or multiuser implementation now |
| Connected | Same fundamental learning/evidence semantics; separately authorized adapters for retrieval, updates, identity and optional remote services; connectivity loss cannot change judgments or damage evidence | Future; no connector implementation now |

Offline-capable software is not proof of an air-gapped deployment. A true air gap
also depends on provisioning, device configuration, network isolation, removable
media, backups and administration. Isolated LAN communication is not internet
access. Wi-Fi must never be a prerequisite for institutional deployment. Browser
assets and dependencies must be hosted locally there, not loaded from public CDNs.

## Components and trust boundaries

This is a logical target, not a claim that these are existing modules or services.

```mermaid
flowchart TB
  subgraph Outside[Outside institutional or device trust boundary]
    Sources[Authorized publication sources]
    Remote[Optional connected services]
  end
  subgraph Transfer[Controlled transfer boundary - future]
    Adapter[Optional connected retrieval adapter]
    Media[Institution-approved disconnected transfer]
    Gate[Authenticate package - stage - validate - approve]
  end
  Sources --> Adapter
  Sources --> Media
  Adapter --> Gate
  Media --> Gate
  subgraph Local[Local deployment boundary]
    Catalog[Versioned approved content catalog]
    UI[Android UI or future browser/tablet UI]
    App[Application boundary - action identity and permissions]
    Core[Authoritative learning and evidence logic]
    Store[Journal contract - device-local storage for MVP]
    Service[Future institutional service boundary]
    Connector[Optional external-service adapter]
    Gate --> Catalog
    Catalog --> UI
    UI --> App
    App --> Core
    Core --> Store
    App -. separately approved .-> Service
    App -. separately approved .-> Connector
  end
  Connector -. connected edition only .-> Remote
```

An arrow is not authorization to bypass policy or write evidence directly. UI,
catalog, institutional services and connectivity adapters must not mutate journal
tables or manufacture accepted learning outcomes. Institutional authoritative
storage location and protocol remain undecided; the diagram does not imply that
each browser has a journal or that clients share a SQLite file over a network.
Core logic must not depend on network clients, authentication SDKs or AI runtimes.

## Guardrail status against actual code

Statuses distinguish implemented foundations from missing capabilities. No current
code violation of the air-gapped-first boundary was identified in this inspection;
absence of a future capability is not evidence that its requirements are satisfied.
All links below reference actual repository files relative to this document.

| Guardrail | Current status and source evidence |
| --- | --- |
| G1: No internet dependency in authoritative decisions | Consistent in inspected code: [Engine.kt](../../src/main/kotlin/pat/core/Engine.kt), [Policy.kt](../../src/main/kotlin/pat/core/Policy.kt), and [Journal.kt](../../src/main/kotlin/pat/core/Journal.kt) operate on supplied local data. [Test runner](../../scripts/test-sqlite-journal.ps1) checks locally provisioned dependencies without downloading. End-to-end offline APK behavior is not implemented or tested. |
| G2: Preserve policy, evidence, command identity and history | Implemented foundation: engine execution/replay, immutable snapshots and idempotent commands in the core; [SQLiteJournal.kt](../../sqlite-journal/src/main/kotlin/pat/storage/SQLiteJournal.kt) validates/replays stored batches. [WireCodec.kt](../../storage-contract/src/main/kotlin/pat/storage/WireCodec.kt), [golden fixtures](../../storage-contract/golden), [JournalSchema.kt](../../sqlite-journal/src/main/kotlin/pat/storage/JournalSchema.kt) and [ChecksumV1.kt](../../sqlite-journal/src/main/kotlin/pat/storage/ChecksumV1.kt) are protected. No adapter may bypass them. |
| G3: Preserve clock and uncertainty/recovery semantics | Implemented foundation: [ClockContext.kt](../../storage-contract/src/main/kotlin/pat/storage/ClockContext.kt) separates real observations and simulation; SQLiteJournal distinguishes busy, corrupt, incompatible and uncertain outcomes. Trusted time and process-kill recovery validation remain gaps, not reasons to smooth timestamps or invent replacement command IDs. |
| G4: Separate UI, catalog, storage, services and connectivity | Partial: Journal is an interface; JVM sources are compiled together. UI, catalog, institutional service and external adapters are absent. Current JVM/JDBC code is not proven Android-compatible or a multiuser server. No module reorganization is required by this document. |
| G5: Preserve full content provenance and institutional precedence | Not implemented beyond revision references: [Model.kt](../../src/main/kotlin/pat/core/Model.kt) has question/objective/rubric/resource revisions, not a publication catalog or conflict-resolution authority. Future catalog must supply the fields and approval rules below without changing stored format implicitly. |
| G6: Authenticated signed disconnected updates with safe activation | Not implemented. SQLiteJournal explicitly rejects incompatible stores; it is not an importer/updater. Existing dependency hashes and checksum chains are not package signatures. Retain fail-closed behavior; no migration or update fallback may rewrite history. |
| G7: Optional licensed connected retrieval and impact review | No retrieval connector exists. The [dependency manifest](../../storage-contract/dependencies.sha256) pins libraries, not aviation publications or their redistribution rights. No current scraping behavior was identified; future retrieval must meet the rules below. |
| G8: No unsupported AI understanding claims or silent cloud fallback | Consistent boundary: Model.kt explicitly takes scorer-supplied criterion results; the engine does not grade aviation answers. No AI integration exists. Any future rubric/model needs explicit review and validation before such claims. |
| G9: Institutional identity, privacy and multiuser controls | Not implemented: fictional reviewer registration in Policy.kt is not authentication. SQLiteJournal serializes one connection per instance, not a fleet of devices or server authorization. Plaintext storage and unauthenticated hashes are unsuitable grounds for claims of real-record confidentiality or authenticated provenance. |

## Minimum guardrails necessary for the Android MVP

1. Keep UI and platform dependencies outside authoritative policy. Use the approved
   command boundary, stable IDs, original timestamps, and unchanged codecs/schema.
   Reconcile uncertain commits using the original command; never auto-recreate a
   corrupt store. Retain DELETE/EXTRA and all approved validation requirements.
2. Bundle a tiny immutable fictional catalog with stable versions and a manifest
   describing provenance and synthetic status. Preserve the exact content/rubric
   associated with old answers. No import system, server or AI is needed for this.
3. Keep runtime operation independent of internet, login, licensing callbacks,
   telemetry and remote resources. Review Android permissions, OS backup/transfer
   settings and packaged dependencies before claiming local-only operation.
4. Preserve assisted versus independent evidence, language-assistance separation,
   pending safety reviews and complete intervention histories. The Android MVP must
   display appropriate feedback after each submitted answer, consistent with existing
   learning policies. Feedback alone does not establish independent understanding or
   competency.
5. Preserve the experimental 24-hour evidence classification. Allow assessment
   throughout short courses; 90/180/270-day tests are not required waiting periods.
   Do not claim long-term retention without follow-up evidence.
6. Use fictional profiles and synthetic inputs only. A fictional ID prefix cannot
   prevent personal information being entered into arbitrary text fields.

Required order remains: focused **Milestone 2B-2 recovery checks**, then **Android
persistence compatibility proof**, then **journal-backed fictional Android slice**.
Institutional features below must not widen this first APK.

## Future content and update approval flow

The catalog must retain source authority, aircraft/model applicability, publication
identity, revision/version, effective date, citations, content hashes, supersession
history, and immutable copies or permitted references sufficient to interpret old
answers. A URL alone must not be assumed to preserve historical meaning or offline
availability. Where licensing prevents a sufficient archive/reference arrangement,
escalate the limitation before admitting dependent content.

FAA/GCAA/EASA/ICAO/institutional precedence rules require institution approval,
including jurisdiction and aircraft applicability. Flag unresolved conflicts;
neither AI nor a generic latest-publication rule may decide them. No precedence
hierarchy is established here.

Future flow:

1. Acquire material through documented, supported and appropriately licensed
   channels. Protected OEM publications, including MyBell material, must not be
   scraped, shared or redistributed without authorization.
2. Record provenance and identify affected lessons, questions, rubrics and safety
   designations. Obtain instructional review; safety-critical material needs human
   approval before publication. Authentic origin does not establish teaching validity.
3. Prepare a signed, versioned package with a manifest of contents/hashes,
   applicability and compatibility requirements. Signing-key trust, rotation,
   revocation and approval roles require a separate design.
4. Transfer through the institution's approved process. Authenticate the package
   against locally provisioned trust, validate signatures, hashes, completeness,
   compatibility and safe resource/path limits, and stage without changing the
   active version. Missing trust or validation failure must stop activation; no
   internet certificate lookup may be required in the air-gapped edition.
5. Obtain authorized local administrator import/activation approval. Automatic
   installation is permitted after that approval, not as an internet dependency.
   Preserve approval provenance; package signature and local permission are separate.
6. Activate only a complete approved version. Interrupted import/activation must
   leave a recoverable prior version, never a mixture. Keep prior approved content
   recoverable and old evidence interpretable. Content rollback must not roll back
   evidence. Application, schema, policy and model updates need separately reviewed
   compatibility and recovery procedures; this flow authorizes no migrations.

The connected edition may automate authorized retrieval, but retrieved content is
not immediately authoritative. Connectivity failure must leave approved local
learning available. Optional AI must be explicitly identified, governed by an
approved rubric or validated model, and unable to silently replace core decisions.
An air-gapped edition must never fall back to cloud inference. Local AI is optional,
not an MVP or institutional prerequisite.

## Deferred institutional decisions and risks

| Owner decision | Risk requiring explicit design |
| --- | --- |
| Authoritative evidence location and concurrent writers | Choose device, institutional or explicitly partitioned authority; no shared network SQLite file assumption. Define command namespaces, ordering, deduplication and recovery. |
| Device identity and synchronization | Define enrollment, replacement and revocation; retain provenance and conflicting submissions. No last-write-wins or device-timestamp conflict resolution. |
| Offline authentication/authorization | Define student/instructor/admin roles, credential provisioning, revocation and disconnected expiry; a local network is not a trusted actor. |
| Trusted time | Define handling of bad clocks and authority disagreements without changing original timestamps or silently relaxing policy. |
| Backup/restore and encryption | Define consistent snapshots, permissions, keys, recovery testing and lost-device handling. SHA-256 is not authenticated integrity; a valid old database can be replayed without a trusted external anchor. |
| Data retention and real-data admission | Define privacy, access, retention/deletion and audit requirements before changing FICTIONAL_ONLY. Append-only behavior does not settle legal or institutional retention obligations. |
| Content governance | Approve regulatory/OEM precedence, licensing, historical preservation, reviewer roles, signature trust and emergency correction procedures. |
| Interrupted updates | Define transactional activation, failure recovery, key compromise and version rollback controls; never silently reinterpret stored evidence. |
| Local AI, if ever requested | Decide model/license/hardware, offline provisioning, validation, rubric, uncertainty, human review and model-version provenance. No claim of assessed aviation understanding from mere model output. |
| Deployment assurance | Decide wired-only versus permitted isolated Wi-Fi, browser hosting, transfer-media controls and offline provisioning of dependencies/tools. Full-history replay cost and mobile resource limits require measurement. |

## Future acceptance criteria (not executed here)

| Gate | Testable acceptance |
| --- | --- |
| Recovery / 2B-2 | Kill a separate writer before commit and after commit before acknowledgement; reopen, validate, resolve the original command and demonstrate no partial/duplicate batch or missing safety event. Preserve corrupt evidence rather than replacing it. Process kills do not establish hardware power-loss durability. |
| Android compatibility | Match golden bytes/checksums and replay results; preserve STRICT schema/triggers, DELETE/EXTRA, busy/uncertain outcomes, nanoseconds and exact 16 MiB boundary across reopen. Stop for review if an adapter requires contract changes. |
| First fictional APK | With network unavailable, launch, present bundled versioned content, submit, show feedback, restart and recover exact evidence/safety state. Confirm no network dependency, hidden fallback, unapproved data transfer or account requirement; exercise lifecycle retries. |
| Content provenance | Resolve an old answer to its original catalog/rubric and publication metadata after an update; missing permissions or unresolved authority conflict blocks publication. |
| Future imports | Reject unsigned, altered, untrusted, incomplete, incompatible and unauthorized packages before activation. Interrupt staging/activation and verify a complete prior version remains recoverable. Test approved rollback without evidence rollback. |
| Institutional deployment | Operate and administer with internet absent, wired-only where required; no CDN/cloud identity/remote inference. Test unauthorized actors, simultaneous submissions, bad clocks, conflicts and restoration against the separately approved authority model. |
| Optional connected/AI adapters | Disable or disconnect adapters and compare core results for identical approved inputs/history. Verify no silent cloud fallback, no automatic promotion of retrieved material, and no unauthorized direct journal writes. |

Run applicable existing regression suites in future authorized implementation
increments. Missing institutional features are deferred gates, not requirements
to implement them before a fictional single-device APK.

## Proposed separate smallest implementation assignment

Authorize only a focused 2B-2 test increment: inspect the current checkpoint and
preserve unrelated work; use fictional fixtures and a separate writer process to
exercise termination before COMMIT and after COMMIT before acknowledgement. Reopen,
validate, retry the original command, and compare full batches, timestamps and
safety state. Use bounded waits and isolated retained temporary artifacts. Prefer
existing fault boundaries; stop for approval if production changes are necessary.
Run the original three suites and new recovery tests, report actual totals and all
changed files. Do not add dependencies, Android code, services, imports, AI,
migrations, backup features, commits or tags. Stop for independent review.
