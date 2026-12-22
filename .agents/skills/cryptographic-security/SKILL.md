---
name: cryptographic-security
description: "Use when reviewing or changing ANONERO key handling, PIN verification, Android Keystore wrapping, backup encryption, secret serialization, randomness, or any cryptographic boundary. Do not use to invent new cryptographic algorithms."
---

# Cryptographic and secret-handling security

## When to use

- PIN hashing, throttling, or unlock verification.
- Android Keystore key creation, wrapping, loading, migration, or removal.
- Wallet secret generation and storage.
- Backup encryption/decryption and archive validation.
- Seed/passphrase/secret serialization or zeroization.
- Auditing custody and recovery for production APK signing keys alongside `github-actions`.
- Reviewing a change for secret leakage, weak parameters, or side channels.

Do not use to design a new cipher, KDF, or protocol. Use the platform and the formats
already in the repository.

## Read first

- `AGENTS.md`
- `app/src/main/java/dev/uhden/util/PinHash.kt`
- `app/src/main/java/dev/uhden/util/PinThrottle.kt`
- `app/src/main/java/dev/uhden/util/KeyStoreHelper.kt`
- `app/src/main/java/dev/uhden/util/WalletKey.kt`
- `app/src/main/java/dev/uhden/util/CrazyPassEncoder.kt`
- `app/src/main/java/dev/uhden/util/backup/EncryptUtil.kt`
- `app/src/main/java/dev/uhden/util/backup/BackupHelper.kt`
- `app/src/main/java/dev/uhden/util/backup/BackupArchive.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `app/src/main/java/dev/uhden/ui/onboard/OnboardViewModel.kt`

## Invariants

- **No custom cryptography.** Use `SecureRandom`, JCA, the Android Keystore, and the
  existing Bouncy Castle usage. Do not hand-roll a cipher, KDF, MAC, encoding, or
  padding scheme.
- **PIN gate:** PBKDF2-HMAC-SHA256, 16-byte random salt, 210,000 iterations, 256-bit
  derived key, constant-time comparison. Do not lower the work factor. Legacy
  reversible CrazyPass values must still verify and be replaced on successful unlock;
  an oversized runtime PIN must fail verification instead of throwing from the legacy
  encoder. Count the attempt with an explicit successful preferences commit before any
  PIN verification. A failed counter reset after authentication must not interrupt a
  wallet that has already opened.
- **Wallet secret:** 32 random bytes, Base64 without wrap, used as the wallet2
  password. It is wrapped by an Android Keystore AES-256-GCM key, StrongBox preferred,
  IV 12 bytes, tag 128 bits, prefs file `wallet`, prefix `walletSecret-`. It must not
  be exportable, logged, or written in plaintext.
- **Legacy RSA path:** alias `MonerujoRSA`, `SHA256withRSA`, and the native
  `slowHash` broken-variant policy are compatibility contracts. Do not “modernize”
  them without a migration and test vectors.
- **Backups:** new files use `ANONBAK2` + PBKDF2-HMAC-SHA256 at 600,000 iterations +
  AES-256-GCM (12-byte IV, 128-bit tag). Version 1 is legacy unauthenticated
  `Salted__` CBC (11,000 iterations); v2 PIN-keyed and v3 seed-passphrase-keyed
  payloads require the authenticated `ANONBAK2` envelope; v4 requires authentication,
  an independent archive password and an explicit copy credential. Reject version 0
  and any envelope/version mismatch. Do not write new backups with the legacy CBC
  format.
- **Randomness:** every salt, IV, and secret comes from `SecureRandom` or the Keystore.
  Never use `Random`, `Math.random`, timestamps, or counters as secrets.
- **Zeroization is best-effort.** Filling arrays is good hygiene, but do not claim it
  guarantees erasure from the JVM, native heap, Keystore, or flash.
- **No secret in logs/errors.** `Timber`, `android.util.Log`, exception messages, and
  UI toasts must not contain seed words, passphrases, PINs, wallet passwords, wrapped
  secrets, or node credentials.
- **Fail closed.** A missing key, failed unwrap, failed GCM tag, or failed migration
  must not fall through to a weaker credential or plaintext.

## Procedure

1. **Name the asset.** Identify what is being protected (seed, wallet password W, PIN,
   backup contents, node credentials) and where it lives at rest and in memory.
2. **Draw the data flow.** Input -> KDF/keystore -> storage -> use -> destruction.
   Note every place it crosses a process, file, log, or UI boundary.
3. **Check parameters against the existing contract.** Do not change iteration counts,
   key sizes, IV/tag sizes, aliases, prefixes, or formats without a migration plan.
4. **Check failure modes.** Wrong PIN, missing Keystore key, invalidated key, truncated
   ciphertext, tampered tag, interrupted migration, and rollback.
5. **Check compatibility.** Legacy PIN values, v1/v2 backups, `.premigrate` snapshots,
   and existing wrapped secrets must still work.
6. **Add test vectors for pure logic.** Hash format, legacy verification, v1/v2 backup
   round-trip, archive validation. Tests run only in CI.
7. **Update documentation.** Record any new format, parameter, or limitation.
8. **State the limits.** Static review cannot prove side-channel resistance or
   cryptographic correctness.

## Static checks

```sh
grep -rn "Random(\|Math.random\|nextInt\|currentTimeMillis" app/src/main/java/dev/uhden/util
grep -rn "AES/CBC\|AES/ECB\|MD5\|SHA-1\|DES\|RC4" app/src/main/java
grep -rn "PBEKeySpec\|PBKDF2\|ITERATIONS\|TAG_BITS\|SALT_BYTES" app/src/main/java/dev/uhden/util
grep -rn "Log\.\|Timber" app/src/main/java/dev/uhden/util | grep -i "key\|pass\|seed\|secret\|pin"
grep -rn "getSecretViewKey\|getSecretSpendKey\|getSeed" app/src/main/java
```

Review every hit for whether the value is a secret, a public identifier, or a test
fixture.

## Completion criteria

- [ ] No new cryptographic primitive or custom encoding.
- [ ] Parameters and formats match the documented contract.
- [ ] Randomness is cryptographically secure.
- [ ] Failure is fail-closed and compatibility is preserved.
- [ ] No secret in logs, errors, UI, or plaintext storage.
- [ ] Migration/rollback path is defined.
- [ ] Tests/vectors are in CI, not run locally.
- [ ] Remaining side-channel/runtime risk is stated, not hand-waved.


Auxiliary backup/decoy lifecycle must not discard a native wallet or delete its recovery
files/Keystore wrapping after false/throwing close. Use retained ownership and confirmed
closure before success; no KDF/backup-format change is implied. Backup export rejects NERO
and DECOY before inspecting MAIN scratch state. Retained scratch password transitions are
not independently proven atomic; do not claim stronger at-rest/zeroization guarantees.

Restore preview stages its encrypted input and plaintext ZIP in a fresh child of
`cache/tmp_backup`. Remove the child before exposing preview metadata. The startup purge
remains necessary after a crash. Keep the archive outside FileProvider paths, and never
reuse retained export wallet files as restore scratch. For legacy credential retries, a
non-OK native handle still owns its backing wallet. Stop on false or throwing close and
preserve the wallet's files and credentials.

## Production signing keys

The release runbook defines certificate pinning, two independent PKCS#12 stores,
GnuPG recovery verification, and per-app GitHub Environments. Base64 is only the
encoding used to stream a PKCS#12 store to GitHub. Never expose passwords via
process arguments or plaintext files. Before provisioning, verify identity
continuity against previously distributed APKs, including independent channels.

## Maintenance & Continuous Learning

When this subsystem changes, reconcile this procedure with the implementation and
record reusable constraints, root causes and remaining verification limits. Check the
closest AGENTS.md and the skills index for stale guidance. Run the read-only
`python3 scripts/validate-agent-knowledge.py --scope worktree` before review; inspect
AK004 warnings for relevance and run regression tests only in authorized CI.

An interrupted restore can leave wallet files before the Keystore and PIN gate
are ready. Reserve fresh final filenames, roll back only files acquired by this
attempt on copy failure, and publish the restore height and passphrase verifier
in the same checked preference commit as the PIN gate. On a failed re-key, store
only after wallet2 confirms it restored the original credential. Keep native
status text out of exceptions and migration logs.

Keep a PIN verification scoped to its captured wallet instance, profile and stored
gate. Carry that proof into background unlock, signing and credential changes.
Serialize gate writes with provisioning and reject work after the gate changes.
Upgrade a legacy gate only after the matching PIN authenticates that profile.
Settings must leave PIN-encrypted files intact if device-key migration is still
incomplete. The next authenticated open owns migration and its rollback.

Cross-check legacy string and file readers for the same envelope marker, salt
layout and complete provider padding validation. CBC padding can detect some
malformed data but cannot authenticate a backup. For GCM, verify the input is
consumed through cipher finalization before handing staged plaintext to a parser.

For v4, check the archive password never replaces the seed verifier. The copy credential is explicit, and the PIN-only case also requires its encrypted seed verifier.

Only StrongBoxUnavailableException permits the existing platform key fallback.
Verify that a partial alias is absent before retrying. Other provider errors
and cleanup failures must stop creation. Test an existing alias, interrupted
generation, missing hardware and locked devices without logging exceptions.

Wrapped-secret and legacy `walletKey-` preferences must use type-safe reads:
wrong types mean absent/failed credential, never a crash or usable secret.
Profile removal deletes both modern and legacy wallet-key references and
Keystore aliases with checked commits. A corrupt PIN throttle record keeps the
gate locked instead of resetting attempts to zero.
