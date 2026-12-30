# Engineering constraints for code changes

Read the [root policy](../AGENTS.md), then the applicable
[directory instructions and procedures](SKILLS.md). Check declarations
against the [dependency record](../docs/architecture/dependencies.md)
before changing pins. Record the safety analysis below before editing.

## Language and dependency policy

- Use Kotlin and Jetpack Compose on Android. Use C++ for the native
  adapter, wallet2 LWS client, native fixtures and build glue. Keep JNI
  as the only interface. No new Java, Rust or other native runtime.
- Keep upstream Monero in its pinned submodule. Record adaptations in
  [reviewable patches](../external-libs/patches/README.md). Never edit
  the submodule checkout as a shortcut.
- New third-party inputs need a concrete purpose, compatible license,
  maintenance and transitive review, fixed sources and integrity
  checks. Register Android libraries in
  [the catalog](../gradle/libs.versions.toml). Use the native manifests
  for native inputs. Match the root `buildscript` Kotlin version to the
  catalog value because that block lacks its accessor.
- For new project-owned source and scripts, use the full Apache-2.0
  notice from [ManagedWalletSlot.kt](../app/src/main/java/dev/uhden/model/ManagedWalletSlot.kt)
  with `Copyright (c) 2026, David Uhden Collado` where applicable. Keep
  a script's shebang first. Adapt comment delimiters and keep header
  lines within 72 characters where practical. Do not add a short license
  identifier. Trace moved, copied and extracted code before attributing
  it. Preserve all existing notices, copyright and license terms.

## Error handling and logging

- Propagate coroutine cancellation. Release owned resources in cleanup
  paths. A failed credential rollback leaves the wallet state uncertain.
  Keep recovery files until close and successful recovery.
- Return a failed result for inconsistent wallet, profile or proxy state.
  Prefer typed results to ambiguous sentinels. Document the meaning and
  caller handling of any required legacy sentinel.
- Use localized errors and reviewed fixed diagnostic events. Never
  display or log arbitrary wallet2 output. No tracking, analytics,
  crash-reporting SDKs or remote logging.
- Never retry a sensitive operation via weaker protection. Review
  cancellation, partial success and uncertainty before offering a retry.

## Compatibility

- Preserve Android 10 (API 29), `arm64-v8a` and `armeabi-v7a`. Check the
  [SDK levels](../docs/architecture/dependencies.md#build-toolchain),
  minor API and target behavior. A Linux codec fixture or emulator does
  not add a supported Android ABI.
- Keep `dev.uhden` in Kotlin and JNI. Preserve both
  [production IDs and signers](../docs/android-release-signing.md).
  Historical `io.anonero.*` packages remain separate installations.
  Never add spending, decoy setup or backup export to `nero`.
- Use the [migration procedure](skills/compatibility-migrations/SKILL.md)
  before changing a persisted format. Retain the `Salted__` v1 and
  `ANONBAK2` v2–v4 readers, the PIN and passphrase distinctions,
  legacy PIN upgrade and `.premigrate` recovery. See the
  [backup format table](../docs/security/threat-model.md#archive-authentication-and-credentials).
- Check `util/Prefs.kt`, `model/node/Node.kt`, MAIN's legacy transport
  settings, profile-specific LWS host, port and TLS choices, DECOY
  transport preferences and separate active node keys. Reject failed
  reads and writes without granting new consent.
- Preserve JNI constructors, exported names and the Monero patch order.
  Keep construction, fees, ring rules and signing in wallet2.

## Critical anonymity, privacy, and security tasks

Apply [wallet safeguards](wallet-safety.md) and review the
[threat model](../docs/security/threat-model.md) for the affected
boundary before edits. Include changes to secrets, onboarding, recovery,
authentication, backups, accounts, transaction or QR handling, outputs,
signing, routing, LWS, identifiers, storage, notifications, clipboard,
logs, screens, native ownership, signing keys and distribution.

Record the asset, possible observers and their capabilities, linkability,
data flow, trust boundaries, failure modes, mitigations and residual
risks. Name the affected formats, required regression and CI evidence
and safe rollback. Update the reusable guidance if the boundary changes.
State what remains unverified. A static review cannot prove security
or anonymity.

## Release history

Use [published evidence](../docs/reference/release-history.md) and the
[release procedure](skills/releases/SKILL.md). Preserve independent
signers and the exact verified draft. Check both version codes, tag
annotation and target, any separately required tag signature, checkout,
SDK, ELFs, candidate inventory, checksums and in-place upgrades. Keep
prerelease artifacts separate. Never move a public tag or distribute a
mismatched artifact. Stop distribution and fix forward. The
[authorization policy](verification.md#81-mandatory-authorization)
applies separately at each step.
