---
name: compatibility-migrations
description: "Use when changing persisted formats, legacy compatibility paths, backup or PIN migrations, the pinned Monero patch series, Android SDK/AGP/Gradle upgrades, or data migration between app versions. Java to Kotlin is complete; Kotlin/Compose and C++ are the permanent architecture."
---

# Compatibility and migrations

## When to use

- Changing a persisted format or preference key.
- Adding or modifying a backup version, legacy PIN path, or Keystore migration.
- Updating the pinned Monero commit, patch series, NDK, SDK, AGP, Gradle, or Kotlin
  version.
- Moving data or behavior from an older app version without losing user funds or
  history.

## Scope note

- The Java-to-Kotlin migration is complete: there are no `.java` files.
- C++ is the intentional native adapter language and the permanent native engine.
- The remaining migrations are **data, format, API, and toolchain** compatibility.

## Read first

- `AGENTS.md`
- `docs/user/features.md`
- `docs/architecture/dependencies.md`
- `app/src/main/java/dev/uhden/util/backup/EncryptUtil.kt`
- `app/src/main/java/dev/uhden/util/backup/BackupHelper.kt`
- `app/src/main/java/dev/uhden/util/backup/BackupArchive.kt`
- `app/src/main/java/dev/uhden/util/PinHash.kt`
- `app/src/main/java/dev/uhden/util/KeyStoreHelper.kt`
- `app/src/main/java/dev/uhden/util/WalletKey.kt`
- `app/src/main/java/dev/uhden/util/WalletProfiles.kt`
- `app/src/main/java/dev/uhden/util/Prefs.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `external-libs/build.sh`
- `external-libs/patches/apply.sh`
- `gradle/libs.versions.toml`
- `gradle/wrapper/gradle-wrapper.properties`

## Invariants

- Read old formats; write the current format. Do not silently drop a reader.
- Never lose access to funds, seeds, history, or the ability to restore a backup.
- Migrations must be idempotent, resumable, and rollback-safe.
- Do not delete a compatibility path without a written deprecation decision and a
  test vector proving the old format is no longer needed.
- Do not change a version marker (`ANONBAK2`, `v2:` PIN prefix, backup versions 2–4,
  `.premigrate`) without a migration.
- Do not lower cryptographic parameters to ease compatibility.
- Do not change `minSdk`, target behavior, ABI, JNI signatures, or the Monero pin as
  part of an unrelated migration.
- Do not commit patched submodule state or generated native archives.

## Current compatibility surface

### Android application identity

- `dev.uhden.anon` and `dev.uhden.nero` have independent signing identities;
  keep the IDs and certificates stable for future updates.
- Historical `io.anonero.*` builds have separate app data and Android Keystore
  storage from `dev.uhden.*` builds. Never require uninstalling a historical
  build to recover or verify wallet access in the new installation. The
  Kotlin and JNI namespace is `dev.uhden`.

### Backups

- v1: `Salted__` prefix, PBKDF2-HMAC-SHA256 11,000 iterations, AES-CBC. Read-only
  compatibility and accepted only as unauthenticated legacy input.
- v2: `ANONBAK2`, PBKDF2 600,000, AES-GCM, PIN-keyed wallet files (backup version 2).
  Must use the authenticated envelope.
- v3: same AEAD envelope, wallet files re-keyed to the seed passphrase (backup version
  3). Must use the authenticated envelope.
- v4: authenticated envelope, independent archive password and explicit `pinKeyedCopy`
  credential selection. Version 0 or a version/envelope mismatch is rejected before
  credential selection.
- Keep version syntax separate from the supported-version check. Verify complete
  JSON strings and numbers in `BackupVersionTest`, including zero-only decimal
  suffixes and integer overflow, before changing credential selection.
- `BackupArchive` accepts only flat entries (`anon.json`, `<walletName>`, and
  `<walletName>.*`), rejects symlinks, duplicate names, traversal, and non-fresh
  destinations.
- Do not change `BackupPayload`/`Backup`/`WalletBackup` fields without serializer
  defaults or a versioned migration.

### PIN and Keystore

- `PinHash` stores `v2:<iterations>:<salt>:<hash>`; legacy reversible values verify
  and are replaced on successful unlock.
- `PinThrottle` counts attempts before verification and uses the boot clock.
- `WalletKey` snapshots `<wallet>.keys` and `<wallet>` to `.premigrate` during
  migration, publishing the keys snapshot first and re-keying only after both
  copies exist. Retain both recovery sources across failed copies and native
  opens. A lone keys snapshot can precede cache capture. Preserve the live
  cache in that case. A lone cache snapshot can follow interrupted cleanup
  and must never overwrite the current cache. Retire the snapshots only
  after verifying the live credential. Ciphertext presence alone cannot
  establish that the Keystore can open the wallet.
- Keystore aliases/prefixes (`MonerujoRSA`, `walletKey-`, `walletSecret-`, prefs file
  `wallet`) are compatibility contracts.

### Preferences and profiles

- `util/Prefs.kt` keys and `NodeFields` values are persisted.
- `PREFS_TRANSPORT_MODE`, `PREFS_TRANSPORT_HOST`, `PREFS_TRANSPORT_PORT`,
  `PREFS_TRANSPORT_NETWORK`, `PREFS_NODE_AUTO_SELECT`, and `PREFS_NODE_PREFER_TRUSTED`
  are the MAIN multitransport policy. `TransportConfig.load` migrates the legacy
  `WALLET_USE_TOR`/`WALLET_PROXY`/`WALLET_PROXY_PORT` trio; `save` keeps those legacy
  MAIN keys coherent for older readers. DECOY uses separate `decoyNetworkTransport*`,
  `decoyNetworkNode*` keys and defaults to embedded Tor; it never reads or writes MAIN's
  legacy proxy keys. Active RPC node keys are profile-scoped via `nodePreferenceKey`
  (MAIN keeps legacy `host`/`rpcPort`/etc.; DECOY uses `decoyHost`/`decoyRpcPort`/etc.).
  The saved node catalog remains shared.
- `PREFS_LWS_ENABLED`, `PREFS_LWS_HOST`, `PREFS_LWS_PORT`, and `PREFS_LWS_TLS` are the
  LWS configuration. `lwsTls` defaults to `false` for older installs; a clearnet LWS
  without TLS is rejected outside system VPN loopback. Require a new TLS confirmation. `.onion`/`.i2p`
  endpoints keep `http://` and rely on their transport.
- Legacy `lws*` keys belong to MAIN only. DECOY uses `decoyLwsEnabled`,
  `decoyLwsHost`, `decoyLwsPort`, and `decoyLwsTls`, defaulting to disabled and an
  empty host. Never copy MAIN endpoint consent into DECOY. `LwsConfig` reads/writes
  the active profile; `removeProfile` removes only that profile's LWS keys.
- Main uses `PREFS_PIN_HASH`, `PREFS_PASSPHRASE_HASH`, `RESTORE_HEIGHT`; decoy uses
  `PREFS_DURESS_PIN_HASH`, `PREFS_DECOY_PASSPHRASE_HASH`,
  `PREFS_DECOY_CONFIGURED`, and its own restore height.
- A restored or partially written preference value can have the wrong primitive type.
  `util/Prefs.kt` safe readers treat it as absent for display/launch state. Security
  loaders must still fail closed: `LwsConfig.load` returns disabled with a blank host,
  `TransportConfig.load` blocks the route, credential hashes cannot match and
  corrupt PIN throttle values keep the gate locked. Check each wrong-typed
  stealth or auto-lock preference independently. It must read as enabled
  while preserving a valid value for the other setting. Profile removal clears both modern `walletSecret-` and legacy
  `walletKey-`/wallet preference references.
- `WalletSession.profile` is deliberately not persisted.

### Monero and toolchain

- Monero submodule gitlink and patch series are pinned together.
- Dependency versions and hashes in `external-libs/build.sh` move together.
- Kotlin plugin version in root `build.gradle.kts` must match
  `gradle/libs.versions.toml`.
- Gradle wrapper distribution and SHA-256 are pinned.

## Procedure

1. **Define the old and new states.** What data/format/API exists now, what will exist
   after, and which versions must still work?
2. **Freeze a fixture.** Capture a representative old artifact (backup bytes, PIN
   value, prefs layout, submodule/patch state) and keep it in a test resource or
   documented vector. Never use real user secrets.
3. **Write the read path first.** Prove the old fixture opens/parses/restores before
   changing the writer.
4. **Implement the migration.** Prefer a one-way, idempotent upgrade with an explicit
   version marker. Keep a rollback for failures that can strand a wallet.
5. **Handle failure.** Interrupted migration, missing key, wrong credential, truncated
   file, wrong network, and concurrent write.
6. **Verify both directions.** Old -> new and new -> current. For backups, verify
   decrypt + extract + open. For PIN, verify legacy and new. For Monero, verify the
   native CI build and patch markers.
7. **Update docs.** Record the format, version, migration trigger, and removal
   condition.
8. **CI evidence.** JVM tests for pure formats; native CI for Monero; device CI for
   app-level migration.

## Static checks

```sh
grep -rn "ANONBAK2\|Salted__\|BACKUP_VERSION\|V2_ITERATIONS" app/src/main/java/dev/uhden
grep -rn "premigrate\|recoverInterruptedMigration\|setPassword" app/src/main/java/dev/uhden
grep -rn "PREFS_\|RESTORE_HEIGHT" app/src/main/java/dev/uhden/util/Prefs.kt
grep -nE "MONERO|LWS|monero-project/monero" external-libs/build.sh docs/architecture/dependencies.md
git ls-tree HEAD external-libs/monero
git -C external-libs/monero status --short
ls external-libs/patches
```

## Completion criteria

- [ ] Old fixture still works.
- [ ] New format is written with the current parameters.
- [ ] Migration is idempotent and failure-safe.
- [ ] Rollback or recovery path exists.
- [ ] No fund/history/seed access is lost.
- [ ] Versions, hashes, and pins agree.
- [ ] Documentation updated.
- [ ] CI evidence defined; static review not presented as migration proof.

## Archive and native upgrade pitfalls

During backup compatibility review, verify both the complete four-file flat layout and rejection before materializing an oversized ZIP directory. Decompressed byte limits alone do not bound entry allocation.

For v4 validate pinKeyedCopy after authenticated extraction. Preserve v1–v3 credential selection for payloads without that field. Never downgrade a v4 file for older readers.

Compare the LWS server's nested Monero revision against the app gitlink
without pulling a second wallet engine. Review changes in both directions
of the wire contract and preserve existing cache indices, imported images
and frozen outputs. The upstream reader skips
unknown fields. Reject duplicate mapped fields and missing required fields.
Review any extension that changes the meaning of an existing value with the
[native LWS procedure](../monero-lws/SKILL.md).

## Maintenance & Continuous Learning

For each reader and writer, record the oldest supported fixture, failure
behavior and rollback boundary. Recheck both native source pins when updating
wallet2.

Review the [recovery paths and legacy readers](../../../docs/user/backups.md)
and apply the [documentation procedure](../documentation/SKILL.md).
