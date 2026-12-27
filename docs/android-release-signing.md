# Verify an Android release

To install an APK, follow the checks below. They require only public data.
[Release maintainers](#release-maintainers) have separate procedures for
[key custody](#key-custody), [recovery](#recover-a-signing-key) and
[distribution](build-and-release.md#verify-and-publish-the-same-draft).

## Check the signer before installing

Compare the certificate against a copy of the fingerprint you trust independently.
A checksum downloaded alongside an APK detects file changes but cannot establish
who published it if the download account was compromised.

| App | Production package | Signing certificate SHA-256 |
| --- | --- | --- |
| ANON | `dev.uhden.anon` | `fef0f95389f16772a0e51d6b0fd5be3d376c63a5add0d5034f8d05ee956d7877` |
| NERO | `dev.uhden.nero` | `913287af46665e23a5e980e040b44a7b1621bfba1db9c604862e0eb2f9c0fa53` |

Download the APK and `SHA256SUMS` from the same
[release](https://github.com/daviduhden/ANONERO/releases). In the download
directory, run these commands with Android SDK Build Tools on your path.
Replace the example filename with the exact file you selected.

```sh
apk=ANON-2.4.0.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

1. Match the file digest to the line for that filename in `SHA256SUMS`.
2. Require successful signature verification. Compare the **signer certificate
   SHA-256 digest** with the correct row above. The APK digest is a different value.
3. Check the package name, version name, version code, and native architectures
   against the release. A universal APK contains both ARM architectures.

If any check fails, stop. Keep the existing installation and its data.
[Report a suspected tampered package privately](../.github/SECURITY.md).

### Older installations

The historical [ANON](https://appteka.store/app/74cr307271) and
[NERO](https://appteka.store/app/18ar307272) listings identify packages
`io.anonero.anon` and `io.anonero.nero`. Their mirrored 1.0.1 APKs used
v2 signatures with the shared certificate
`234063d78bcb125b864c7e7a61374c8e0731a5aebd9265e84b73b65fdaa1c044`.
These references are for identification only. The new package names use
separate storage and Android Keystore entries. [Verify wallet recovery](user/getting-started.md)
before removing an old installation.

## Release maintainers

Signing requires successful instrumentation in the same Release run.
The workflow's `publish` option requests a private draft. Public distribution
requires separate authorization and verification of that exact draft.

A contributor, compromised dependency, runner, or administrator could replace
release inputs. Review the entire change on `main`. Require the protected
version tag, checkout, workflow run and approved commit to resolve to
the same SHA. Keep [published tags](build-and-release.md#prepare-a-release) immutable.
Follow the [environment review procedure](development/github-security.md) for branch access.

Gradle runs with read-only repository access and no signing credentials.
Each protected signing job receives only its own key and validates the unsigned
input without checking out or running project code. This still requires trust
in the owner account, runner, SDK, and reviewed binaries. Public fingerprints
link releases to their publisher without identifying wallets or users.

The release workflow checks that the tag is annotated and points at the dispatched
`main` commit. It does not verify a cryptographic tag signature. If a signed tag is
required, verify its signature independently before authorizing distribution.

Require instrumentation, package and certificate checks, and verification of the
six versioned APKs and four byte-identical universal aliases (ten files total)
against the draft assets. Test installation
and upgrades for both packages. ZIP alignment alone cannot establish behavior
on a 16 KiB device. Stop on failure. Preserve the tag and keys, investigate the
draft, and use a new `v<SemVer>` tag and higher version code for a published
correction. Follow the [draft verification and publication procedure](build-and-release.md#verify-and-publish-the-same-draft)
before making the signed assets public.

Before exposing keystore secrets, the signing workflow compares the public
environment fingerprint with a second copy in the reviewed workflow for
each app. The CI regression checks both against the table above. A mismatch
requires custody review. Never replace a pin to make an unexpected signer
pass. Recheck the version, SDK floor and debug status on the signed bytes.

## Key custody

| Environment | Required secrets | Public certificate variable |
| --- | --- | --- |
| `android-anon-release` | `ANON_KEYSTORE_BASE64`, `ANON_KEYSTORE_PASSWORD` | `ANON_CERT_SHA256` |
| `android-nero-release` | `NERO_KEYSTORE_BASE64`, `NERO_KEYSTORE_PASSWORD` | `NERO_CERT_SHA256` |

Keep signing credentials out of the `release` environment. It controls
private draft staging only.

Only the owner may authorize provisioning. On Linux,
`bash scripts/provision-android-signing.sh` can create keystores and register
credentials. It prompts without echo, reuses existing stores, checks certificates
and backups, validates all three protected environments, removes stale local
scratch directories left by an interrupted run, and stops if existing environment
secrets lack a matching identity. The signing jobs accept optional
`ANON_KEY_PASSWORD`/`NERO_KEY_PASSWORD` secrets and `ANON_KEY_ALIAS`/`NERO_KEY_ALIAS`
variables. Provisioning does not create them and creates only `anon`/`nero` aliases.
If you configure a custom alias variable, use that alias in the recovery and
registration commands below. Without overrides, signing uses the flavor name as the
alias and the keystore password as the key password. Provisioned PKCS#12 stores use the store password as the key
password. Set a separate `*_KEY_PASSWORD` only for an externally created keystore.
Inspect secret names only. Never run provisioning as a substitute for recovery.

Under `~/.local/share/android-signing/anonero/`, each flavor has a PKCS#12
store (`<flavor>-release.p12`), a public certificate (`<flavor>-release.pem`),
and an encrypted backup (`<flavor>-release.p12.gpg`). Keep both encrypted
backups and trusted fingerprints offline. Store passwords separately and
practice recovery periodically. Losing a key can prevent future updates.

## Recover a signing key

Use a private Linux session. Decrypt into a fresh directory, never over a
working store. Run the following in Bash with the correct offline backup path.

```bash
(
  set -euo pipefail
  umask 077
  recovery="$(mktemp -d "$HOME/.local/share/android-signing/anonero/restore.XXXXXXXX")"
  printf 'Recovery directory: %s\n' "$recovery"
  gpg --output "$recovery/anon-release.p12" --decrypt /path/to/backup/anon-release.p12.gpg
  keytool -exportcert -keystore "$recovery/anon-release.p12" -alias anon | sha256sum
)
```

Require successful decryption and export, then compare the digest with the
trusted record. Repeat with the NERO filename and alias `nero`. Restore only
a missing store with permissions `0600`. Preserve the original alias and
PKCS#12 password. Securely dispose of temporary plaintext copies. Verify
the identity before restoring any CI credentials.

## Android Developer Console

For external distribution, follow the
[official console guide](https://developer.android.com/developer-verification/guides/android-developer-console).
Use a full distribution account, complete identity verification, and register
each production package separately under **Packages** with its verified
fingerprint. Confirm both registrations. Registration associates the publisher
with the app. APK distribution remains independent.

If the console requires proof of ownership, use a private directory outside
the checkout.

1. Copy the unsigned universal APK from the matching build job to
   `unsigned-proof.apk`. Save the exact challenge as
   `assets/adi-registration.properties`.
2. From the directory containing the copy and `assets/`, run
   `zip unsigned-proof.apk assets/adi-registration.properties`.
3. Align and sign the copy using the official SDK Build Tools. Select
   `anon` or `nero` as appropriate and enter passwords at the prompt.

   ```bash
   flavor=anon
   tools="$ANDROID_HOME/build-tools/37.0.0"
   store="$HOME/.local/share/android-signing/anonero/$flavor-release.p12"
   "$tools/zipalign" -P 16 4 unsigned-proof.apk aligned-proof.apk
   "$tools/apksigner" sign --ks "$store" --ks-key-alias "$flavor" \
     --v1-signing-enabled false --v2-signing-enabled true \
     --v3-signing-enabled true --v4-signing-enabled false \
     --out "$flavor-verification.apk" aligned-proof.apk
   "$tools/apksigner" verify --verbose --print-certs "$flavor-verification.apk"
   "$tools/aapt2" dump packagename "$flavor-verification.apk"
   ```

4. Check the package and signer fingerprint. Send only the verification APK
   to the console. Keep both the challenge and proof out of source control
   and Releases. Distribution APKs must never include the challenge file.

## Update checks

For the next release, verify a version code above 12. Test upgrades from
2.4.0 (code 12), 2.3.0 (11), 2.2.0 (10), 2.1.0 (9), 2.0.0 (8),
any matching signed candidate (7) and beta.2 (6). Compare each app
with its own published certificate.
Test the universal APK and the matching ARM split on separate disposable
installations. Confirm wallet access and profile settings after restart.
A version code alone cannot establish update compatibility.
