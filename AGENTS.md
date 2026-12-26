# ANONERO — Agent Instructions

This is the repository-wide contract for human and AI contributors. Read it before
changing code. More specific `AGENTS.md` files in subdirectories add constraints for
their subtree; they never weaken the anonymity, privacy, or security rules in this file.
Reusable procedures live in `.agents/skills/*/SKILL.md`; the index is
`.agents/SKILLS.md`.

When instructions conflict, apply this order:

1. The anonymity, privacy, and security invariants in this file. Preserve anonymity as the
   primary product goal; fund safety and key integrity are non-negotiable constraints.
2. The closest `AGENTS.md` to the file being changed.
3. The relevant skill.
4. General conventions.

If a requested change cannot satisfy all four, stop and report the conflict instead of
silently weakening a protection or guarantee.

> **Git authorization is mandatory.** Never run `git commit` (including `--amend`),
> `git push` (including force variants), create/publish tags, or use an equivalent
> GitHub CLI/API operation without prior, explicit, unambiguous authorization from the
> human supervisor. A commit authorization is not a push authorization. See §8.1.

## 1. Project

ANONERO is an anonymity-focused Monero wallet for Android. Privacy and security are
required pillars: privacy protects the information and metadata that can link activity,
and security protects funds, keys, software integrity, and communications. The repository
has two product flavors:

- `anon` — full wallet (ANON).
- `nero` — view-only wallet (NERO), built with `VIEW_ONLY = true`.

### Priority hierarchy

- **Anonymity (primary).** Reduce identifiable information, observable metadata, activity
  correlation, and unnecessary trust in third parties. Network anonymity, transaction
  privacy, local anonymity, and data confidentiality are distinct properties; none is
  guaranteed by the others.
- **Privacy.** Minimize the collection, persistence, and disclosure of wallet and network
  metadata. Privacy supports anonymity but is not a synonym for it.
- **Security.** Protect funds, keys, backups, software integrity, and communications.
  Security is a prerequisite for a usable wallet, not a substitute for anonymity.

The application is Kotlin + Jetpack Compose. Project-owned native code consists of the
C++ JNI adapter in `app/src/main/cpp/`, the LWS adapter and CI fixture in
`external-libs/lws/`, and reviewed patches. Monero itself is consumed as prebuilt static
archives produced by `external-libs/`. There is no project-owned Java.

### Source layout

- `app/src/main/java` contains Kotlin only. There are no `.java` files.
- The native boundary is the C++ JNI adapter in `app/src/main/cpp/`; there is no
  alternate project-owned native runtime or FFI layer.
- `external-libs/monero` is a git submodule pinned to
  `618450bc6b3c9fc87f82156c9b6153f6af00b814` (README: Monero `v0.18.5.5`).
- `external-libs/patches/` contains the eight wallet-API patches (seven from `monero_c`
  plus one project-original TLS-enforcement patch), two native LWS patches, three container-only dependency fixes, `apply.sh`, and `README.md`. The
  series is adapted from the `monero_c` Monero patches and applies to
  the pinned commit; see `external-libs/patches/README.md` for provenance and license.
- monero-lws v1.0.6 is pinned to `59bd4984b768eb349953bae7269c8b216f301c11`
  and a source archive digest. Compile the wire reader into wallet2. Never add a
  second Monero runtime, server database, independent HTTP path or LWS key handle.
- The CI workflow `test.yml` has a `native-language-policy` job that enforces the
  Kotlin/C++ source layout; the release workflow repeats the same check.

### Wallet capabilities

- Wallet create/restore with Polyseed (16 words) and legacy mnemonics (25 words),
  plus seed passphrases.
- Multiple accounts and subaddresses, no subaddress reuse by default.
- Balances, history, notes, transaction details, UTXO list, freeze/thaw, coin control.
- Send, sweep, pay-to-many, exact amount parsing, fee display, transaction review.
- Message signing/verification.
- Key-image and output export/import; unsigned/signed transaction exchange; UR/QR
  airgapped flows.
- Background sync and a foreground wallet service.
- Embedded Tor (`io.matthewnelson.kmp-tor`) with a mandatory SOCKS proxy path.
- Optional Monero Light Wallet Server (LWS) over the selected transport.
- Android Keystore-bound wallet secret, PBKDF2 PIN gate, legacy PIN migration.
- Encrypted backups: v4 AEAD writer with an independent password and explicit
  wallet credential type. Preserve the v1–v3 readers.
- Stealth mode, decoy wallet, duress PIN, secure wipe, sensitive clipboard handling.
- English, Spanish (Spain), Russian, and Simplified Chinese resources.
- GitHub Actions test and release pipelines with APK signing and artifact verification.

### Not present or not proven

- No alternate native runtime, FFI layer, or project-owned Java.
- Runtime, device, or cryptographic proof from static review. Static inspection can find
  defects; it cannot prove correctness or security.
- Any claim that “it works” without CI, logs, or an explicitly cited artifact.

## 2. Architecture

```
Compose screens
  -> ViewModels / screen state
  -> WalletState (StateFlow/SharedFlow)
  -> AnonWalletHandler (open, start, proxy, daemon, wipe)
  -> Wallet / WalletManager (Kotlin)
  -> C++ JNI adapter (app/src/main/cpp/anonero.cpp)
  -> libanonero.so
  -> Monero wallet2 static archives (external-libs/<abi>/monero)

TorService (kmp-tor) -> SOCKS endpoint -> wallet2 proxy
LWS endpoint -> wallet2 light-wallet mode -> TransportController proxy/direct -> remote LWS
```

Key process facts:

- `WalletManager` is a process-wide singleton that manages exactly one live wallet.
  Decoy creation and backup re-keying use explicitly unmanaged wallets.
- `MoneroHandlerThread` implements the Kotlin wallet listener. JNI calls it on the
  calling wallet2 thread. The adapter holds the Kotlin target through a JNI
  global reference. Wallet refreshes and stores must not
  block the main thread.
- `WalletState` is the UI-facing state owner. Do not create a second source of truth.
- Tor and wallet state are process-scoped Koin singletons (`AppModule.kt`).

### Code organization

| Path | Responsibility |
| --- | --- |
| `app/src/main/java/dev/uhden/` | Android application, services, models, UI, utilities |
| `app/src/main/java/dev/uhden/model/` | Wallet2-facing Kotlin models and `external` declarations |
| `app/src/main/java/dev/uhden/services/` | Transport, wallet lifecycle, sync thread, state, foreground service |
| `app/src/main/java/dev/uhden/network/` | Transport policy, proxy endpoints, node-network selection |
| `app/src/main/java/dev/uhden/ui/` | Compose screens, navigation, theme, components |
| `app/src/main/java/dev/uhden/util/` | PIN/Keystore, profiles, backups, formatting, privacy settings |
| `app/src/main/cpp/` | Project-owned C++ JNI adapter |
| `external-libs/` | Pinned Monero and dependency build, patches, static archives |
| `scripts/` | Static CI checks (JNI symbol parity, localization) |
| `.github/workflows/` | Build, test, signing, and release automation |

## 3. Language and dependency policy

- Kotlin is the primary implementation language. Jetpack Compose is the UI toolkit.
- C++ is the only project-owned native language. Use it for the JNI adapter,
  the wallet2 LWS adapter, its CI fixture and native build glue. JNI is the only Kotlin/native boundary.
- New project-owned source files and scripts use the full Apache-2.0 license
  header with `Copyright (c) 2026, David Uhden Collado`. Copy the header from
  `app/src/main/java/dev/uhden/model/ManagedWalletSlot.kt` and adapt the comment
  delimiters to the language. Use the full notice rather than a short identifier.
  Keep script shebangs on the first line and preserve
  existing license notices and attributions. For a wholly new file, include only
  the attribution applicable to its authorship. Trace renames, extracted code,
  and copied portions before changing an upstream attribution.
- Do not introduce new Java, another native runtime, or another FFI layer. The
  Kotlin/Compose + C++/JNI split is the permanent architecture.
- Upstream Monero C++ is vendored through the pinned submodule. Do not edit the
  submodule working tree as a shortcut; record changes as patches.
- New third-party dependencies require a concrete need, license review, maintenance
  check, transitive-dependency review, and an entry in `gradle/libs.versions.toml`.
  Do not add a dependency just to avoid a few lines of code.
- Keep the Kotlin plugin version in the root `build.gradle.kts` `buildscript` block in
  sync with `kotlin` in `gradle/libs.versions.toml` (the catalog accessor is not
  available there).

## 4. Anonymity, privacy, and security invariants

These are non-negotiable. A change that weakens one requires an explicit decision and
documentation, not a local workaround. The conceptual priority is anonymity, then privacy,
then security; when they conflict, do not silently trade one for another: stop and report.

1. **Anonymity is the primary design goal.** Minimize linkable identifiers, observable
   metadata, correlation surfaces, and unnecessary trust in third parties. Do not add
   tracking, persistent identifiers, or network paths outside the selected transport.
   Document residual linkability and never claim guaranteed anonymity.
2. **Fund safety is non-negotiable.** Prefer refusing an operation to guessing. Fail
   closed on missing keys, missing proxies, failed wallet init, failed login, or unknown
   transaction state.
3. **Private keys and seeds never leave wallet2** except through the explicit
   encrypted-backup or seed-display flows. Never log, persist in plaintext, send, or
   put them in intents, clipboard, notifications, crash messages, navigation arguments,
   saved state, or test fixtures.
4. **The spend key is only present when the wallet is unlocked.** Background sync must
   not expose spend capability; a light-wallet lock closes the native wallet and requires
   a fresh authenticated open when background sync cannot remove spend capability. The
   lock screen must remain above the UI until `stopBackgroundSync` or that fresh open
   succeeds, consume Back/pointer input, and hide the underlying subtree from
   accessibility. Dialog windows and sheets must close and clear drafts on lock. Seed
   confirmation cannot be skipped when seed loading fails.
5. **Transport is explicit and fail-closed.** Embedded Tor is the default and preferred
   path. The allowed transports are embedded Tor, external Tor (Orbot/InviZible),
   external I2P (i2pd/InviZible/official I2P Java), a custom SOCKS5 proxy, and the user-selected system
   VPN. Tor, I2P, and custom-proxy modes require the configured proxy and must never
   fall back to direct clearnet. System VPN is the only clearnet mode: it requires an
   active `TRANSPORT_VPN`, uses clearnet nodes, and must fail closed when the VPN is
   absent or lost. LWS uses the same selected transport: Tor modes reach `.onion`,
   I2P modes reach `.i2p`, system VPN reaches clearnet, and a custom proxy reaches the
   network the user explicitly chose. An LWS destination whose network does not match
   the selected transport is rejected; there is no cross-transport or clearnet fallback.
   A non-loopback custom SOCKS5 proxy requires TLS for LWS and RPC because SOCKS5 does
   not encrypt the device-to-proxy payload.
6. **LWS is untrusted.** Keep `setTrustedDaemon(false)` before and after login. Only
   the public address and view key may be sent. Enabling or changing a server requires
   consent bound to the saved baseline and approved configuration; disabling preserves
   the saved endpoint, and strict IPv4/IPv6 hosts are normalized before storage.
7. **Profile isolation.** Main and decoy wallets have separate files, Keystore secrets,
   PIN hashes, passphrase hashes, restore heights, LWS settings, transport settings and
   active RPC endpoint keys. Never read, copy, back up, or wipe the other profile
   implicitly. The saved node catalog, logs, cache and Tor state directory remain
   device-scoped and are documented limits.
8. **Encryption stays authenticated.** V4 backups retain the ANONBAK2 AEAD format. Do not
   write new data with the legacy unauthenticated CBC format. Do not lower KDF
   iteration counts or key sizes. A plaintext backup archive may exist only in the
   transient `tmp_backup` directory and must be purged at startup.
9. **JNI boundaries are hostile.** Validate nulls, lengths, handles, and exceptions.
   Never let a C++ exception cross into Kotlin. Never expose raw pointers to UI code.
10. **Secrets stay out of logs.** `Timber` output is persisted and shareable. Never log
   seeds, passphrases, PINs, wallet passwords, Keystore material, node credentials, or
   full addresses/amounts in sensitive paths.
11. **No silent downgrade.** A failure in Tor, Keystore, backup authentication, or
    transaction review must surface as an error, not as a less private or less safe
    mode.

### Required anonymity review for every feature

Before implementing any new feature, answer: (1) what additional information does it
reveal; (2) can it link identities, connections or activities; (3) how can that exposure
be reduced without harming fund safety? Record the answers for new/changed boundaries.
Persist only reviewed fixed diagnostic events. LWS configuration/consent, transport
selection and active RPC endpoint keys are per profile: MAIN keeps legacy keys; DECOY
uses separate `decoyLws*` and `decoyNetwork*` keys, disabled/default embedded Tor, and
never inherits MAIN's proxy or node selection. Shared node catalog, cache, logs, Tor
directories and external providers do not provide per-profile circuit isolation. See
`docs/security-model.md` for implemented controls, threat models, regression
requirements and remaining boundaries.

## 5. Build, test, and evidence policy

- **Do not compile locally.** Do not run `./gradlew`, `make`, `cmake`, `docker`/
  `podman`, `adb`, emulators, or any project build.
- **Do not run tests locally.** Unit and instrumented tests are authoritative only in
  GitHub Actions.
- **Static analysis is allowed and expected.** Reading files, `git` inspection,
  `grep`/`rg`, Python static checks in `scripts/`, XML/TOML/YAML parsing, `bash -n`,
  and `git diff --check` do not execute the application. Use them.
- **CI is manual-only.** All workflows use only `workflow_dispatch`. Release embeds
  the required test jobs from Tests; no callable or automatic entry point is allowed.
  Do not trigger, rerun, or cancel a
  workflow without explicit authorization; the agent is not authorized to start Actions.
  The owner gate and repository protections are described in `.github/workflows/AGENTS.md`.
- **GitHub security configuration.** Keep the security policy, issue-template contact
  link, Dependabot configuration, and manual dependency-review workflow aligned with
  `.github/SECURITY.md`, `.github/ISSUE_TEMPLATE/config.yml`, `.github/dependabot.yml`,
  `.github/workflows/dependency-review.yml`, and `docs/github-security.md`. Do not
  replace the active CodeQL default setup with an incompatible advanced workflow, and do
  not add workflow triggers outside `workflow_dispatch`. Remote repository settings
  (Private Vulnerability Reporting, Dependabot features, CodeQL languages, secret
  scanning options, Actions permissions, rulesets, branch protection) change only with
  explicit owner authorization and must be documented in `docs/github-security.md`.
  Do not dismiss dependency, code-scanning, or secret-scanning alerts to make checks
  pass; fix or record the technical blocker.
- **Static linting and formatting are allowed.** Run the checked-in linters without
  compiling: `ktlint`, `clang-format --dry-run --Werror`, `ruff check` /
  `ruff format --check`, `shfmt -d`, `shellcheck`, `yamllint`, `zizmor`, and `actionlint`.
  The configurations in `.editorconfig`, `.clang-format`, `.yamllint`, and
  `pyproject.toml` are authoritative. Never reformat vendored Monero or bypass a linter
  by disabling a rule without a documented project reason. A formatting-only change is
  not proof of compilation; CI remains the build and test authority.
- **CI is the build authority.**
  - `.github/workflows/test.yml`: JVM unit tests, Android Lint, JNI symbol contract,
    localization, Kotlin/C++ policy, native archives, instrumented tests.
  - `.github/workflows/dependency-review.yml`: owner-gated manual dependency review
    between supplied base and head refs; vulnerability review only, no license policy.
  - `.github/SECURITY.md` and `.github/dependabot.yml`: security reporting policy and
    version-update configuration; remote activation of Dependabot version updates occurs
    only after merge to the default branch.
  - `.github/workflows/release.yml`: required test suite, unsigned release APKs,
    isolated ANON/NERO signing with pinned certificates, checksum/signature verification,
    and private draft staging. Explicit publication authorization may be granted in advance.
- **Every diagnosis requires a root-cause pass.** A compile error, compiler warning, test
  failure, crash, JNI diagnostic, or sanitizer report requires the same process
  even when its job succeeds. Review available logs and artifacts from historical,
  successful, failed, and cancelled runs. Attribute warnings to project code,
  project build configuration, dependencies, or runner tools. Expired evidence
  must be marked unavailable. When fixing a toolchain warning, verify the
  compiler and platform selected after configuration before treating its removal
  as a fix. For each confirmed diagnosis:
  1. root-cause analysis;
  2. a repository-wide search for the same pattern and related variants;
  3. a fail-closed fix;
  4. a regression test or static check;
  5. a private incident record and reusable troubleshooting guidance in `docs/ci/README.md`.
  Compare the resolved toolchain and reports against the exact tested SHA. Record
  cancellation and unavailable or missing artifacts separately from test failures.
  A successful job does not clear a compiler warning or sanitizer finding.
  A disappearing original diagnostic is not completion. Do not hide warnings with
  `continue-on-error`, `|| true`, blanket suppressions, or removed checks. A type/import
  error after a refactor is a pattern signal: check every call site, nullable preference
  read, and injected dependency in the same change.
- **Evidence levels.** Label conclusions as:
  - *verified static*: directly visible in a file or produced by a static check;
  - *inferred*: follows from code but was not executed;
  - *unverified*: needs CI, a device, or a cryptographic review.
  Never present static review as proof of runtime behavior, fund safety, or security.

## 6. Error handling and logging

Treat a failed credential rollback as an uncertain wallet state. Preserve recovery files until the wallet is closed and recovery succeeds. Require a report from each expected flavor before attributing a lint or device result to a revision.

- Preserve coroutine cancellation: catch `CancellationException` and rethrow it.
- Do not swallow exceptions that indicate an inconsistent wallet, profile, or proxy
  state. Log a redacted technical message and return a failed result.
- User-visible errors use string resources. Internal wallet2 text may be logged only
  after checking it does not contain secrets; it is not a UI string.
- Prefer explicit result types (`Result`, sealed errors, typed exceptions) over
  sentinel values. Existing code uses `Boolean` and sentinel returns in native paths;
  do not add new ambiguous sentinels without documenting the failure meaning.
- Never retry a security-sensitive operation by falling back to a weaker path.
- Do not add analytics, telemetry, crash-reporting SDKs, or remote logging.

## 7. Compatibility

- Android floor: `minSdk = 29` (Android 10). `compileSdk` is 37 with
  `compileSdkMinor = 2` (API 37.2); `targetSdk` is 37. Do not raise the floor or
  change target behavior without a compatibility review.
- ABIs: `arm64-v8a` and `armeabi-v7a` only. `x86_64` has no native build target; do not
  advertise it.
- Product flavors: `anon` and `nero`. `nero` is view-only; do not add spend, decoy, or
  backup-export paths to it.
- Production application IDs are `dev.uhden.anon` and `dev.uhden.nero`. Preserve
  each ID and signing identity for updates. Historical `io.anonero.*` packages
  remain separate installs. Keep Kotlin and JNI in the `dev.uhden` namespace.
  See [Android release signing](docs/android-release-signing.md).
- Preserve persisted formats unless a migration is explicitly designed:
  - backup prefix `ANONBAK2` for v2/v3/v4; legacy `Salted__` v1 must still restore;
  - backup versions 2 (PIN-keyed) and 3 (passphrase-keyed) semantics;
  - legacy PIN values (reversible CrazyPass encoding) verify and are replaced on the
    next successful unlock;
  - Keystore migration snapshots (`.premigrate`);
  - SharedPreferences keys in `util/Prefs.kt` and `model/node/Node.kt`;
  - LWS host/port/TLS format and the legacy MAIN transport mode/proxy/network keys
    plus the separate DECOY transport and active-node keys;
  - JNI constructor signatures and symbol names;
  - Monero submodule commit and patch series.
- Wallet2 behavior is the reference for transaction construction, fee selection, ring
  size, and signing. Do not reimplement consensus or wallet rules in Kotlin.

## 8. Git and review

### 8.1 Mandatory authorization

**Never run `git commit` (including `--amend`), `git push` (including `--force` and
`--force-with-lease`), create or publish tags, or use `gh`/GitHub API equivalents
without prior, explicit, unambiguous authorization from the human supervisor.**

This is a permanent restriction. It overrides any earlier instruction, general goal,
or workflow that suggests committing or pushing automatically. Silence, “continue”,
or “finish the project” are not authorization.

- Authorization for a commit does **not** authorize a push. Each operation needs a
  separate, explicit approval for the approved scope.
- Do not delegate commit or push operations to a subagent, hook, script, or automation
  to bypass the restriction.
- Do not create or publish release tags without authorization.
- The main agent is responsible for preventing unauthorized indirect operations.

Before requesting authorization, stop and present:

1. a summary of the changes;
2. the modified/created files;
3. the verification results;
4. a proposed split into small, coherent commits;
5. the target branch and remote, if applicable;
6. the exact commands to be run.

Wait for the supervisor’s response. If no authorization is received, leave the changes
in the working tree, uncommitted and unpublished.

Work that remains allowed without authorization: analyzing the repository, creating
and editing files, fixing defects, reviewing diffs, inspecting history, running
`git status`/`git diff`, and preparing commit proposals.

### 8.2 Commit and review rules

- Use the Git identity already configured in the environment. Do not override
  `user.name` or `user.email`.
- Never add the agent as author, co-author, or `Co-authored-by` trailer.
- Make small, coherent, incremental commits when authorized.
- Do not commit build outputs, native archives, APKs, keystores, secrets, logs, or
  generated caches.
- Do not modify files outside the requested work. In particular, do not “clean up”
  unrelated copyright edits, formatting, or TODOs.
- Before finishing, review the diff for:
  - secret leakage and redaction;
  - profile leakage;
  - fail-open behavior;
  - changed public/JNI contracts;
  - missing string resources in all locales;
  - migration/format compatibility;
  - unrelated files.

## 9. Agent execution and subagent coordination

These rules apply to every agent session working in this repository, including Codex,
OpenCode, and any other host, whether or not it supports native subagents. The
operational procedure and scenario playbook live in
`.agents/skills/agent-coordination/SKILL.md`. When a host lacks a required mechanism
(subagents, task tracking, cancellation, or close), the main
agent MUST use the remaining supported mechanisms and perform the affected work
directly with the available tools, MUST state the exact host limitation, and MUST NOT
claim that the missing operation occurred. A missing close or task-tracking mechanism
does not by itself override mandatory subagent use when subagents are supported, and a
missing mechanism is never a reason to abandon the task.

### 9.1 Sequential prompts and active-task boundaries

- **ONE PROMPT AT A TIME.** Each independent prompt is one unit of work. The main agent
  MUST process at most one independent prompt at a time and MUST finish it completely,
  including the synchronization barrier in §9.5, before starting another.
- When the environment exposes or controls a queue of prompts, the agent MUST observe
  FIFO order. The main agent MUST NOT start, pre-plan implementation of, delegate, or
  mix objectives from a later independent prompt while an active prompt is incomplete.
- The main agent MUST NOT abandon the active prompt because another prompt is pending,
  and MUST NOT emit a final response while delegated work or required internal
  operations remain active. Provisional final responses are prohibited.
- Classify user input before acting:
  - a **new independent prompt** waits until the active prompt passes the completion
    gate in §9.9;
  - a **clarification**, **extension**, or **correction** of the active task MUST be
    incorporated immediately into the active plan and task register, MUST be sent
    immediately to every affected running subagent, and MUST be reflected in future
    briefs; affected work and conclusions MUST be rechecked;
  - an **explicit interruption, cancellation, or priority change** from the user takes
    precedence over the current plan. A priority change affecting the active prompt
    reorders or reprioritizes its units; a request to switch to a different independent
    task is a new independent prompt and remains queued unless the user explicitly
    cancels the active prompt. On interruption or cancellation, the main agent MUST stop
    or cancel active subagents, descendants, and internal operations when the host
    permits, record what was and was not completed, and MUST NOT start a queued
    independent prompt as part of the cancelled work. If the host cannot stop or cancel
    a worker, the main agent MUST record its session ID and status, MUST NOT claim that
    the worker stopped or cleanup completed, MUST report every still-active worker
    explicitly in the cancellation response, and MUST continue observing it or its
    terminal state when the host permits.
- A user clarification still cannot override an anonymity, privacy, security, or
  Git-authorization invariant in this file. Stop and report that conflict under the
  instruction hierarchy at the top of this document.
- A context compaction is not task completion and MUST NOT trigger a final response or
  starting or accepting a later prompt. Reconstruct state under §9.8 and continue.

### 9.2 Mandatory subagent use and main-agent ownership

- For any task of significant complexity, the main agent MUST use specialized
  subagents from the start when the host supports them. Significant complexity includes
  multi-file or multi-subsystem changes, research combined with implementation, security
  audits, broad static analysis, independent verification, or work whose components have
  distinct ownership boundaries.
- Appropriate parallel delegations include repository reconnaissance, technical
  research, architecture analysis, static analysis, dependency mapping, independent
  component implementation, code review, defensive security audit, regression
  detection, platform compatibility review, documentation review, independent change
  verification, and test/CI analysis.
- The main agent MAY skip subagents for a trivial single-step task or when splitting a
  tightly coupled change would create more coordination risk than benefit. It SHOULD
  avoid artificial delegation and unnecessary subagents.
- If the concurrency limit is reached, the main agent MUST organize remaining work in
  successive batches and continue as capacity becomes available. Temporary inability to
  create a subagent MUST NOT cause abandonment; the main agent MUST continue useful
  work and complete the task directly if delegation remains unavailable.
- The main agent is the coordinator and remains ultimately responsible for the entire
  prompt. Its responsibilities are to:
  - interpret every user requirement;
  - produce a complete work plan;
  - identify dependencies between tasks;
  - divide work into independent units with explicit ownership;
  - assign explicit responsibilities and the applicable `AGENTS.md`/skills;
  - supervise subagent progress and perform useful non-overlapping work while they run;
  - resolve implementation conflicts;
  - integrate all compatible results;
  - review every modification;
  - verify compliance with the original objectives and authorized checks;
  - confirm that all subagents and descendants have finished;
  - issue the final response only after the completion gate passes.
- Delegation never transfers responsibility to a subagent.
- Subagents MUST NOT create descendants unless the main agent explicitly authorizes
  further delegation in the brief. Any created descendant MUST be reported to the main
  agent immediately with its session ID and status, and repeated in the parent's
  completion report. A parent MUST NOT finish while any descendant is active.
- Each subagent brief MUST state its objective, read-only or write scope, owned
  paths/components, forbidden actions, applicable instructions/skills, dependencies,
  expected evidence and uncertainty, and reporting format. Subagents MUST report file/line
  evidence and uncertainty, not only conclusions.

### 9.3 Ownership and conflict prevention

- Before distributing work, the main agent MUST establish explicit ownership of files,
  directories, modules, and components.
- Read-only investigations MAY run concurrently. Concurrent writers MUST NOT share a
  file or component. When practical, assign exactly one writer per component.
- Coupled files that must change together (for example a skill and
  `.agents/SKILLS.md`, a Kotlin model and its JNI constructor contract, or a workflow
  and its synchronizer) MUST have one writer or be executed sequentially. Concurrent
  writers MUST NOT mutate overlapping files or paths, share the Git index or staging
  area, or run a static check that observes files another writer is still changing.
- Coordinate shared-interface changes before writes begin. Keep cross-cutting or
  incompatible changes with one owner or run them sequentially within the same prompt.
- Two tasks with incompatible modifications MUST be executed sequentially. Review
  component dependencies before integration. Final verification MUST run against a
  quiescent working tree after all relevant writers stop.
- Respect existing user changes. Subagents MUST NOT revert another agent's or the
  user's work and MUST NOT overwrite another subagent's modifications without explicit
  main-agent coordination.
- All subagents inherit this document, the closest directory `AGENTS.md`, the relevant
  skills, the no-build/no-local-test rules, the no-secret and profile-isolation rules,
  and the Git authorization rules in §8.1. They MAY perform read-only Git inspection
  (`status`, `diff`, `show`, `log`, `ls-tree`) but MUST NOT mutate the index, history,
  branches, tags, submodule state, or any repository state, and MUST NEVER commit, push,
  create or publish tags, publish releases, dispatch workflows, or invoke any equivalent
  GitHub write operation, regardless of authorization; only the main agent may execute
  explicitly authorized Git or CI operations under §8.1 and §5. Root §8.1 prohibits
  delegating Git write/publication operations to a subagent to bypass human
  authorization. The main agent remains responsible for preventing unauthorized indirect
  operations.

### 9.4 Task register and tracking

- The main agent MUST maintain an up-to-date task register for the active prompt using
  the host's native planning/tracking mechanisms when available. When no host planning
  mechanism exists, it MUST maintain the register in working context and restate it
  after compaction or before long waits; if the host provides an external
  non-repository scratch area, task metadata MAY be kept there without secrets or wallet
  data. If no mechanism exists, it MUST state the host limitation and reduced
  compaction-recovery ability. It MUST NOT create temporary tracking files in the
  repository unless the deliverable itself requires them.
- Every task in the register MUST record: identifier, objective, owner, dependencies,
  scope, status, result, pending verifications, and blockers.
- Statuses SHOULD use equivalents of `PENDING`, `RUNNING`, `WAITING`, `COMPLETED`,
  `FAILED`, `BLOCKED`, `CANCELLED`, `INTEGRATED`, and `VERIFIED`.
- The register MUST contain enough state to reconstruct the active task after context
  compaction: original requirements, split units, ownership, active subagent IDs and
  descendant relationships, completed work, integrations, pending checks, and known
  blockers.

### 9.5 Mandatory synchronization barrier before completion

Before ending any prompt, the main agent MUST execute this barrier:

1. Query the status of every subagent created for the active prompt, including
   descendants created by subagents.
2. Wait for every still-working subagent to finish.
3. Collect all results.
4. Review every report and every modified file or generated artifact.
5. Resolve detected errors and conflicts.
6. Reassign incomplete tasks when needed, or complete them directly when necessary.
7. Integrate every compatible change.
8. Re-read the final diff after steps 5-7 and verify the integrated result against a
   quiescent working tree with the authorized static checks or evidence required by the
   task.
9. Confirm that no active subagent or descendant remains for the prompt.
10. Close subagents that are no longer needed when the host permits.

The barrier applies transitively to all descendants. A subagent MUST NOT consider its
task complete while it has running descendants or unintegrated results. The main agent
MUST NOT accept a parent subagent's completion claim without checking descendant state
when that state is observable. If the host hides descendant state, the main agent MUST
require the parent's attestation of every descendant with session ID and status and
inspect its evidence; missing or unverifiable attestation blocks completion.

The following are expressly prohibited:

- ending a prompt while any associated subagent is still working;
- ignoring pending results or treating delegated work as completed because it was
  delegated;
- confusing a timeout, poll, or waiting interval with subagent completion;
- cancelling subagents solely to finish sooner;
- transferring unfinished work to the next prompt in the queue;
- abandoning subagents because the main agent finished its own portion;
- sending a provisional or final response while internal delegated work remains;
- starting a subsequent independent prompt before the active prompt has fully terminated.

Timeouts MAY supervise progress or detect a stuck worker; they MUST NOT substitute for
effective synchronization and result collection.

### 9.6 Failure, blocked, and timeout handling

When a subagent fails, blocks, times out, returns an insufficient result, or an
independent review identifies a regression, the main agent MUST investigate the cause,
inspect partial work, preserve valid changes, correct ambiguous briefs, resume the same
subagent when possible, reassign to another subagent when appropriate, complete the
work directly if necessary, and repeat affected verification and independent review.
Before reassigning a unit or completing it directly, the main agent MUST cancel the
original worker when supported and confirm it stopped, or continue
supervising and collecting its result; it MUST NOT start a replacement writer while the
original worker remains active. It MUST NOT cancel a subagent only because it is taking
a long time, and MUST avoid infinite retries without changing strategy.

When a timeout expires before a worker finishes, the main agent MUST treat the worker as
still active unless the host reports a terminal state, keep monitoring, and resume or
collect its result. It MUST NOT mark the work complete or cancel the worker solely
because the wait elapsed.

If a worker remains unresponsive and the host provides no cancellation or close
mechanism, the main agent MUST record the concrete blocker and observable worker state,
preserve partial results, and ask the user for an explicit decision. If the host still
cannot cancel or close it, the main agent MAY report only a blocked or incomplete result
that states the unresolved worker and host limitation; it MUST NOT claim the active set
is empty or that the task completed.

If a real blocker makes part of the work materially impossible, the main agent MUST try
compatible alternatives, complete all independent tasks, document the blocker and
unverified aspects, and ensure no subagents or background operations are left
abandoned. It MUST NOT declare a blocked objective completed. No approval is needed
between internal phases unless the user requires it or a real authorization or security
boundary requires it.

### 9.7 Phased execution

Adapt these phases to the prompt; skip a phase only when it adds no work:

1. **Parallel reconnaissance.** Analyze architecture, affected components, existing
   constraints, risks, and dependencies with concurrent read-only subagents; collect
   every result before planning implementation.
2. **Planning and parallel implementation.** Consolidate findings, establish ownership,
   assign independent modifications, run compatible work concurrently, supervise
   progress, and resolve dependencies.
3. **Integration.** Wait for implementers, review all modifications, resolve conflicts,
   check cross-component coherence, and fix integration problems.
4. **Independent review.** Launch fresh reviewers when complexity justifies it,
   preferably distinct from implementers. Review correctness, quality, security,
   stability, resource handling, compatibility, regressions, requirement coverage, and
   documentation consistency.
5. **Correction and verification.** Fix findings, repeat affected reviews, run only
   authorized verification, check repository state, and confirm all subagents finished.
6. **Finalization.** Issue the final response only after the barrier in §9.5 and the
   completion gate in §9.9 pass.

### 9.8 Long sessions, context compaction, and background operations

- Task duration, repository size, or file count MUST NOT justify reducing the requested
  scope. During long sessions the main agent MUST keep the plan current, preserve
  original objectives, record relevant partial results, identify active subagents and
  pending dependencies, continue after context compaction, and recover existing
  subagent state before creating replacements.
- After context compaction, reconstruct the active task from the task register, original
  requirements, repository state, and observable subagent/background status. Continue
  from the last verified point. Do not repeat completed research or convert a requested
  implementation into a proposal.
- The synchronization rules extend to internal background operations started for the
  prompt, including local processes, asynchronous commands, scripts, automated static
  analysis, generated files, delegated operations, and authorized remote/CI
  verification or build/test jobs (never local builds or local tests). Subagents MUST
  terminate every background operation they start before reporting completion, or
  report its command, identifier, and status to the main agent. The main agent MUST
  confirm that operations required for the task have finished and reviewed their
  results before finalizing. This rule does not authorize local builds or local tests,
  which remain prohibited by §5.
- Respect only explicit user exceptions, such as not waiting for a GitHub Actions
  workflow dispatch that is authorized under §5 and requested by the user, or starting a
  service that must remain running. Existing restrictions on local builds, local tests,
  CI dispatch, commits, pushes, tags, and publication remain unchanged.

### 9.9 Completion gate

Before the final response, the main agent MUST verify:

- [ ] All requirements of the active prompt were reviewed.
- [ ] All feasible tasks in the active, non-cancelled scope are complete.
- [ ] Cancelled or interrupted work, partial results, and cleanup status are reported
      honestly and cancelled scope is not labeled complete.
- [ ] No delegated task is unsupervised.
- [ ] No subagent or descendant for the active prompt is still active, unless the §9.6
      host-without-cancellation/close exception is documented as a blocked/incomplete
      result naming the unresolved worker, with no completion claimed.
- [ ] All results were collected and all modifications reviewed.
- [ ] Compatible changes were integrated and conflicts resolved.
- [ ] Identified errors within scope were corrected.
- [ ] Only authorized verifications were performed and potential regressions checked.
- [ ] Pre-existing user changes were preserved.
- [ ] Real blockers are documented and no blocked objective is claimed complete.
- [ ] No unexplained internal or background operation remains pending.
- [ ] Final repository state was checked.
- [ ] No subsequent independent prompt was started.

If an applicable item remains pending and an authorized action can resolve it, the main
agent MUST continue working. The final response MUST confirm that no active subagents or
descendants remain, except that under the §9.6 unresolved-worker exception it MUST
instead report a blocked/incomplete result naming the unresolved worker and host
limitation and MUST NOT claim the active set is empty or that the task completed. It
MUST also state, when applicable, the changed files, added instructions, removed
contradictions, created or updated skills, verifications performed, host limitations,
remaining blockers, cancelled or partial results, and cleanup status.

## 10. Critical anonymity, privacy, and security tasks

The following changes require an explicit threat-model and regression review before
editing:

- private-key or seed handling;
- wallet creation, restore, or password/key migration;
- transaction construction, fee calculation, output selection, coin control;
- signing, unsigned/signed transaction exchange, key-image/output import/export;
- serialization/deserialization of wallet or backup data;
- PIN verification, Keystore wrapping, duress PIN, decoy wallet;
- Tor/I2P/VPN/custom-proxy start, stop, routing, or proxy application;
- LWS configuration, login, trust, or sync;
- node selection, DNS behavior, or any new network identifier;
- logging, notifications, clipboard, analytics-like state, or persistent identifiers;
- local-exposure UI such as stealth, decoy, duress, screenshots, and recents;
- JNI handle lifetime, callbacks, and native memory;
- release signing and artifact verification.

For each, document:

1. the asset being protected;
2. the adversary and attacker capability, including linkability/correlation;
3. the data flow and trust boundaries;
4. the failure mode if the change is wrong;
5. the residual anonymity, privacy, and security limits;
6. the compatibility surface;
7. the CI evidence that will be required;
8. the rollback plan.

A static review is not a security or anonymity proof. State that limitation in the final
report.

## 11. Documentation maintenance

Keep instructions close to the code they govern:

| Change | Update |
| --- | --- |
| New/changed architecture or build policy | `AGENTS.md`, affected directory `AGENTS.md`, `docs/README.md`, `docs/architecture/overview.md` |
| New/changed subsystem procedure | Matching `.agents/skills/<name>/SKILL.md` and `.agents/SKILLS.md` |
| New/changed agent execution, delegation, or prompt-coordination policy | `AGENTS.md` §9, `.agents/skills/agent-coordination/SKILL.md`, `.agents/SKILLS.md`, `docs/README.md`, and `docs/development.md` |
| New/changed CI gate or release step | `.github/workflows/AGENTS.md`, `github-actions` skill |
| New/changed GitHub security feature or administrative procedure | `docs/github-security.md`, `github-actions` skill, `.github/workflows/AGENTS.md` when workflows change |
| New persisted/legacy format | `compatibility-migrations` skill, compatibility section here |
| Dependency/toolchain pin change | `docs/architecture/dependencies.md`, `external-libs/AGENTS.md`, `github-actions` skill |
| Work status or incident evidence | Track separately in issues or private reports. Keep reusable procedures in the guides. |
| CI failure, warning, or recurring diagnostics | `docs/ci/`, `.github/workflows/AGENTS.md` |
| New/changed transport mode or proxy policy | `docs/architecture/network-transport.md`, `tor-networking` skill, `docs/security-model.md` |
| New anonymity, privacy, or security boundary/limitation | `AGENTS.md`, relevant skill, `docs/security-model.md` |

Rules for documentation:

- In document tables, show the full repository-relative path as the link text. Resolve
  the link target from the Markdown file containing the table and verify it exists.

- Reference real paths and symbols. Do not invent files, commands, or APIs.
- Describe what exists, not what is planned. Mark proposals explicitly.
- Avoid duplicating large procedures across files; link to the owning skill. Root §9
  and `.agents/skills/agent-coordination/SKILL.md` intentionally keep the mandatory
  completion gate synchronized so the root contract stays self-contained; update both
  whenever either changes.
- Do not include tool versions unless they are verified project requirements. The
  authoritative versions live in `gradle/libs.versions.toml`, `build.gradle.kts`,
  `gradle/wrapper/gradle-wrapper.properties`, and `external-libs/build.sh`.
- Remove or correct instructions when the code changes; stale instructions are a
  security defect.

## 12. Known limitations

- Multi-transport support (embedded/external Tor, i2pd/InviZible/official I2P Java, system VPN, custom SOCKS5) is
  implemented and statically reviewed. Live provider availability, DNS behavior,
  wallet2 `socks5://`/HTTPS handling, and Android per-app VPN routing remain unverified.
  `TRANSPORT_VPN` proves a VPN network exists, not that ANONERO is included or leak-free.
  Embedded Tor has no bridge/pluggable-transport configuration; external providers must
  be started separately by the user. Most external providers are validated by loopback
  SOCKS5 probing rather than app-specific identity checks; only I2P Java has package
  visibility checks.
- No Gradle dependency lockfile or dependency verification metadata is checked in;
  generating them requires a resolution step that is not permitted locally.
- The decoy wallet is separation of wallet files and secrets, **not** plausible
  deniability. Root/forensic access can discover the decoy file, alias, and PIN hash.
- Stealth mode reduces casual exposure. It is not anonymity and does not defeat
  screen-capture-privileged apps, accessibility services, root, or forensic imaging.
- Tor hides the network path, not timing, amounts, or the fact that a wallet is
  syncing. LWS sees the view key and incoming transaction metadata.
- Seven patches of the series are adapted from the `monero_c` lineage and are licensed
  under LGPL-3.0; `0008-enforce-tls-for-https-daemon-address.patch` is project-original
  and Apache-2.0. Container-only patches 0009, 0010 and 0013 are project-original Apache-2.0;
  verify the upstream MIT header notices and BSD-2-Clause-Patent Bytewords notice before redistribution. See
  `external-libs/patches/README.md` and `external-libs/patches/LICENSE-LGPL-3.0`.
- Signed-file relay is disabled in both ANON and NERO. Resume it only when wallet2 can
  validate actual outputs, fees, payment ID and change against the reviewed payment and
  submit the same validated object. Include substituted and multi-transaction fixtures in
  CI. Exported signed files are for external broadcast; label the UI accordingly. The Kotlin
  native declaration stays private and the static boundary check rejects application
  call sites.
- V4 archives require an independent password. Keep the seed passphrase for
  wallet identity, and never retry a PIN after a v4 seed credential failure.
  Preserve v1–v3 restore and the ANONBAK2 envelope. Test both v4 copy types.

### Wallet lifecycle contracts

The managed slot stays reserved through native close and profile deletion checks
both managed and auxiliary ownership. Never treat the absence of a visible
wallet during close as authorization to reopen or delete its files.
Auxiliary wallets remain owned until native close explicitly succeeds. Use the retained
registry and its deletion guard; never discard a failed-close wrapper, delete its backing
files/credentials or publish backup/decoy success first. Backup export rejects NERO and
DECOY before accessing MAIN scratch state. Native output/history conversion is atomic:
failed allocation/conversion must raise an error, never expose a partial successful list.
JNI checks compare Kotlin declarations with native source types, four model
constructors and four callbacks. Generated descriptors, linkage and native lifetime
still require CI and device review. Acquire managed ownership before configuring
background sync and reject mismatched watch-only status. Legacy proxy onboarding uses the common
transport editor.

Never infer a local LWS from a SOCKS destination. Cleartext clearnet LWS is
limited to loopback in system VPN mode; loopback aliases normalize to `127.0.0.1`.
Remote custom proxies require TLS; malformed/whitespace hosts and invalid transport
configurations are rejected before persistence or compatibility checks.
Direct authorization requires successful VPN monitoring and retries registration
only on a later authorization. Compare the latest saved profile before reusing
consent. Pending payment rows must match the request supplied to JNI, including
order, account and amounts. Imported signing summaries take precedence over routes.

For outbound wallet activity, reject stale profile or transport snapshots after
proxy acquisition. Refresh callbacks must keep an offline wallet offline and must
have a current ready transport before reconnecting. Compare route identity rather
than node-selection preferences when reusing an applied route; clear applied and
recovery state under the transport lock on failure. Serialize embedded-Tor actions
and tag listener publications with a run token; reject stale callbacks and reapply
a restarted endpoint only for the captured wallet/profile/config/LWS snapshot.
Validate embedded listeners as loopback with a valid port, confirm daemon-off on
stop, fail startup/timeout closed, keep the daemon-may-be-running guard and queue a
confirmed stop after a partial start, and stop embedded Tor on failed wallet startup.
Clear in-memory Tor event logs on start, stop, dispose, profile change, wipe and UI
lock; finish diagnostic clear/export cleanup across cancellation.
Publish the lock overlay and clear clipboard/cache/route drafts before waiting on the
wallet network and transport locks; serialize backup export with the wallet network
lock and reject a blank recovery seed. Failed LWS commits leave LWS disabled while
restoring previous endpoint fields; failed node commits restore each key's presence
and value. Network-setting failures revoke the applied route and clear native/UI
daemon trust. The receive screen issues a fresh subaddress when opened or requested.
Serialize wallet open, wipe, transport changes and reconnects through the wallet
network lock; clear native and UI daemon trust and sync state on failure.
Single-recipient and multi-recipient construction and unsigned export bind the
displayed wallet, profile and account through the exact pending wrapper; reject
and dispose failed native pending objects before publishing them, refresh wallet
state after successful QR imports, preserve an existing draft when an unsigned import
fails validation, and keep signed-file relay disabled in both builds. QR imports and
exports serialize with wallet lifecycle operations, cap payloads (2 MiB for animated QR),
and remove scratch files on every exit path. Use the versioned view-only key payload
codec (`NeroKeyPayloadCodec`) and reject unsupported versions or malformed keys; restore
previews must not display seeds or node credentials. Wrong-typed preferences cannot crash startup or grant network/view-key
authority: LWS loads disabled, transport blocks the route, credential hashes do not
match, corrupt PIN throttles stay locked, and stealth redaction stays enabled.
Transport/LWS writes share the wallet network lock. Backup validation distinguishes
unauthenticated legacy v1 CBC from authenticated ANONBAK2 v2/v3 and v4, validates and
untrusts restored nodes, and persists a legacy active node only when current transport
and TLS policy accepts it. Profile removal clears legacy as well as current wrapped-key
references and only the active profile's LWS/transport/active-node keys.

## Continuous Agent & Skills Maintenance

Run `python3 scripts/validate-agent-knowledge.py --scope worktree` before review.
For committed comparisons use `--scope range --base BASE --head HEAD`; range reads
the head snapshot, regardless of local edits. Project changes require a substantive
update to the relevant instructions or skill in the same change. Record reusable
constraints, failure causes and verification limits, rather than timestamps or status.
Review AK004 warnings manually: textual change size cannot establish semantic relevance.
The validator is read-only, executes Git without a shell, and does not run application
code, builds, tests, workflows or network operations. Its own script and regression
module are exempt from the synchronization gate to avoid recursive requirements.
See [the validation contract](docs/agent-knowledge-validation.md) for rules and limits.

A background-sync fault must require a fresh PIN-authenticated wallet open, clear
sensitive lock state and pending drafts, and keep the lock overlay until the Main-thread
handoff and session sanitation complete. Route pending-draft disposal through the
WalletState seam installed by AnonWalletHandler so pure JVM fault tests do not load
WalletManager or the native wallet library. Fresh unlock runs on the process-owned wallet
scope rather than a composition scope. NERO Send/Pay to Many must reach the
unknown-key-image preflight before enforcing a view-only balance, then resubmit from
refreshed state after import. Clearing the onboarding host must remove profile-scoped
node keys instead of silently reconnecting to a previously saved node, and a saved
transport without a compatible node must remain offline until a node is added or
selected. Receive must preserve its displayed subaddress across lock and recreation;
backup readers bound input/decrypted bytes and retry staged plaintext cleanup on discard;
LWS failure rollback restores the complete saved endpoint; node rollback restores key
presence; decoy creation/duress changes use synchronous submission latches and retain an
unacknowledged seed across lock/recreation until acknowledged.

For instrumentation diagnoses, reconcile aggregate and nested XML counts with actual test cases, per-flavor exit codes and captured guest output. Preserve the initial evidence before any eligible retry.

When a parser has a finite allowlist, review allocations before validation as well as the accepted payload. Record which allocations the platform performs before application limits apply.

## Release history

Use only `main` for development and distribution. Never create release branches.
Identify each version by an immutable annotated `v<SemVer>` tag on main,
including prerelease forms when a version gate permits them. Create tags with the
configured identity; the release workflow checks annotation and target commit but not
a tag signature, so verify any required tag signature separately before publication.
For 2.4.0 require version code 12 for each app, above 2.3.0 (11).
Keep the eleven-file draft inventory independent of the version code.
Verify the previous signer and an in-place upgrade for each package.
The Android version omits the leading v. Tag pushes never dispatch workflows.
Review the exact draft and asset digests before an authorized publication.
Never reuse beta APKs or infer authorization from a workflow result.

Release provenance protects installed wallets against package substitution.
A mutable or ambiguous ref could bind a trusted signature to unrelated code.
Dispatch on main, verify the annotated tag and exact checkout, and validate
target SDK and ELF architecture before and after signing. Keep the two
signers isolated. Require CI evidence for both ARM ABIs and physical upgrade
checks. These controls cannot establish wallet runtime safety or anonymity.
On mismatch stop distribution and fix forward without moving a published tag.

### Account-scoped operations

Capture WalletState.accountOwner before dispatch. Recheck isCurrentAccount
before using or publishing account data. Never default an absent signing
address to account zero. Ensure one wrapper per native history or output
collection and serialize refresh through conversion. Review pending handle
lifetime independently of account checks. Clipboard expiry may inspect its
one-copy marker, never a later clipboard payload.

### Native light wallet contract

Keep the scan origin and provisioning window independent of local activity.
Never accept a pending import as a completed scan. Recheck the authorized
profile, proxy and exact URL around login. A snapshot requires matching heights,
owned outputs, consistent totals and current authorization. Hold the snapshot
lock before transfer locks and release both before callbacks. Keep the
[client contract](docs/architecture/light-wallet-server.md), native fixtures,
localized disclosure and pins synchronized. Require live ARM interoperability
and routing evidence separately from the isolated codec job.
