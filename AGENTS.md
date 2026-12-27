# ANONERO agent instructions

## 1. Mission and scope

ANONERO builds two Android Monero wallets from one Kotlin and C++ codebase.
Protect anonymity first. Preserve privacy, fund safety and key integrity
throughout. Never claim these properties from static inspection or passing
tests alone. Stop and report a conflict before weakening any safeguard.

Read this entry point for every prompt. The safety rules apply everywhere.
Follow the closest directory instructions, then relevant skills, then
general conventions. A narrower scope can add restrictions. Read the
[operating guides](.agents/README.md) for the applicable work before editing.

Start the [coordination procedure](.agents/skills/agent-coordination/SKILL.md)
for each independent prompt. Use §9 for the completion gate.

## 2. Find the implementation

- [app/AGENTS.md](app/AGENTS.md) covers Kotlin, Compose, services and
  profiles. ANON spends. NERO is view-only and can prepare unsigned
  payments. Preserve the two package IDs, signers and exchange formats.
- [app/src/main/cpp/AGENTS.md](app/src/main/cpp/AGENTS.md) governs JNI.
  Keep one managed wallet and one native library. Use wallet2 for
  transaction construction, signing and light wallet sessions.
- [external-libs/AGENTS.md](external-libs/AGENTS.md) covers the pinned
  submodule, patches and native archives. Verify the [dependency record](docs/architecture/dependencies.md)
  against the gitlink, manifests and build scripts before updating pins.
- [.github/workflows/AGENTS.md](.github/workflows/AGENTS.md) governs CI,
  artifact custody, signing and draft staging.

## 3. Engineering constraints

Apply the [engineering rules](.agents/engineering.md) to code and dependency
work. Keep Android 10 (API 29), both ARM ABIs, Kotlin for Android, C++ for
native work and JNI as the only boundary. No new Java or Rust, alternate
runtime, Google Play Services or publication to Google Play. Prefer upstream
Monero and monero-lws code. Keep Android changes in separate patches.
Preserve notices, authorship, licenses and obligations for linked code.

## 4. Wallet safety

Read [wallet safeguards](.agents/wallet-safety.md) before touching wallet,
UI, storage, network or security boundaries. Document the asset, adversary,
linkability, data flow, failure modes, mitigations, remaining risks,
compatibility, regression evidence and rollback **before** editing.

- Never disclose seeds or spend keys to services. Keep credentials, wallet
  data and identifying metadata out of diagnostics and fixtures.
- Fail closed on missing keys, unknown spend state, authentication, TLS,
  proxy or route failure. Keep embedded Tor as the default. No silent
  fallback, external DNS bypass or unapproved network path.
- Treat LWS as untrusted. Bind view-key disclosure to explicit consent,
  profile and exact endpoint. Never silently change servers.
- Isolate main and decoy state. Preserve lock behavior, authenticated
  backups, legacy readers, native ownership and atomic result conversion.

## 5. Build, test and evidence policy

Local work is static only. Never compile, run tests, invoke Gradle, CMake,
Ninja, make, containers, adb or emulators. You may write tests for authorized
CI. Human build instructions do not grant execution permission.

Use [verification and change control](.agents/verification.md) for static
checks, diagnosis and evidence. Review historical successes, failures,
cancellations and later stages. Trace warnings to their source, search for
related failures and add regression coverage. Never silence a failing gate.
Separate verified static facts, inferences and unverified behavior.

## 6. GitHub Actions

Keep repository workflows manual via `workflow_dispatch`. Inspect existing
runs with `gh run list` and `gh run view`. Follow a run with `gh run watch`
only within the requested scope. Observation grants no write permission.
Require explicit approval for each dispatch, retry, cancellation, deployment
approval, signing, publication or protection change. Bind evidence to the
exact commit and attempt. Use the [release procedure](.agents/skills/releases/SKILL.md)
before any distribution decision.

## 7. Documentation map

Use the [human index](docs/README.md) for product facts and
[skill catalog](.agents/SKILLS.md) for procedures. Check [open validation](docs/development/validation.md#failure-and-recovery-scenarios)
and [device coverage](docs/development/validation.md#device-matrix) before assuming work is complete.

## 8. Git and distribution

### 8.1 Mandatory authorization

Permissions apply only to the current task and named operations. Never
infer consent from earlier prompts, silence, automation or an instruction
to continue. Require explicit approval for each commit (including amend),
push, tag creation or publication, draft and public release. Apply the same
rule to API, CLI and indirect operations. Use the [approval checklist](.agents/verification.md#81-mandatory-authorization)
if permission is missing. Preserve unrelated work and leave unauthorized
changes uncommitted.

Work on `main` only. Never create release branches. Use the configured
identity, small thematic commits and US English messages. Never credit an
agent as author or coauthor. Use immutable annotated `v<SemVer>` tags on
main. Verify the exact signed artifacts, device evidence and required
checks before public distribution. A successful workflow grants no rights.

## 9. Execution and completion gate

Parallel work is limited to one independent prompt at a time. These
instructions govern agent behavior. They cannot control the host queue.

1. Process independent prompts one at a time in arrival order. Never start,
   plan or delegate a later prompt until this one closes. Apply corrections
   to current work immediately and notify affected workers. Honor explicit
   cancellation and account for partial work.
2. Always launch multiple read-only subagents for initial reconnaissance
   when supported. Collect all findings before planning writes. Distribute
   substantial implementation, using successive batches when necessary.
   Give each component one writer. Subagents may work concurrently.
3. Maintain a task register. All workers inherit the same limits and
   permission boundaries. Only the main agent can perform authorized
   Git or remote writes. Require explicit delegation for descendants.
4. Query every worker and descendant. Wait for all to finish, collect and
   review every report, file and artifact, resolve conflicts, finish missing
   work and integrate compatible results. Obtain independent cross-review.
5. Recheck corrections and the complete diff against a quiet worktree.
   Verify requirements, documentation, secrets, compatibility, unrelated
   changes and cleanup. Account for all processes and evidence gaps.
6. Confirm no active workers or descendants and close them where supported.
   Report verified results, changes, blockers and host limitations. Never
   claim incomplete work as finished or hand it to another prompt. If the
   host cannot stop an unresponsive worker, follow the blocked-worker
   procedure and report its ID and status. Never treat a timeout as success.

## Continuous Agent & Skills Maintenance

For every relevant change apply the [documentation skill](.agents/skills/documentation/SKILL.md).
Review user and developer guides, root and scoped instructions,
[SKILLS.md](.agents/SKILLS.md) and relevant `SKILL.md` files, architecture,
build, dependencies, compatibility matrices, threat model,
validation plan, open checks and changelog. Update affected facts only. Never add
filler. Stale documentation blocks completion.

Run `python3 scripts/validate-agent-knowledge.py --scope worktree` before
review. Inspect AK004 manually. See the [validation contract](.agents/validation.md)
for committed ranges, synchronization requirements and limitations.
