# Operating guides

Start with [AGENTS.md](../AGENTS.md) on every prompt. The procedures
below extend that contract. Select by responsibility.

- [Coordination](skills/agent-coordination/SKILL.md) covers initial
  reconnaissance, the [work register](TASKS.md), recovery, cancellation and closure.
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
- [Branding](skills/branding/SKILL.md) maps visual identity changes to the
  [brand manual](../branding/guidelines.md), masters, Android resources and
  provenance records.

## Trace a change

Start at the affected boundary. Follow only the relevant links in the
[skill catalog](SKILLS.md) and the nearest directory instructions.

| Question | Entry point | What to preserve |
| --- | --- | --- |
| Which app can perform an action? | [Product comparison](../docs/user/features.md) and `app/build.gradle.kts` | Separate package IDs, signers and storage. NERO prepares unsigned payments and cannot sign or relay a returned file. |
| Which UI is available? | [User procedures](../docs/README.md#use-the-wallet) and [Compose design](../docs/architecture/design-system.md) | Match published steps to their tag. Check the current graph, product guards and labels before documenting a change. |
| Where does wallet state live? | [Android lifecycle](../docs/architecture/overview.md) and [JNI contract](../docs/architecture/jni-boundary.md) | Compose observes the managed wallet. Keep native ownership and atomic JNI conversion intact. |
| Which code comes from upstream? | [Build inputs](../docs/architecture/dependencies.md#build-toolchain) and [patch history](../external-libs/patches/README.md) | Keep the Monero gitlink and local patches separate. Reuse the pinned monero-lws reader inside wallet2. |
| Who receives data? | [Route matrix](../docs/architecture/network-transport.md#choose-a-route) and [threat model](../docs/security/threat-model.md) | Check profile, consent, exact endpoint, transport and failure paths before a disclosure. |
| What can be verified here? | [Evidence policy](verification.md) and [release review](skills/releases/SKILL.md) | Local checks are static only. Separate task permissions, CI results, device evidence and publication. |

## Resume from repository state

Read [open tasks and evidence](TASKS.md) before assigning work. Reconcile
recovered objectives with the available instructions and source. Inspect
`git status -sb`, `git log -1`, the diff and relevant untracked
files. Preserve work whose provenance is uncertain. Read the closest
instructions, [architecture](../docs/architecture/overview.md) and
[dependency record](../docs/architecture/dependencies.md). Distinguish the
Kotlin application and JNI adapter from the patched wallet2 client.
Check for an existing upstream operation before adding a second parser,
client, signing path or source of UI state.

Consult the [change history](../CHANGELOG.md), [open checks](../docs/development/validation.md#failure-and-recovery-scenarios)
and [device matrix](../docs/development/validation.md#device-matrix). Match [historical evidence](../docs/reference/release-history.md)
to its commit and flavor. Inspect the actual release state before calling
a tag published. Never resume a previous authorization or infer permission
from credentials available on the host. Record private evidence outside
the tracked tree. Do not copy session notes into the guides.
