# Engineering constraints for code changes

Read the [root policy](../AGENTS.md) first. Use the [dependency guide](../docs/architecture/dependencies.md) for verified pins and patch provenance.

## Language and dependency policy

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

## Error handling and logging

Treat a failed credential rollback as an uncertain wallet state. Preserve recovery files until the wallet is closed and recovery succeeds. Require a report from each expected flavor before attributing a lint or device result to a revision.

- Preserve coroutine cancellation: catch `CancellationException` and rethrow it.
- Do not swallow exceptions that indicate an inconsistent wallet, profile, or proxy
  state. Log a redacted technical message and return a failed result.
- User-visible errors use string resources. Use only reviewed,
  fixed diagnostic events. Never log raw wallet2 text or use it as UI copy.
- Prefer explicit result types (`Result`, sealed errors, typed exceptions) over
  sentinel values. Existing code uses `Boolean` and sentinel returns in native paths;
  do not add new ambiguous sentinels without documenting the failure meaning.
- Never retry a security-sensitive operation by falling back to a weaker path.
- Do not add analytics, telemetry, crash-reporting SDKs, or remote logging.

## Compatibility

- Keep Android 10 (API 29) as the minimum. Check the [SDK levels](../docs/architecture/dependencies.md#build-toolchain)
  against Gradle, including the minor API. Review compatibility before
  changing target behavior.
- Android ABIs are `arm64-v8a` and `armeabi-v7a` only. The Linux
  `x86_64` codec target and emulator do not add an Android ABI.
- Product flavors: `anon` and `nero`. `nero` is view-only; do not add spend, decoy, or
  backup-export paths to it.
- Production application IDs are `dev.uhden.anon` and `dev.uhden.nero`. Preserve
  each ID and signing identity for updates. Historical `io.anonero.*` packages
  remain separate installs. Keep Kotlin and JNI in the `dev.uhden` namespace.
  See [Android release signing](../docs/android-release-signing.md).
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

## Critical anonymity, privacy, and security tasks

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

## Release history

Use only `main` for development and distribution. Never create release branches.
Identify each version by an immutable annotated `v<SemVer>` tag on main,
including prerelease forms when a version gate permits them. Create tags with the
configured identity; the release workflow checks annotation and target commit but not
a tag signature, so verify any required tag signature separately before publication.
Check both version codes against every previously distributed package.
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
