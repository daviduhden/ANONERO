# Operating guides

Start with [AGENTS.md](../AGENTS.md) on every prompt. The procedures
below extend that contract. Select by responsibility.

- [Coordination](skills/agent-coordination/SKILL.md) covers initial
  reconnaissance, the task register, recovery, cancellation and closure.
- [Engineering](engineering.md) covers code, error handling, dependency
  review, compatibility and distribution constraints.
- [Wallet safeguards](wallet-safety.md) covers secrets, consent, routing,
  lock, profile and native lifetime invariants.
- [Verification](verification.md) covers allowed local checks, CI evidence,
  approval requests and Git review.
- [Skills](SKILLS.md) maps subsystem work to discoverable procedures.
- [Documentation](skills/documentation/SKILL.md) maps changes to readers,
  source files and maintenance duties. The [validator](validation.md)
  checks a subset of those duties.

## Resume from repository state

Inspect `git status -sb`, `git log -1`, the diff and relevant untracked
files. Preserve work whose provenance is uncertain. Read the closest
instructions, [architecture](../docs/architecture/overview.md) and
[dependency record](../docs/architecture/dependencies.md). Distinguish the
Kotlin application and JNI adapter from the patched wallet2 client.
Check for an existing upstream operation before adding a second parser,
client, signing path or source of UI state.

Consult the [change history](../CHANGELOG.md), [open checks](../docs/development/validation.md)
and [device matrix](../docs/development/validation.md). Match [historical evidence](../docs/reference/release-history.md)
to its commit and flavor. Inspect the actual release state before calling
a tag published. Never resume a previous authorization or infer permission
from credentials available on the host. Record private evidence outside
the tracked tree. Do not copy session notes into the guides.
