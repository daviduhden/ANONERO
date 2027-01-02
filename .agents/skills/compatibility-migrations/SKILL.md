---
name: compatibility-migrations
description: "Use when changing a persisted format, restoring older wallets, migrating credentials, upgrading Android tooling or updating the Monero gitlink and patch series."
---

# Compatibility and migrations

## When to use

Use this skill before changing a persisted format, preference key,
backup version, PIN path or Keystore migration. Also use it for an
upgrade to the Monero gitlink, patch series, NDK, SDK, AGP, Gradle
or Kotlin. Account for readers that predate the change.

## Scope note

The app's own Android sources are Kotlin. Keep C++ and JNI for the
native engine and adapter. Review data, wire, API, toolchain and
source compatibility separately.

## Read first

Start with the [root rules](../../../AGENTS.md) and
[wallet safeguards](../../wallet-safety.md). Then follow the applicable
path from the [user features](../../../docs/user/features.md) to the
[Kotlin tree](../../../app/src/main/java/dev/uhden/) or native inputs.

| Boundary | Files and procedure |
| --- | --- |
| Backup formats | `model/Backup.kt`, `util/backup/{EncryptUtil,BackupHelper,BackupArchive}.kt` and the [credential checks](../cryptographic-security/SKILL.md#backup-format-and-credential-selection) |
| App access and profiles | `util/{PinHash,KeyStoreHelper,WalletKey,WalletProfiles,Prefs}.kt` and `services/AnonWalletHandler.kt` |
| Saved services | `network/TransportModels.kt`, `util/PrivacySettings.kt` and the [profile and destination rules](../../../docs/architecture/network-transport.md#load-the-profile-and-destination) |
| Toolchain | [Declared inputs](../../../docs/architecture/dependencies.md#find-the-source-of-a-version), including `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `external-libs/build.sh` and `external-libs/patches/apply.sh` |

## Invariants

- Read old formats and write the current format. Do not silently drop a reader.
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

- Keep the independent package IDs and certificates of
  `dev.uhden.anon` and `dev.uhden.nero` stable. Check each update
  against its own [signing record](../../../docs/android-release-signing.md#check-the-signer-before-installing).
- Historical `io.anonero.*` builds have separate app data and Android Keystore
  storage from `dev.uhden.*` builds. Never require uninstalling a historical
  build to recover or verify wallet access in the new installation. The
  Kotlin and JNI namespace is `dev.uhden`.

### Backups

- Use the [version and credential matrix](../../../docs/security/threat-model.md#archive-authentication-and-credentials)
  and compare it with `EncryptUtil`, `BackupHelper` and the payload
  reader. Require the exact envelope before choosing any credential.
  Preserve the legacy read-only path. Never write unauthenticated backups.
  Version 1 requires a separate trust decision for each restoration.
  Match the staged object by identity, including when a second archive
  has equal metadata. User approval cannot authenticate the file.
- Keep version syntax separate from the supported-version check. Verify complete
  JSON strings and numbers in `BackupVersionTest`, including zero-only decimal
  suffixes and integer overflow, before changing credential selection.
- Preserve the exact flat allowlist in `BackupArchive`. A name matching
  a wallet prefix does not make an arbitrary sidecar valid. Build output
  paths from the local layout and create files exclusively. Check
  duplicate names, traversal, extra files, links and occupied staging.
  Verify the 1 MiB UTF-8 manifest limit at export, extraction and read
  time. Keep the 256 MiB wallet file limit independent. Compare the
  aggregate, compressed and encrypted limits in both directions. A
  valid ZIP does not prove a recoverable wallet.
- Check empty-target proof, identity and role before treating restore
  as successful. The development path must never activate a legacy node
  or revive prior LWS approval. Keep optional candidates untrusted,
  omit credentials and skip catalog import with a nonempty decoy
  target. Check later automatic selection independently.
- Do not change `BackupPayload`/`Backup`/`WalletBackup` fields without serializer
  defaults or a versioned migration.

### PIN and Keystore

- Preserve the `v2:<iterations>:<salt>:<hash>` reader in `PinHash`.
  Migrate reversible values only after a successful check. Cover
  failed migration writes and the next unlock.
- `PinThrottle` counts attempts before verification and uses the boot clock.
- Trace `WalletKey.migrationSnapshots` and `AnonWalletHandler` against
  [interrupted password migration](../../../docs/security/threat-model.md#interrupted-password-migration).
  Preserve both snapshots until the live credential is verified.
  Distinguish `ABSENT`, `PRESENT` and `CORRUPT`: only absence may restore
  legacy snapshots or use the PIN path; corrupt keeps live files and
  snapshots and blocks PIN-keyed backup classification. Cover keys-only
  and cache-only states as well as a failed file copy, unavailable
  Keystore, failed open and interrupted cleanup.
- Keystore aliases/prefixes (`MonerujoRSA`, `walletKey-`, `walletSecret-`, prefs file
  `wallet`) are compatibility contracts.

### Preferences and profiles

Treat preference names and types as a storage contract. Keep
`WalletSession.profile` in memory. Compare both profiles before and
after a failed write, migration, removal and process restart.

| Data | MAIN | DECOY |
| --- | --- | --- |
| Access | `PREFS_PIN_HASH`, `PREFS_PASSPHRASE_HASH`, `RESTORE_HEIGHT` | `PREFS_DURESS_PIN_HASH`, `PREFS_DECOY_PASSPHRASE_HASH`, `PREFS_DECOY_CONFIGURED` and a separate height |
| Transport | `PREFS_TRANSPORT_MODE`, `PREFS_TRANSPORT_HOST`, `PREFS_TRANSPORT_PORT`, `PREFS_TRANSPORT_NETWORK` | `decoyNetworkTransport*` |
| Selection | `PREFS_NODE_AUTO_SELECT`, `PREFS_NODE_PREFER_TRUSTED` | `decoyNetworkNode*` |
| Active RPC | Legacy names including `host` and `rpcPort` | Separate names including `decoyHost` and `decoyRpcPort` |
| LWS | `PREFS_LWS_ENABLED`, `PREFS_LWS_HOST`, `PREFS_LWS_PORT`, `PREFS_LWS_TLS` | `decoyLwsEnabled`, `decoyLwsHost`, `decoyLwsPort`, `decoyLwsTls` |

- Retain the old MAIN keys `WALLET_USE_TOR`, `WALLET_PROXY` and
  `WALLET_PROXY_PORT` for older readers. Verify migration eligibility
  and `TransportConfig.save` together. DECOY must never inherit or
  update them. Use `nodePreferenceKey` for each persisted `NodeFields`
  value. Check the shared catalog separately.
- A fresh DECOY starts with embedded Tor, LWS disabled and an empty
  LWS host. Never inherit consent. Check the
  [backend decision table](../../../docs/architecture/network-transport.md#light-wallet-server)
  at `LwsConfig.loadForSession`. An editor default in `LwsConfig.load`
  cannot repair missing TLS approval. Recheck the selected route,
  remote SOCKS5 and direct loopback rules. Distinguish a mode change
  from reapplying a changed endpoint.
- Check wrong types independently. A display fallback in `util/Prefs.kt`
  cannot authorize a session. Block malformed routes, reject malformed
  hashes and keep corrupt PIN throttles locked. A wrong-typed stealth
  or auto-lock flag must default to enabled without overwriting a
  valid sibling value.
- Check `removeProfile` for both modern `walletSecret-` and legacy
  `walletKey-` references. Clear only the target profile's service
  and credential settings. Confirm failures preserve recovery options.

### Monero and toolchain

- Monero submodule gitlink and patch series are pinned together.
- Dependency versions and hashes in `external-libs/build.sh` move together.
- Kotlin plugin version in root `build.gradle.kts` must match
  `gradle/libs.versions.toml`.
- Gradle wrapper distribution and SHA-256 are pinned.

### Paired native updates

Start from [the pinned pair and patch procedure](../../../docs/architecture/dependencies.md#paired-monero-and-lws-update).
Check the app's Monero gitlink and the monero-lws archive's pinned
commit, digest and provenance before proposing changes.
Check the local [patch inventory](../../../external-libs/patches/README.md)
and any downstream header assumptions. Coordinate with
[native JNI](../native-jni/SKILL.md), [wallet behavior](../monero-wallet/SKILL.md)
and [LWS](../monero-lws/SKILL.md). An empty submodule directory does
not attest to its checked-out commit. Record the superproject gitlink
separately. Never initialize or change a submodule during static work.

## Procedure

1. Describe the old state, new state, supported readers and rollback
   boundary. Include the version marker and removal criteria.
2. Keep a synthetic fixture for the relevant backup bytes, PIN
   record, preference layout or native revision. Never use real data.
3. Preserve the reader before changing the writer. Add regression
   cases for the oldest fixture and the current round trip.
4. Implement an idempotent migration with an explicit version marker.
   Retain a recovery path through interrupted writes and failed opens.
5. Check missing keys, wrong credentials, truncation, network mismatch
   and concurrent writes. Trace every early return and compensating
   action through close and restart.
6. Review both upgrade and rollback. For backups, include decryption,
   extraction and wallet open. For PINs, cover legacy and current
   records. For native changes, check the patch markers and both ABIs.
7. Update the format reference, trigger and recovery procedure. Identify
   the evidence needed in authorized CI. Match JVM cases to formats,
   native builds to source pins and device checks to app migrations.

## Static checks

```sh
grep -rn "ANONBAK2\|Salted__\|BACKUP_VERSION\|V2_ITERATIONS" app/src/main/java/dev/uhden
grep -rn "premigrate\|recoverInterruptedMigration\|setPassword" app/src/main/java/dev/uhden
grep -rn "PREFS_\|RESTORE_HEIGHT" app/src/main/java/dev/uhden/util/Prefs.kt
grep -nE "MONERO|LWS|monero-project/monero" external-libs/build.sh docs/architecture/dependencies.md
git ls-tree HEAD external-libs/monero
if test -e external-libs/monero/.git; then
    git -C external-libs/monero status --short
    git -C external-libs/monero rev-parse HEAD
fi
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
- [ ] CI evidence identified and unchecked behavior labeled.

## Archive and native upgrade pitfalls

Exercise the two mandatory archive members, both optional files and
the full four-file layout. Review the point when Android materializes
the ZIP directory. A later four-entry check and decompressed byte
limits cannot bound its initial allocation.

For version 4, validate `pinKeyedCopy` after authentication. Preserve
the legacy credential sequence when reading versions 1–3. Never
downgrade a version 4 file for older readers.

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
