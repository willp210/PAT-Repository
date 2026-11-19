# Milestone 2B-2: subprocess recovery validation

Fictional fixtures only. Production code, policies, codecs, schema, checksums and
architecture guardrails are unchanged. No dependencies were added.

Run the existing three scripts from the repository root:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-storage-contract.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-sqlite-journal.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\sqlite-journal\golden\reference-checksums.ps1
```

The journal suite now adds three subprocess cases to its original 39 tests.
`RecoveryWriter` is a test-only JVM entry point compiled by the existing runner.
It opens an isolated journal containing the existing day-60 synthetic history and
attempts an assisted incorrect safety-critical response at day 61. Existing history
contains interventions, pause/rotate, an improved independent response, follow-up
outcome and an unresolved safety concern. Day numbers describe fixtures, not course
requirements.

| Boundary | Proof before termination | Expected recovered state |
| --- | --- | --- |
| AFTER_INSERT | Existing hook publishes a readiness marker after INSERT returns, before endpoint update/COMMIT | Exact original batches, identity and endpoint; retry appends response and safety flag once |
| AFTER_HEAD | Existing hook publishes marker after endpoint update returns, before COMMIT | Exact original batches, identity and endpoint; retry appends once |
| AFTER_COMMIT | Hook runs only after SQL COMMIT returns; parent additionally opens a fresh connection and observes the complete expected history while child is blocked | Original committed response/flag returned by identical retry, no extra events or endpoint change |

The child publishes its marker through an atomic rename after writing its full
contents, then blocks inside the hook before `execute` can return. The parent
checks the exact marker and child liveness, forcibly terminates only its own
Process object, and waits for termination. Readiness is bounded at 30 seconds;
termination/cleanup at 10 seconds. Child stdout/stderr is redirected to a retained
per-case log. Failures do not trigger any broad process termination or file deletion.

Fresh journal opening performs normal validation/recovery. Tests compare complete
batches and identity, all event sequences, original nanosecond timestamps, endpoint
count/sequence fields and unchanged endpoint digest on no-op retries. Opening also
validates the chain and head digest. They check identical retry with an older clock
returns the original batch without calling the callback, and conflicting input
under the original command ID rejects without mutation.

Replay comparisons preserve assistance classifications, independent improved
evidence, intervention and episode history, completed follow-up and pending safety
concerns. The interrupted response adds a second pending concern only once; it
cannot clear the first or fabricate a successful outcome. Final close/reopen again
matches the full expected history.

All databases, markers and logs remain in the runner's uniquely created temporary
directory printed in test output. Existing project databases/backups are not used.
The directory retains the existing `PAT-M2B1-fictional-` prefix because the approved
runner is unchanged. Atomic rename support is required; unsupported filesystems
fail rather than degrading synchronization silently. This harness targets the
existing Windows/JVM environment (`java.exe`).

These are actual process-termination tests, not exception-injection substitutes.
They do not prove hardware power-loss durability, disk-full recovery, all OS crash
states, multi-process stress, or Android compatibility. Existing busy/corruption/
incompatibility tests remain in the regression suite. Small pre-commit fixtures do
not guarantee SQLite spills dirty pages to disk; the tests establish externally
observable atomic recovery at the stated boundaries, not every hot-journal state.
