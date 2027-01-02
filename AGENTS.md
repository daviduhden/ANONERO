# ANONERO agent instructions

## 1. Mission and scope

Protect anonymity first. Preserve privacy, key integrity, recoverability
and fund safety. Stop and report a conflict before weakening any safeguard.
ANON can spend. NERO is view-only and can prepare unsigned payments. Keep
both package IDs, signers, storage boundaries and exchange formats intact.

Read this entry point for every prompt. Start the
[coordination procedure](.agents/skills/agent-coordination/SKILL.md) and
check the [task register](.agents/TASKS.md) before assigning work. The
root safeguards apply everywhere. Read the closest directory instructions
and matching [skills](.agents/SKILLS.md) before editing. Narrower scopes
can add restrictions. See §9 for the completion gate.

## 2. Find the implementation

| Area | Instructions | Technical reference |
| --- | --- | --- |
| Kotlin, Compose, services, profiles | [app/AGENTS.md](app/AGENTS.md) | [Android lifecycle](docs/architecture/overview.md) and [UI](docs/architecture/design-system.md) |
| Visual identity, icons, themes, docs imagery | [Branding skill](.agents/skills/branding/SKILL.md) | [Brand manual](branding/guidelines.md), [design system](docs/architecture/design-system.md) and [asset provenance](branding/licenses/provenance.md) |
| JNI and native handles | [app/src/main/cpp/AGENTS.md](app/src/main/cpp/AGENTS.md) | [Ownership and callbacks](docs/architecture/jni-boundary.md) |
| Monero, monero-lws and native build | [external-libs/AGENTS.md](external-libs/AGENTS.md) | [Pins](docs/architecture/dependencies.md) and [patches](external-libs/patches/README.md) |
| CI, signing and draft staging | [.github/workflows/AGENTS.md](.github/workflows/AGENTS.md) | [Job and artifact contracts](docs/build-and-release.md) |

## 3. Engineering constraints

Follow the [engineering rules](.agents/engineering.md). Preserve Android
10 (API 29), both ARM ABIs, Kotlin, C++ and the JNI boundary. No new
Java, Rust, alternate runtime, Google Play Services or publication to
Google Play. Keep one managed wallet and one native library. Use wallet2
for construction, signing and light sessions. Prefer upstream operations,
record local native changes as patches and verify pins against the
gitlink, manifests and build scripts. Preserve authorship, notices,
licenses and distribution obligations. All future visual changes must
follow the [branding skill](.agents/skills/branding/SKILL.md), the shared
brand manual and the design system.

## 4. Wallet safety

Read [wallet safeguards](.agents/wallet-safety.md) before changing
wallet, UI, storage, network or security boundaries. Record assets,
observers, linkability, data flows, failures, mitigations, remaining
risks, compatibility, regression evidence and rollback **before** editing.

- Keep secrets, wallet data and identifying metadata out of diagnostics
  and fixtures. Never send seeds or spend keys to services.
- Fail closed on missing keys, unknown spend state, authentication, TLS,
  proxy or route failure. Keep embedded Tor as the default. No silent
  fallback, external DNS bypass or unapproved connection.
- Bind view-key disclosure to explicit consent, profile and exact
  endpoint. Treat LWS as untrusted. Never silently change servers.
- Isolate MAIN and DECOY. Preserve lock behavior, authenticated backups,
  legacy readers, native ownership and atomic result conversion.
  Require explicit approval for each version 1 backup restore.

## 5. Build, test and evidence policy

Local work is static analysis only. Never compile, run tests, invoke Gradle,
CMake, Ninja, make, Docker/Podman, `build.sh`, adb, local workflow runners,
containers or emulators, and do not fetch or install dependencies. Read-only
static scripts and installed linters are allowed. You may write tests for
authorized CI. A deterministic source/asset generator may write only when
the task authorizes writes and it does not compile or execute project code or
tests. Human build instructions grant no execution rights. Follow
[verification](.agents/verification.md) for evidence and authorization.

Use [verification and change control](.agents/verification.md) to trace
warnings, failures, cancellations and skipped stages. Check related
patterns and add regression coverage. Never silence a failing gate.
Separate static facts, inferences and verified results. Neither tests
nor source inspection prove anonymity, privacy or security.

## 6. GitHub Actions

Keep repository workflows manual via `workflow_dispatch`. Inspect
history with `gh run list` and `gh run view`. Use `gh run watch` only
when following is in scope. Match evidence to the exact SHA and attempt.
Require explicit approval for each dispatch, retry, cancellation,
deployment approval, signing, publication or protection change.
Follow the [release procedure](.agents/skills/releases/SKILL.md) before
any distribution decision.

## 7. Documentation map

Use the [operating guides](.agents/README.md) for procedures and the
[human index](docs/README.md) for product facts. Distinguish published
[release evidence](docs/reference/release-history.md) from source changes
and the [validation plan](docs/development/validation.md).

## 8. Git and distribution

### 8.1 Mandatory authorization

Work on `main` only. Never create release branches, rewrite published
history or force-push. Preserve unrelated work. Each commit or amend,
push, tag creation or publication, draft and public release needs explicit
user authorization for this task and operation, including API or
indirect equivalents. Silence, previous approvals and successful CI grant no
rights. Use the [approval checklist](.agents/verification.md#81-mandatory-authorization)
when approval is needed. Leave unauthorized changes uncommitted.

When authorized, use the configured identity, small thematic commits
and US English messages. Never credit an agent as author or coauthor.
Use immutable annotated `v<SemVer>` tags on verified commits of `main`.
Verify the exact signed artifacts, device evidence and required checks
before public distribution. Approval applies only to the named operation and
active task; it does not survive handoff, compaction, a new prompt or a new worker.

## 9. Execution and completion gate

1. Treat each independent prompt as a unit in arrival order (FIFO). Process
   only one independent prompt at a time. A new independent request is queued
   even when it arrives during active work; only a correction, clarification
   or extension of the active prompt applies immediately. Never start, plan
   or delegate a later prompt before the current prompt and all its associated
   workers reach the final gate in
   [agent coordination](.agents/skills/agent-coordination/SKILL.md#mandatory-synchronization-barrier).
   This governs agent behavior within host limits; Markdown cannot control a
   host queue itself.
2. Compatible instructions accumulate only within the active prompt or a
   resumed/compacted prompt. Recovery may resume only the earliest unfinished
   prompt and must not bypass an earlier deferred prompt. Apply corrections
   immediately, honor cancellations, preserve partial work and notify
   affected workers. Never recover an expired permission.
3. When the host supports subagents, launch at least two independent read-only
   investigators in parallel at the start of every nontrivial prompt, divided
   by concrete source/safety boundaries. Collect all initial reports before
   planning writes. Agree on shared interfaces, distribute substantial work
   and run independent tasks in parallel. Give each component one writer.
   Reassign free workers in successive batches. If subagents are unavailable,
   record the host limit and perform separate read-only review passes.
4. Only the main agent (the supervisor) updates [TASKS.md](.agents/TASKS.md)
   across assignments, compaction and handoff; workers report findings. If a
   task forbids file changes, keep the register in session and report the
   restriction. Retain every outcome. Workers inherit all restrictions.
   Require explicit authorization from the main agent before creating any
   descendant; each parent must report descendants, wait for them and
   integrate their results before finishing. Only the main agent may perform
   authorized Git or remote writes. Approval is scoped to the named operation
   and active task only; it expires on handoff, compaction, a new prompt or a
   new worker.
5. The main agent owns integration and final review. Query and wait for
   every worker and descendant and account for every background job. Inspect
   each report, change and artifact, resolve conflicts, finish missing work
   and obtain independent review. Recheck corrections and the complete diff
   against a quiet tree.
6. A blocked, canceled or awaiting-validation result ends the prompt only
   when reported at the final gate; it never silently releases the next
   queued prompt. Confirm no active workers, descendants or unexplained jobs
   remain at every nesting level. Close finished workers where supported or
   record unclosable IDs and observed state as a host limit. Reconcile the
   register and report evidence, gaps and host limits. A timeout never proves
   closure. Follow the [blocked-worker procedure](.agents/skills/agent-coordination/SKILL.md#failure-blocked-and-timeout-handling)
   if needed. Never present incomplete work as finished.

## Continuous Agent & Skills Maintenance

Apply the [documentation skill](.agents/skills/documentation/SKILL.md)
to every relevant change. Review the affected human guides, root and
scoped AGENTS files, [SKILLS.md](.agents/SKILLS.md), matching SKILL.md
files, architecture, build instructions, dependencies, compatibility,
threat model, open tasks, validation plan and changelog. Review the brand
manual, branding index, asset provenance and design-system/branding skill
whenever visual resources or theme tokens change. Update affected facts only.
Stale documentation blocks completion.

Run `python3 scripts/validate-agent-knowledge.py --scope worktree` before
review. Inspect AK004 manually. See the [validation contract](.agents/validation.md)
for committed ranges, synchronization requirements and limitations.
