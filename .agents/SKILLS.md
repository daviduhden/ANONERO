# ANONERO skills index

Read the [root instructions](../AGENTS.md) and each applicable directory
contract before selecting procedures. Follow §9 and the coordination skill
from the start of every task. Where supported, the main agent launches
multiple agents for initial read-only review. A delegated agent needs
explicit authorization from the main agent before delegating further.

Use the [persistent register](TASKS.md) to recover compatible pending
work, owners, evidence and missing checks. Process each independent
prompt in order. Distribute substantial implementation within the active
prompt and run independent units in parallel. The main agent waits for
every worker, inspects and integrates the result and obtains independent
review before starting a later queued request. See
[coordination](skills/agent-coordination/SKILL.md#task-register) for
statuses, corrections and recovery across sessions.

Follow [verification](verification.md) for static checks and read-only
history. No skill authorizes local builds or tests. Explicit permissions
for CI, Git writes, signing and publication apply only to the named
operation and task. Each worker inherits those limits.

## Choose a procedure

| Skill | When to use it |
| --- | --- |
| [.agents/skills/agent-coordination/SKILL.md](skills/agent-coordination/SKILL.md) | Start every task with parallel reconnaissance where supported. Track ownership, corrections, independent review and completion. |
| [.agents/skills/documentation/SKILL.md](skills/documentation/SKILL.md) | Update developer and user guides, navigation, examples and cross-references. |
| [.agents/skills/static-analysis/SKILL.md](skills/static-analysis/SKILL.md) | Trace regressions, warnings, artifacts, source guards and references without building or running tests. |
| [.agents/skills/android-kotlin/SKILL.md](skills/android-kotlin/SKILL.md) | Trace state, coroutines, service ownership, persistence and product source sets. |
| [.agents/skills/jetpack-compose/SKILL.md](skills/jetpack-compose/SKILL.md) | Change screens, routes, accessibility, forms or presentation state. |
| [.agents/skills/branding/SKILL.md](skills/branding/SKILL.md) | Change ANONERO/ANON/NERO logos, icons, palettes, typography, splash, notification or public visual identity. |
| [.agents/skills/localization/SKILL.md](skills/localization/SKILL.md) | Change shared strings, plurals, translated security warnings or ANON and NERO labels. |
| [.agents/skills/monero-wallet/SKILL.md](skills/monero-wallet/SKILL.md) | Review account ownership, output selection, fees, balances, signing and wallet recovery. |
| [.agents/skills/native-jni/SKILL.md](skills/native-jni/SKILL.md) | Change native bindings, handle or callback lifetime, model conversion and shared library linkage. |
| [.agents/skills/monero-lws/SKILL.md](skills/monero-lws/SKILL.md) | Review view-key consent, native wire decoding, server trust and snapshot reconciliation. |
| [.agents/skills/tor-networking/SKILL.md](skills/tor-networking/SKILL.md) | Trace Tor, I2P, VPN and custom SOCKS routing, proxy readiness and revocation. |
| [.agents/skills/wallet-privacy/SKILL.md](skills/wallet-privacy/SKILL.md) | Review lock transitions, decoy isolation, duress, notifications, clipboard and diagnostics. |
| [.agents/skills/cryptographic-security/SKILL.md](skills/cryptographic-security/SKILL.md) | Review Keystore, credentials, backup encryption, randomness and secret handling. |
| [.agents/skills/compatibility-migrations/SKILL.md](skills/compatibility-migrations/SKILL.md) | Change persisted formats, legacy readers, the Monero gitlink and patch series, native pins or toolchains. |
| [.agents/skills/github-actions/SKILL.md](skills/github-actions/SKILL.md) | Review manual workflows, build and test evidence, security settings, signing, draft verification or publication gates. |
| [.agents/skills/releases/SKILL.md](skills/releases/SKILL.md) | Check Android version changes, tag identity, upgrade evidence, signing approvals and custody through public distribution. |

## Combine skills across boundaries

- For an account change during payment review, start with Compose state, follow
  the wallet owner and pending wrapper, then check JNI lifetime and atomic units.
- For a failed restore, follow the migration snapshot and credential rollback
  together. Check profile isolation before deleting temporary files.
- For a delayed LWS reconnect, trace the saved endpoint, consent, proxy and
  active wallet through the same wait. Check the localized failure message.
- For paired native upgrades, compare both upstream pins, wire types and
  wallet2 behavior. Review JNI exports and ELF dependencies for each ABI
  alongside the isolated codec fixture and transport checks.
- For a missing report or unexpected sanitizer output, use GitHub Actions
  and static analysis together. Match the first diagnostic to the run, SHA,
  flavor and retained artifact before attributing a result.
- For release work, review the workflow, version and signing gates together.
  Keep development on main and require an authorized annotated release tag.

## Directory instructions

| Contract | Scope |
| --- | --- |
| [AGENTS.md](../AGENTS.md) | Repository rules and authorization |
| [app/AGENTS.md](../app/AGENTS.md) | Android module |
| [app/src/main/cpp/AGENTS.md](../app/src/main/cpp/AGENTS.md) | JNI adapter |
| [external-libs/AGENTS.md](../external-libs/AGENTS.md) | Native sources and patches |
| [.github/workflows/AGENTS.md](../.github/workflows/AGENTS.md) | Manual workflows and distribution |

## Maintenance

Keep each procedure in `.agents/skills/<name>/SKILL.md`. Match its
frontmatter name to the directory and describe the trigger on one line.
Include prerequisites, failure cases, static checks, required CI or device
evidence and the exact heading `Maintenance & Continuous Learning`.
Update this index whenever a procedure changes scope.

Use the [documentation procedure](skills/documentation/SKILL.md) on
every relevant change. Review the affected facts in both documentation
trees and update the register. Keep unresolved tasks visible. Do not
change unrelated prose to satisfy a checker.

Follow the [validation guide](validation.md) before review. Resolve broken
paths and inspect AK004 warnings against the actual change. A structural
pass cannot establish that an instruction is safe or current. Cross-check
the [security model](../docs/security/threat-model.md) and
[architecture guide](../docs/architecture/overview.md) for user-facing claims.
