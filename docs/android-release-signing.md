# Verify an Android release

To [install or update](user/getting-started.md), use the public checks
below. You do not need a wallet, PIN, recovery words or signing keys.
The [maintainer section](#release-maintainers) covers
[key custody](#key-custody), [recovery](#recover-a-signing-key) and
[distribution](build-and-release.md#verify-and-publish-the-same-draft).

## Check the signer before installing

Compare the certificate with an independently trusted fingerprint.
For example, use the record you retained when verifying an earlier
release of the same app. An attacker who replaces a download could
also replace the accompanying checksums.

| App | Production package | Signing certificate SHA-256 |
| --- | --- | --- |
| ANON | `dev.uhden.anon` | `fef0f95389f16772a0e51d6b0fd5be3d376c63a5add0d5034f8d05ee956d7877` |
| NERO | `dev.uhden.nero` | `913287af46665e23a5e980e040b44a7b1621bfba1db9c604862e0eb2f9c0fa53` |

Download the APK and `SHA256SUMS` from the same
[release](https://github.com/daviduhden/ANONERO/releases).
In a Linux terminal, put the Android SDK Build Tools, including
[`apksigner`](https://developer.android.com/tools/apksigner), on your
path. Open the download directory and replace the filename with the
exact one you selected. Stop if any command fails.

```sh
apk=ANON-2.5.0.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

1. Match the digest from `sha256sum` to the line for that exact file
   in `SHA256SUMS`. It identifies the downloaded bytes.
2. Require successful signature verification and one signer. Find the
   **certificate SHA-256 digest** in the `apksigner` output. Compare
   it with the correct app above and your independent record. The
   public key digest and APK digest are different values.
3. Check the package, version name, version code and architectures in
   the `aapt2` output. The example is ANON, package `dev.uhden.anon`,
   version `2.5.0`, code `13`. Its universal APK includes `arm64-v8a`
   and `armeabi-v7a`. Check [release history](reference/release-history.md)
   when verifying an earlier version.

If any check fails, stop. Keep the existing installation and its data.
[Report a suspected tampered package privately](../.github/SECURITY.md).

### Older installations

The historical [ANON](https://appteka.store/app/74cr307271) and
[NERO](https://appteka.store/app/18ar307272) listings identify packages
`io.anonero.anon` and `io.anonero.nero`. Their mirrored 1.0.1 APKs used
v2 signatures with the shared certificate
`234063d78bcb125b864c7e7a61374c8e0731a5aebd9265e84b73b65fdaa1c044`.
These references are for identification only. The newer package names
use separate storage and Android Keystore entries.
[Verify wallet recovery](user/getting-started.md#update-an-existing-installation)
before removing an old installation.

## Release maintainers

Follow [release preparation](build-and-release.md#prepare-a-release) and
review the [protected environments](development/github-security.md#review-release-environments)
before using either key. A compromised contributor, dependency, runner
or administrator could replace release inputs. Review the full change
on `main` and the exact commit authorized for signing. The process
depends on the owner account, runner, SDK and reviewed binaries.

The [Release workflow](../.github/workflows/release.yml) checks the
annotated tag's target against the dispatched commit. Verify any
required cryptographic tag signature separately. Successful
instrumentation in that same run is required for both signing jobs.

1. Gradle builds unsigned APKs without signing credentials. Each
   signing job downloads only its own app's unsigned files. It runs
   without a source checkout or repository token permissions.
2. Before the step that receives secrets, the job compares its public
   environment fingerprint with the reviewed workflow pin. The
   [regression check](../scripts/tests/test_sync_release_jobs.py)
   compares the workflow pins with the table above. Only the signing
   job checks the actual keystore certificate.
3. Each job verifies the signed package, version, minimum and target
   SDKs, debug status, native libraries and signer. To check both v2
   and v3, the job runs `apksigner verify` with `--min-sdk-version 24`.
   That verification option leaves the installation minimum at API 29.
4. Require distinct certificates and public keys for ANON and NERO.
   Stop on a mismatch. Preserve the original keys, tags and evidence.
   Never replace a pin to accept an unexpected signer.

The `publish` option can stage a private draft. Public distribution
requires separate owner authorization for the
[verified draft](build-and-release.md#verify-and-publish-the-same-draft).
Compare the signed inventory and run [update checks](#update-checks)
first. Correct a published build with a new tag and higher code.

## Key custody

| Environment | Required secrets | Public certificate variable |
| --- | --- | --- |
| `android-anon-release` | `ANON_KEYSTORE_BASE64`, `ANON_KEYSTORE_PASSWORD` | `ANON_CERT_SHA256` |
| `android-nero-release` | `NERO_KEYSTORE_BASE64`, `NERO_KEYSTORE_PASSWORD` | `NERO_CERT_SHA256` |

Keep signing credentials out of the `release` environment. It controls
private draft staging only. Inspect secret names only. Base64 encodes
the keystore and provides no additional confidentiality.

Under `~/.local/share/android-signing/anonero/`, each flavor has a
PKCS#12 store (`<flavor>-release.p12`), a public certificate
(`<flavor>-release.pem`) and an encrypted backup
(`<flavor>-release.p12.gpg`). Keep encrypted backups and trusted
fingerprints offline. Store passwords separately and practice
recovery. Losing a key can prevent future updates.

**If an existing store is missing, [recover it](#recover-a-signing-key)
before provisioning.** Both apps have published signing identities.
Never generate a replacement to resolve a missing key or failed job.

Only the owner may authorize provisioning. The interactive Linux
[provisioning script](../scripts/provision-android-signing.sh) can
create stores and register missing secrets. It removes stale local
scratch directories, checks all three environment policies, validates
the local certificates and compares the decrypted backups with the
stores. It reuses existing stores and rejects existing signing
environment secrets without a recorded fingerprint. Registration
checks secret names and the public fingerprint. It cannot establish
that an existing remote secret holds the right bytes.

The script requires different passwords of at least 24 characters
for the two stores. Keep each encrypted backup's passphrase separate.
The script uses aliases `anon` and `nero` and the store password for
each private key. Signing also supports optional `ANON_KEY_ALIAS` and
`NERO_KEY_ALIAS` variables and `ANON_KEY_PASSWORD` and
`NERO_KEY_PASSWORD` secrets for externally created stores. The script
does not create those overrides. Use the actual alias in recovery and
registration commands.

## Recover a signing key

Use a private Linux session on a trusted machine with local storage
outside synchronized folders. Decrypt into a fresh directory, never
over a working store. In Bash, substitute the offline backup path and
enter credentials only at the prompts.

```bash
(
  set -euo pipefail
  umask 077
  recovery="$(mktemp -d "$HOME/anonero-restore.XXXXXXXX")"
  printf 'Recovery directory: %s\n' "$recovery"
  gpg --output "$recovery/anon-release.p12" --decrypt /path/to/backup/anon-release.p12.gpg
  keytool -list -keystore "$recovery/anon-release.p12" -alias anon
  keytool -exportcert -keystore "$recovery/anon-release.p12" -alias anon | sha256sum
)
```

Require successful decryption and export. Check that the alias is a
private key entry and compare the certificate digest with the trusted
record. Repeat with the NERO filename and alias `nero`. Restore only a
missing store with permissions `0600`. Preserve the original alias and
PKCS#12 password. Dispose of temporary decrypted copies securely even
if verification fails. Verify identity before restoring CI credentials.

## Android Developer Console

For external distribution, follow the
[official console guide](https://developer.android.com/developer-verification/guides/android-developer-console).
Use a full distribution account, complete identity verification, and register
each production package separately under **Packages** with its verified
fingerprint. Confirm both registrations. Registration associates the publisher
with the app. APK distribution remains independent.

Follow the [package registration instructions](https://support.google.com/android-developer-console/answer/16640821?hl=en)
for the current ownership challenge. Obtain separate owner approval
to sign and submit a proof. Use a fresh private directory outside the
checkout. Stop if any command fails.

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

Choose a code greater than every distributed build. Check updates
from each version in the [release record](reference/release-history.md)
and any matching signed [prerelease builds](reference/release-history.md#historical-beta-evidence).
Compare each app with its own trusted certificate.

Test the universal APK and matching ARM split separately on disposable
installations. Confirm wallet access and profile settings after restart.
Include a physical 16 KiB device in the [device matrix](development/validation.md#device-matrix).
A matching version code, certificate or ZIP alignment alone cannot
establish upgrade compatibility.
