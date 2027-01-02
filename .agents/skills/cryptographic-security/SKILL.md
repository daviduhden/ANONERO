---
name: cryptographic-security
description: "Use for PIN verification, Android Keystore wrapping, wallet migration, authenticated backup compatibility, secret custody, randomness and recovery. Never design custom cryptography."
---

# Cryptographic and secret-handling security

## When to use

Use this procedure for credentials, secret generation, serialization,
access, erasure, backup encryption and archive validation. For APK
signing, pair it with the [release procedure](../releases/SKILL.md).
Keep wallet secrets and production signing keys separate.

## Read first

Read the [root](../../../AGENTS.md) and [app](../../../app/AGENTS.md)
instructions, [wallet safeguards](../../wallet-safety.md) and
[threat model](../../../docs/security/threat-model.md). Follow the
affected path in [the Kotlin source tree](../../../app/src/main/java/dev/uhden/).

- For PIN changes, inspect `util/PinHash.kt`, `util/PinThrottle.kt`,
  `util/CrazyPassEncoder.kt` and `services/AnonWalletHandler.kt`.
- For wallet secrets, inspect `util/WalletKey.kt`,
  `util/KeyStoreHelper.kt` and `util/WalletProfiles.kt`.
- For backups, start with `model/Backup.kt`, then trace `EncryptUtil.kt`,
  `BackupPassword.kt`, `BackupHelper.kt`, `BackupArchive.kt` and
  `BackupNodePolicy.kt` in `util/backup/`. Check both
  `ui/home/settings/ExportBackUp.kt` and `ui/onboard/restore/RestorePreview.kt`.
  Follow provisioning through `ui/onboard/OnboardViewModel.kt`.

## Procedure

1. Identify the secret, owner, attacker, linkability and consequences
   of disclosure, substitution or losing access. Record compatibility,
   failure handling, rollback and required evidence before editing.
2. Follow the input through derivation, storage, use and disposal.
   Include process, provider, log, diagnostic, preview and UI boundaries.
   Keep private data out of logs, errors, toasts and fixtures.
3. Compare parameters, aliases and formats against the accepted
   readers. Use the existing JCA, Android Keystore and Bouncy Castle
   implementations. Never invent a cipher, encoding, padding scheme,
   key derivation function or authentication protocol.
4. Preserve established work factors and key sizes. Use `SecureRandom`
   or Keystore generation for secrets, salts and IVs. Never substitute
   a timestamp, counter or ordinary random number generator.
5. Check interruption before and after each write. Follow the
   [migration procedure](../compatibility-migrations/SKILL.md) before
   any format or parameter change. Never fall back to plaintext or a
   weaker credential on failure.

## Invariants

### PIN and wallet credentials

- For new PIN verifiers, preserve the
  [derivation parameters](../../../docs/security/threat-model.md#pin-keystore-and-migration)
  and compare the final bytes with `constantTimeEquals`. Preserve
  bounded legacy iteration counts. Do not infer constant work for the
  whole unlock path. Reject oversized legacy inputs before the reversible
  encoder can throw. Migrate legacy values only after authentication.
- Commit the attempt before verification. Corrupt throttle state or a
  failed attempt write must keep the gate closed. A failed reset after
  authentication must not interrupt a wallet that has already opened.
- Bind verification to the wallet instance, profile and stored gate
  through background unlock, signing and credential changes. Serialize
  changes with provisioning. Reject stale proofs after gate changes.
- A bound wallet uses 32 random bytes encoded as Base64 without
  line breaks for the wallet2 password. Android Keystore wraps it with a
  per-wallet AES-256-GCM key, 12-byte IV and 128-bit tag. Preserve
  preferences file `wallet` and prefix `walletSecret-`. Never export,
  log or persist the password in plaintext. Code running as the app
  can request unwrapping. Keep the PIN check in the caller.
- Prefer StrongBox. Only `StrongBoxUnavailableException` permits the
  existing platform fallback. Check that no partial alias remains
  before retrying. Other provider or cleanup failures stop creation.
- Keep the `MonerujoRSA` alias, `SHA256withRSA` and native `slowHash`
  variant policy. Serialize key creation. Request 3072-bit signing-only
  RSA for new keys and keep all existing keys unchanged. Test that the
  verifier survives repeated initialization with an isolated test alias.
- Read historical `walletKey-` passwords only from private preferences.
  Bound Base64 before decoding and require one block matching the
  stored key. Keep this compatibility reader separate from AES-GCM
  wallet secrets. Never write new RSA-encrypted passwords or generate
  replacement keys during reads.
- Use type-safe reads. Distinguish wrapped-secret `ABSENT`, `PRESENT` and `CORRUPT`
  (empty, wrong type, malformed or too short). Only absence may restore
  legacy snapshots or select the PIN path; corrupt fails closed, keeps
  recovery files and rejects misleading backup classification. Check
  deletion of both legacy and modern references and Keystore aliases
  on authorized profile removal.

### Backup format and credential selection

Read the envelope and the inner version independently. Reject version
zero, unknown versions and inconsistent metadata. Preserve the readers
and write only version 4. The [user guide](../../../docs/user/backups.md#identify-the-credentials)
describes the credentials to retain.

- Check [credential dispatch](../../../docs/security/threat-model.md#archive-authentication-and-credentials)
  separately from PIN prompts. For versions 1–3, try the seed
  passphrase first. Before a PIN retry, confirm that any returned
  wallet closed. Configuration failure must stop the sequence.
- Preserve the legacy CBC reader's 11,000 iterations, salt layout and
  provider padding checks across file and string readers. Limit legacy
  Base64 text to 2,097,152 characters before decoding. Both file formats
  must finish `Cipher.doFinal` and close private staging before a
  same-directory atomic move. Keep a previous destination on failure.
  Successful padding cannot authenticate version 1. Never create new
  CBC backups.
- Preserve PBKDF2-HMAC-SHA256 at 600,000 iterations, 16-byte salt
  and AES-256-GCM with a 12-byte IV and 128-bit tag for `ANONBAK2`.
  Require successful authentication through cipher finalization before
  handing staged plaintext to a parser.
- In version 4, require `pinKeyedCopy`. A PIN-keyed copy also requires
  an encrypted seed-passphrase verifier. A seed-keyed copy must omit
  it. Never replace the seed verifier with the archive password or
  retry with a PIN after a seed-keyed version 4 failure.

### Export and restore boundaries

Reject NERO and DECOY before accessing MAIN export scratch. Pause
refresh for the copy. Track auxiliary wallets until confirmed native
close. False or throwing close preserves files, credentials and
ownership. A non-OK native handle can still own the files.

Check both export and restore against the reader's limits. Allow only
the four expected flat names, with 1 MiB for `anon.json`, 256 MiB per
wallet file and 512 MiB total. Check the encrypted input limit of
512 MiB plus 64 KiB and decrypted ZIP limit of 512 MiB plus 1 MiB
separately.
Count actual bytes. Reject stalled reads, truncation, unexpected
growth and symbolic links. Exercise each exact boundary and one byte
over it. A successful export alone cannot establish recoverability.

Use a fresh private child of `cache/tmp_backup` for preview input and
decrypted ZIP. Remove that child before showing preview metadata.
Keep the extracted files in private `tmp_extract` only for their
owner. Preserve startup cleanup and FileProvider exclusions. Never
reuse retained export wallet files as restore scratch.

Bind a picker result to one prepared artifact and unlocked owner.
Reject repeated callbacks and changed wallet, account or profile.
Separate preparation from completed external writing. Check errors
through stream close and retain earlier recovery copies. A provider
can keep a partial file even after cancellation.

## Interrupted restore and key protection

1. Check the empty target, preview owner, network, credentials and
   metadata before installation. A backup cannot confer permission
   to contact a node or disclose a view key. Check that the restored
   profile's prior endpoint consent is cleared before installing files.
2. Reserve fresh final names. On copy failure, roll back only files
   acquired in this attempt. Preserve the originals. Do not retry
   legacy credentials until the preceding wallet has closed.
3. Commit the restore height, passphrase verifier and PIN gate together.
   On failed rekey, store only after wallet2 confirms restoration of
   the original credential. Verify identity and watch-only status.
   Check failures after binding independently from optional catalog
   writes.
4. Never activate a node from backup metadata. If importing candidates,
   validate the host and port, apply the current TLS policy and discard
   credentials, trust labels and names. Skip shared catalog writes when
   decoy ownership exists or cannot be excluded. Verify MAIN and DECOY
   independently.
5. For device-key migration, retain PIN-encrypted files and
   `.premigrate` recovery snapshots until authenticated recovery.
   A stored ciphertext cannot establish that its key is usable. Let
   the next authenticated open own migration and rollback.

## Production signing keys

Follow [signing and key custody](../../../docs/android-release-signing.md#key-custody).
Verify continuity against independently trusted published certificates
before provisioning. Keep the two PKCS#12 stores in separate protected
environments. Base64 provides encoding only. Keep passwords out of
process arguments, plaintext files and diagnostic output.

## Static checks

Inspect source matches in context. Do not print live credentials or
device data.

```sh
rg -n 'Random[(]|Math[.]random|nextInt|currentTimeMillis' app/src/main/java/dev/uhden/util
rg -n 'AES/CBC|AES/ECB|MD5|SHA-1|DES|RC4' app/src/main/java
rg -n 'PBEKeySpec|PBKDF2|ITERATIONS|TAG_BITS|SALT_BYTES' app/src/main/java/dev/uhden/util
rg -n 'Log[.]|Timber|getSecretViewKey|getSecretSpendKey|getSeed' app/src/main/java
```

## Completion criteria

Use synthetic fixtures in authorized CI. Cover wrong PINs, malformed
preferences, existing and invalidated aliases, interrupted generation,
missing hardware, locked devices, legacy opens and migration rollback.
Exercise versions 1 through 4, both version 4 copy types, bad tags,
truncated ciphertext, mismatched versions, stalled providers, failed
close and interrupted installation.

Distinguish static checks from CI and physical device evidence. State
the remaining risks. Array clearing is best effort. Never claim secure
erasure from the JVM, native heap, flash or Keystore, atomic scratch
credential transitions, side-channel resistance or cryptographic
correctness from source review.

## Maintenance & Continuous Learning

Review recovery alongside the successful operation. Record which
files and aliases survive interruption without retaining credentials
or diagnostic payloads. Compare the guide for the published version
with the actual readers and flag differences in development. Apply
the [documentation procedure](../documentation/SKILL.md).
