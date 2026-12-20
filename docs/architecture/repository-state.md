# Repository state and instruction decisions

This document records the evidence and decisions behind `AGENTS.md`, the directory
instruction files, and `.agents/skills/`. It is not a substitute for those files.

## Audit metadata

- Date: 2026-11-09
- Audit baseline: `ed8b097` (`docs: add Apache-2.0 license headers and normalize comment style`)
- Current cycle: hardening commits through `52d67d4`; the CI compile-failure fixes and
  `docs/ci/` inventory were committed afterwards.
- Working tree: the copyright/newline normalization was committed in `52d67d4`; no
  uncommitted changes remain after this cycle.
- Scope: repository structure, build files, Android/Kotlin sources, C++ JNI adapter,
  native build scripts, CI workflows, tests, resources, and existing agent
  instructions.
- Existing agent instructions at the start of the audit: none. `.agents/skills/` and
  `docs/` were empty; this work adds the instruction and documentation set.

## Verified evidence

| Fact | Evidence |
| --- | --- |
| Android app is Kotlin only; no Java sources | `find app/src -name '*.java'` returned none; 127 `.kt` files |
| CI enforces the Kotlin/C++ source layout | `.github/workflows/test.yml` `native-language-policy`; `.github/workflows/release.yml` |
| Two flavors, view-only NERO | `app/build.gradle.kts` `productFlavors` |
| minSdk 29, compileSdk 37.2, targetSdk 37 | `app/build.gradle.kts` |
| ABIs arm64-v8a and armeabi-v7a only | `ndk.abiFilters`, `splits`, `external-libs/build.sh` |
| JNI adapter is C++ and project-owned | `app/src/main/cpp/anonero.cpp` (2195 lines), `anonero.h` |
| JNI symbol parity is statically checked | `scripts/check-jni-contract.py`, `test.yml` |
| Localization parity is statically checked | `scripts/check-i18n.py`, `test.yml` |
| Monero submodule pinned | `git ls-tree HEAD external-libs/monero` -> `85f036ba...` |
| Submodule not populated locally | `external-libs/monero` empty |
| Wallet-API patch series present | `external-libs/patches/0001..0008`, `apply.sh`, `README.md` |
| Patch series applies to the pin | `git apply --index --3way` on a clean `85f036ba` checkout |
| Native archives and adapter link | build in CI; API 35 smoke test passed on two runs, unstable without KVM |
| Embedded Tor with mandatory proxy | `TorService.kt`, `AnonWalletHandler.applyProxy`, `WALLET_USE_TOR` default true |
| Optional LWS over the selected transport | `PrivacySettings.kt` `LwsConfig`, `AnonWalletHandler.startService`/`reapplyLightWallet` |
| Keystore-bound wallet secret | `KeyStoreHelper.kt`, `WalletKey.kt` |
| PBKDF2 PIN gate and throttle | `PinHash.kt`, `PinThrottle.kt` |
| Backup v1–v4 compatibility | `EncryptUtil.kt`, `BackupHelper.kt`, tests |
| Stealth, decoy, duress, wipe | `PrivacySettings.kt`, `WalletProfiles.kt`, `DecoySettings.kt`, `SecureWipe.kt` |
| FLAG_SECURE and no OS backup | `MainActivity.kt`, `AndroidManifest.xml`, XML exclusion rules |
| CI release uses separate signing jobs, pins both certificates and verifies checksums | `.github/workflows/release.yml` |
| No runtime verification performed | no builds, tests, emulator, or device access used |

## State classification

### Implemented in source

- Kotlin/Compose Android application with Koin, DataStore, and a foreground wallet
  service.
- Wallet2 access through the C++ JNI adapter and prebuilt Monero archives.
- Create/restore (Polyseed and legacy), accounts/subaddresses, balances/history,
  UTXO freeze/thaw, coin control, send/sweep/pay-to-many, fee display, review,
  signing/verification, key-image/output exchange, UR/QR airgapped flows.
- Tor service with SOCKS proxy enforcement and fail-closed behavior.
- Optional LWS with view-key exposure and untrusted-server policy; it uses the selected
  transport and requires TLS for non-loopback clearnet.
- Keystore-wrapped wallet secret, PIN hash/throttle, legacy PIN migration.
- Encrypted backups with one AEAD envelope for v2–v4 metadata and a legacy v1 reader.
- Stealth mode, decoy/duress, secure wipe, sensitive clipboard.
- English, Spanish (Spain), Russian, Simplified Chinese resources.
- CI test/release workflows, native archive artifact, signing, checksums.

### In progress or incomplete

- Native reproducibility: the wallet-API patch series is checked in and applies to the
  pinned commit. The local submodule is uninitialized; CI builds the native archives, the
  adapter, and the debug APKs. The API 35 smoke test passed on `42874760135` and
  `43528256395` but is not stable on the KVM-less hosted runner.
- Documentation: `docs/` was empty; this audit adds the documentation index, architecture
  and JNI docs, anonymity/privacy/security model, features, development, build/release,
  state, dependency record, progress/roadmap/todo files, and the instruction system.
- No evidence of runtime/device validation of the current working tree.

### Pending or out of scope

- Java migration. Already complete.
- Another native runtime or FFI layer. Kotlin/Compose and C++/JNI are the permanent
  architecture.
- Removal of legacy compatibility formats. No deprecation decision exists.
- A quantified traffic-correlation study or an independent external threat-model review
  beyond the adversary matrix in `docs/security-model.md`.

## Decisions

### 1. Kotlin/Compose + C++ is the architecture

The repository’s build files and CI enforce Kotlin for Android and C++ for the JNI
adapter:

- `app/build.gradle.kts` and `app/CMakeLists.txt` (C++ adapter);
- `.github/workflows/test.yml` `native-language-policy`;
- `.github/workflows/release.yml` policy step;
- the project-owned native boundary in `app/src/main/cpp/`.

The instructions document Kotlin/Compose + C++/JNI as the permanent architecture and do
not include a separate native-runtime skill.

### 2. `native-jni` combines the native and FFI procedures

The native boundary is C++/JNI with handle lifetime, local/global references, callbacks,
and wallet2 status mapping. A single `native-jni` skill covers that procedure and
references the directory
`AGENTS.md`.

### 3. `compatibility-migrations` replaces `code-migration`

There is no Java left to migrate, and C++ is intentional. The useful migration work is
persisted-format compatibility (backups, PIN, Keystore snapshots), Monero patch/pin
upgrades, and Android toolchain upgrades. The skill is scoped to that work.

### 4. Directory instructions are limited to real subtree differences

- `app/AGENTS.md`: module build, state, persistence, UI, tests.
- `app/src/main/cpp/AGENTS.md`: JNI contract, memory, exceptions, linkage.
- `external-libs/AGENTS.md`: pinned native build and patches.
- `.github/workflows/AGENTS.md`: CI trust boundaries and release invariants.

Other directories are covered by a skill; adding an `AGENTS.md` there would duplicate
procedure without adding subtree-specific constraints.

### 5. Static analysis only

The environment prohibits local builds/tests. The instructions explicitly allow static
checks that do not execute the app (`scripts/check-*.py`, grep, parsing, shell syntax
checks) and require CI evidence for runtime claims. This matches the repository’s CI
design.

### 6. Application source and Git state

The instruction pass added documentation and instructions only. A separate dependency
update then changed build configuration, native pins, CI workflow settings, and
documentation; it did not change Kotlin application source. A documentation pass then added
KDoc/comments and Markdown; it did not change behavior. The copyright/newline normalization
was committed in `52d67d4`. The CI compile-failure fixes were committed afterwards.

- Multi-transport networking is implemented: embedded/external Tor, i2pd/InviZible I2P,
  system VPN, and custom SOCKS5, with a transport↔node-network matrix. Live provider
  behavior, wallet2 `socks5://`/HTTPS handling, Android per-app VPN routing, and remote
  node discovery remain unverified or intentionally limited to the saved-node catalog.
## Known gaps and follow-ups

1. **Validate the restored Monero patch series.** The eight patches and their nested
   submodule pins are checked in; CI builds the native archives, the adapter, and the
   debug APKs. The API 35 smoke test passed on `42874760135` and `43528256395` but remains
   unstable on the KVM-less runner. Seven patches are adapted from `monero_c` under
   LGPL-3.0; `0008-enforce-tls-for-https-daemon-address.patch` is project-original under
   Apache-2.0 (see `external-libs/patches/README.md`).
2. **Initialize the Monero submodule for local native work.**
   `git submodule update --init --recursive` is required before patch application or a
   native build. Do not run it as part of an unrelated change.
3. **Validate instructions in CI.** Markdown/YAML/frontmatter were checked statically.
   Skill discovery and agent behavior still need a real agent run.
4. **Runtime anonymity/privacy validation.** Tor restart, LWS reconnect, background-sync
   lock, notifications, decoy switching, and wipe need device/instrumented validation;
   traffic correlation and remote-service observations remain unverified.
5. **Cryptographic review.** The PIN/Keystore/backup design is documented from code,
   not independently audited. Side-channel and Keystore behavior remain unverified.
6. **README accuracy.** `README.md` describes a build flow that depends on missing
   patches. Do not treat it as proof of the current checkout.
7. **Legacy compatibility lifecycle.** v1 backups and legacy PIN values are still
   supported. A future removal needs a deprecation decision and fixtures.
8. **Validate dependency updates in CI.** AGP/Gradle, CMake/NDK, Boost, and zlib
   changes are statically reviewed only. The `native`, Android, instrumented, and
   release jobs must pass before claiming compatibility.
9. **Add dependency resolution controls.** No Gradle lockfile or dependency
   verification metadata is checked in; generating them requires Gradle resolution in
   CI, not locally.

## Maintenance triggers

Update this document and the affected instructions when:

- the language policy or JNI boundary changes;
- the Monero pin, patch series, native dependency pins, NDK, SDK, AGP, Gradle, or
  Kotlin version changes;
- a persisted format or migration is added/removed;
- an anonymity, privacy, or security invariant or threat-model limitation changes;
- a CI gate, signing step, or release invariant changes;
- a new skill is added or a directory gains subtree-specific rules.

Do not update this document with unverified claims. Record the evidence source and the
date.


## Working-tree source hardening (2026-11-14, CI pending)

Implemented strict proxy/RPC/loopback validation, stale transport authorization rejection,
Tor listener invalidation, every-session state reset, captured-wallet callback guards,
profile-specific LWS configuration/consent, minimized diagnostic storage/export/native
logging, sanitized Java crash forwarding and SECRET notification previews. Added JVM and
instrumented regressions plus two static source guards in the manual JNI job. No new CI
run was initiated. See [audit](anonymity-audit-2026-11.md) for exact scope and pending risks;
upstream Monero and dynamic network behavior are not exhaustively verified.


## Continued development after the source audit (2026-11-14)

Implemented retained auxiliary ownership/close retry and atomic deletion guards; backup/
decoy success waits for closure; NERO/DECOY export is refused before MAIN scratch access.
Native snapshots fail atomically and four model constructors have static ABI guards.
Payment validation uses checked input snapshots; account/output errors are visible and
signature results are tied to input/session. Onboarding uses the common transport editor;
transport persistence/VPN state is hardened. Repository workflows are dispatch-only, with a
synchronized embedded release suite. See [report](../development-iteration-2026-11.md).
Existing run 43633496677 passed source compilation, native/JVM/lint/assemble gates on
committed a2c9cfb, but instrumentation failed before test execution. It does not validate
this uncommitted tree.

The independent manual `agent-knowledge-validation.yml` workflow checks Python
validator regressions and instruction structure, with an optional base ref for
committed knowledge synchronization. It requires the owner gate, read-only repository
access and full history; it performs no Android builds or artifact publishing.
Workflow execution remains unverified until an authorized manual CI run.

The current source includes SOCKS5 negotiation before external proxy readiness,
wallet-chain-aware node selection, and stale LWS startup/reapply guards. The native
adapter rejects unreadable message input and contains exceptions during transaction
input conversion. See [iteration and evidence](../development-iteration-modernization.md).

## GitHub security integration (2026-12-19)

The security policy, issue-template contact link, Dependabot version-update
configuration for Gradle and GitHub Actions, and manual owner-gated Dependency Review
workflow are on `main`. Post-merge inspection at `39877dd` confirmed that GitHub
recognizes `.github/SECURITY.md`, CodeQL analyses for `actions`, `c-cpp`, and `python`
succeeded with zero open code-scanning alerts (the 13 baseline actions cache-poisoning
findings closed after the revision redirect was removed), and Dependabot version updates
opened grouped PRs #1 and #2 with automatic labels. The maintainer merged both PRs:
`gradle/actions/setup-gradle` is v6.5.0, AGP is 9.5.3, Kotlin is 2.5.0, Gradle is 9.9.4,
Compose BOM is 2026.12.00, Haze is 2.3.0, Hummingbird is 1.8.0, and Sonner is 0.5.0;
open Dependabot alerts dropped from 8 to 0 without dismissal. Administrative hardening
on 2026-12-19 restricted Actions to the exact pinned-action allowlist with SHA pinning
required and created active `protect-main` and `protect-release-tags` rulesets. Secret
scanning and push protection remain enabled; generic non-provider patterns and validity
checks remain disabled after the API update, and the CodeQL `java-kotlin` default-setup
validation failed and was not retained. Private Vulnerability Reporting, dependency
graph/automatic submission, and Dependabot alerts/security updates remain enabled.
Owner-authorized manual workflows at `6bc0920` ran after the documentation commit:
Agent Knowledge Validation 50507973602 and Dependency Review 50507976575 (`937020a` to
`39877dd`) passed; Tests 50507978927 passed all nine jobs after a lint-only rerun for
Maven Central HTTP 429 (CI-039), validating JVM tests, lint, native archives, debug APK
assembly and API 35 instrumentation. See [`docs/github-security.md`](../github-security.md)
for evidence, decisions, and pending administrative actions.

### Evidence after the bf1cf25 build

Both Debug flavors linked for the ARM targets, and both JVM suites passed.
The lint and instrumented jobs stopped during dependency resolution. The
[CI inventory](../ci/README.md) distinguishes this revision from subsequent
source changes to authentication, snapshot recovery and network session checks.

Backup payload v4 separates the archive password from the seed passphrase without changing the ANONBAK2 envelope. Recovery on a second device still requires validation.
