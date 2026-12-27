# Anonymity, privacy, and security model

ANONERO aims to limit who can connect your identity to wallet activity.
Embedded Tor is the default route. A full node lets the wallet scan
locally. A light wallet server (LWS) receives your private view key
with your consent and can recognize incoming payments even over Tor.
Changing routes cannot take that key back.

This model describes the current source. [Version 2.4.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.4.0)
was published on December 26, 2026. See the [change history](../../CHANGELOG.md)
for later changes that may be absent from an installed APK.

A private transaction can still be linked to an exchange account, a payment
request or a particular time. Someone controlling your unlocked device can
observe secrets before encryption. No configuration guarantees anonymity
or fund safety. For terminology, see [wallet and privacy terms](../reference/terminology.md).

## Threat model

| Observer or failure | What is at risk | Controls and remaining limits |
| --- | --- | --- |
| Node operator or network observer | IP address, destinations, DNS, timing, volume and broadcast activity | [Transport policy](#network-anonymity-and-remote-services) limits routes. An operator can record requests or misreport chain state. Timing can link sessions. |
| Light wallet operator | View key, incoming activity, fee and decoy queries | [Endpoint consent](#native-lws-trust-and-recovery) limits disclosure. The operator can retain the key and omit transfers. |
| Counterparty or malicious payment request | Recipient, amount, account linkage and change | [Payment review](#transaction-construction-review-and-signing) binds the session and reviewed object. It still relies on wallet2 and the user checking the intended recipient. |
| Someone with a device or copied app files | Unlock credentials, node passwords, wallet files and local metadata | [Keystore and PIN](#pin-keystore-and-migration) protect different secrets. Android file isolation alone protects saved node credentials. |
| Someone with an exported backup | Keys, labels, node details and activity history | [Backup encryption](#backups) depends on password strength. The oldest format lacks authentication. |
| Nearby observer, malicious app or privileged service | Screens, clipboard, notifications and logs | [Local controls](#local-anonymity-stealth-decoy-and-duress) reduce exposure. Cameras, accessibility access, coercion and operating system compromise remain risks. |
| Compromised dependency, runner, repository writer or signer | Executable code and update identity | [Build and release controls](#software-integrity-and-verification-limits) check provenance and identity. They cannot rule out compromised inputs or administrators. |

Android enforces sandbox and permission boundaries. Keystore hardware
support varies by device. A compromised process may use a wrapping key
without extracting it. The wallet2 library controls key derivation, native wallet files,
transaction construction and signing. The Android app controls profile
selection, access to the UI, endpoint approval and the displayed review.
Keep offline recovery material separate from both the device and backups.

## Wallet creation and restore

`OnboardViewModel` writes credentials and the Keystore secret before creating the wallet
file. Cleanup after a failed creation targets only the incomplete MAIN profile
and must preserve files still in use. MAIN creation rejects the following inputs.

- A PIN that matches the configured duress PIN.
- A passphrase that matches the decoy passphrase.
- An existing MAIN wallet file or credential set (`RestoreTarget.requireEmpty`).

Seed restore accepts 16-word Polyseed and 25-word legacy mnemonics. The seed and passphrase
are passed to wallet2. The app does not reimplement mnemonic or key derivation. View-only
creation uses `WalletManager.createWalletWithKeys`, honors the payload restore height, and
the NERO build has no spend path. Key and backup restores reject invalid
restore heights before proceeding.

## PIN, Keystore, and migration

- `WalletKey.newSecret()` creates 32 random bytes (Base64 text) as the wallet2 password.
- `KeyStoreHelper` wraps it with an AES-256-GCM Keystore key, preferring StrongBox and
  falling back to a platform key only after explicit StrongBox unavailability
  and cleanup. Other provider errors must never replace a wrapping key.
  The stored value encodes `IV || ciphertext || tag` in Base64.
- `PinHash` stores `v2:<iterations>:<salt>:<hash>` using PBKDF2-HMAC-SHA256 at 210,000
  iterations, a 16-byte salt, and a 256-bit key. Comparison is constant-time.
- Legacy reversible PIN values still verify and are replaced on the next successful unlock.
- The lock screen requires a successful commit of the attempt count before checking the
  PIN. Failed storage denies the current attempt. A wrong-typed throttle record is
  treated as locked until repaired rather than resetting the attempt count.
  The legacy CrAzYpass path uses `KeyStoreHelper.getCrazyPass` and the native `slowHash` with
  its ARM32 broken-variant compatibility rule. It is not a new key-derivation design.
- `PinThrottle` counts an attempt before checking it, uses the boot clock, and increases the
  wait after five attempts up to five minutes.
- `AnonWalletHandler.migrateToKeystore` snapshots `.keys` and the cache to `.premigrate`,
  re-keys the live wallet, wraps the new secret, and rolls back on failure.
  Recovery runs under a closed-path guard after PIN verification and before MAIN opens. It
  retains legacy snapshots through copy failures or any failed migration. Even a
  successful in-memory rollback to the legacy PIN refuses that unlock and retries on a
  later open. A wrapped-secret preference alone cannot retire the fallback. Cleanup
  requires a successful verified migration. A cache-only sidecar cannot overwrite a newer cache.

The PIN gates access inside the app. A Keystore reset or a device change
can make the wrapped password unusable. Recovery then requires the seed
or a usable backup. Check provider refusal, partial aliases and legacy
unlock on devices with and without StrongBox. Never log alias names or
provider errors.

## Locking and background sync

When the wallet locks, `WalletState` puts the lock screen above the wallet UI
and requests clipboard clearing. NERO has no spend key. In ANON, a successful
`startBackgroundSync` lets wallet2 refresh without spend capability, but only
when an applied transport route is available.
After PIN verification, `stopBackgroundSync` uses the Keystore-bound secret or
the legacy wallet PIN. If that call fails, the wallet stays locked.

**If background sync fails to start or the app cannot close the wallet**, the app
keeps the lock screen visible, marks the wallet offline, clears clipboard, spend
cache, route payloads and pending drafts, and attempts to pause native refresh.
The native wallet may still hold the spend key. The lock screen requires a fresh
PIN-authenticated open. It keeps the overlay until the Main-thread handoff and
session sanitation complete on the process-owned scope.

**Light-wallet, offline, or unapplied-route sessions** cannot use wallet2
background sync because LWS refresh still requires spend capability or no
current route is available. Locking pauses refresh, marks the wallet offline,
closes the native wallet, and requires a fresh PIN-authenticated open before the
lock overlay clears. If native close fails, the session stays faulted, locked,
and offline until a fresh session succeeds. Pending transaction objects,
clipboard data, route payloads, and spend cache files are cleared on lock.

The managed wallet slot stays reserved during close. A failed close also
keeps auxiliary wallets used for decoy creation and backup export reachable
and blocks deletion of their files and credentials. The deletion guard covers
registered wallets. It does not cover every step of Keystore provisioning
before registration. A failed credential rollback requires recovery with the
wallet closed.

Cancellation during profile cleanup or service startup can leave a
wallet open after its screen disappears. The unlock path retains the
acquired wallet identity through main-thread handoff. On failure it
must close only that wallet, preserve recovery files and keep the lock
in place. Listener installation and initial history conversion can also
fail before login. Exercise delayed callbacks, replacement, cancellation
and failed close under CheckJNI. See [native ownership](../architecture/jni-boundary.md#track-native-ownership).

## Transaction construction, review, and signing

- Both single-send and pay-to-many use `MoneroAmount.parseExact`. They
  reject nonpositive values, more than 12 decimal places, invalid syntax, and
  values outside the signed 64-bit range in atomic units.
- Multi-destination sends are one wallet2 transaction set. Destination/amount counts and
  exact totals are validated before construction. Both single- and multi-recipient
  preparation capture the displayed wallet and account, recheck them before writing
  the unsigned export, and verify the exact pending object before review. NERO uses
  the same pending review and signed-file block for both flows. A failed wallet2
  pending object is disposed and invalidated before the wallet exposes a draft.
  Successful QR output/key-image imports refresh history, outputs and published
  wallet state before the form can resubmit.
- Coin control uses key images for construction and output public keys for freeze/thaw.
  The selected outputs must still be spendable at construction. The app
  checks the updated frozen flag and treats incomplete native output or
  history conversion as an error.
- Unsigned review is built from wallet2's `confirmationMessage`, parsed by `SigningSummary`.
  If parsing fails, the raw sentence is shown. The advisory scalar getters are not used as a
  fallback.
- `UnsignedTransaction.sign` signs the reviewed object. `Wallet.signAndExportJ` reloads the
  file from disk and is a different operation. The importer validates a replacement
  before disposing of an existing pending or unsigned draft. Both pending and imported sets are
  limited to one wallet2 transaction for review, and pending review binds the long payment
  ID supplied to construction. Review loading, signing, export, broadcasting and QR
  preparation hold the wallet network lock. Review state checks the active account owner and
  only marks reviewed validity after the final session check.
- ANON broadcasts a reviewed pending transaction and reports
  success after wallet2 succeeds. A later refresh failure cannot undo the payment.
  Signed-file relay is disabled in ANON and NERO because the wallet cannot bind
  the actual outputs, fees, payment ID, and change of a returned signed file to the
  reviewed payment. ANON can sign an imported unsigned transaction and export the
  signed file for external broadcast only.

### Recipient substitution and stale drafts

A stale route can show a different recipient with the same total. Review
compares the ordered request and account in memory with the pending
object. A sweep takes its amount from wallet2. Imported sets use their
own confirmation and display change separately. Never persist these
comparison inputs in logs or extra navigation arguments.

A delayed click can cross a profile or account switch. Construction
passes the captured account index to wallet2. A stale owner or a
replacement draft must block navigation and export. Exercise lock,
close, route replacement, cancellation and storage failure during
construction and signing. Check same-total substitutions, sweeps and
multi-recipient ordering on a private test network. Identity checks
cannot serialize every user of a native handle.

### Output and history refresh

Concurrent sync and user actions can invalidate borrowed native rows while JNI copies
them, or apply a stale freeze request after a switch. Protect transaction metadata
and input selection by sharing one wrapper per wallet, serializing each snapshot
through conversion, and requiring the displayed wallet, account and unique unspent
output before mutation and on readback. A wrong flag can permit unwanted input
linkage. Keep keys, amounts and row counts out of diagnostics. Serialization does not prove that
every native caller respects close or that a failed store rolled back the flag.
Use disposable wallets on both ABIs in CI to race refresh, switch, close, lock and
freeze, including duplicate keys and storage failure. On a mismatch stop distribution,
reopen the test wallet to inspect persistence and revert the wrapper change as a unit.

### Account-specific message signing

A message requester could link the primary wallet to another account if the
signer silently selects account zero. Bind the exact UTF-8 message and the
displayed account address to PIN approval. Pass both through the private
JNI call to wallet2, reject missing addresses and watch-only signing, and
verify the result for that address before display. A valid signature alone
does not identify the person or prove spending authority. Check account 0
and a nonzero account, a changed message, profile switch and lock during
approval on both ABIs. The Kotlin and native method descriptors must
match. If interoperability fails, stop signing. Never retry with an
implicit address.

### Anonymity properties and limits

- Monero supplies ring signatures, stealth addresses, and confidential amounts. ANONERO
  does not reimplement consensus or transaction privacy.
- The wallet avoids intentional subaddress reuse. External addresses, exchange records,
  and on-chain graph analysis remain outside its control.
- Pay-to-many reduces the number of transactions but links the outputs in one set.
- Coin control and freeze/thaw can reduce unintended input linkage, but incorrect manual
  selection can worsen it. There is no automatic anonymity guarantee.
- Sign/verify flows provide authenticity, not transaction anonymity.

## Backups

Only an unlocked MAIN wallet in ANON can export a backup. The copy
must close successfully. The live wallet keeps its original password.
Keep the decoy seed separately because archive restoration targets MAIN.

### Archive authentication and credentials

The current writer uses `ANONBAK2` with PBKDF2-HMAC-SHA256 at 600,000
iterations, AES-256-GCM, a 12-byte IV and a 128-bit tag. The inner
payload version determines how the reader opens the copied wallet.

| Payload | Required envelope | Restore behavior |
| --- | --- | --- |
| 1 | Legacy `Salted__`, 11,000 iterations and AES-CBC | Read for compatibility. There is no authentication tag. |
| 2 | Authenticated `ANONBAK2` | Preserve the legacy wallet PIN. |
| 3 | Authenticated `ANONBAK2` | Use the seed passphrase for the copy. |
| 4 (current writer) | Authenticated `ANONBAK2` with an independent password | Require the explicit copy credential field. Use only its selected credential. |

Restore checks the entire version value before selecting credentials.
It recognizes integer versions and historical decimal spellings such
as `"3.0"`. A nonzero fraction, trailing text, version zero or a
mismatched envelope must fail before credential selection.

The v4 archive password must contain at least 12 Unicode code points
after trimming and differ from the trimmed seed passphrase. A weak
password can expose wallet data and activity metadata. Losing the
password prevents file recovery. Keep independent offline recovery
material.

A v4 PIN-keyed copy also needs a salted seed verifier inside the encrypted
archive because opening the copy checks only its PIN. A seed-keyed copy
never retries the PIN. Restore rebuilds the profile verifier from the
original seed passphrase. Older strict JSON readers may reject the
additional field.

### Extraction and restoration

- `BackupArchive` requires `anon.json` and `<wallet>.keys`. It also accepts
  `<wallet>` and `<wallet>.address.txt`. It checks the flat directory before
  writing regular files to fresh staging, rejects duplicate names and path
  traversal, and ignores ZIP attributes. Extraction limits are 256 MiB per
  entry and 512 MiB total. Android opens the ZIP directory before the app can
  check the four-entry limit.
- Restore stages the decrypted ZIP under app-private `tmp_backup` and removes it
  before publishing the preview. Extracted plaintext `anon.json` and wallet files
  remain under app-private `tmp_extract` until the preview is discarded or the
  process starts. They are never exposed through the FileProvider. Startup cleanup
  targets leftover staging data. A failed native close prevents a legacy PIN retry
  and defers deletion of the managed wallet’s files.
- Backup extraction rejects outside dismissal and duplicate submissions while work is in
  progress. QR exchange clears prepared artifacts across lock/profile changes, and seed
  confirmation cannot advance when the seed could not be loaded.
- `BackupHelper.createBackUp` clears only transient backup/airgapped artifacts, preserving
  the live Tor cache and cache log. Cleanup after a failed restore targets only
  MAIN. Restored nodes become active only after a successful bind.
- Restored node records are validated by `BackupNodePolicy` with the same strict host
  authority rules as live selection. It trims surrounding whitespace. Zones, loose
  numeric lookalikes, schemes, credentials, paths, remaining internal whitespace, embedded
  ports, malformed IPv6, and out-of-range ports are dropped.
  Clearnet hosts default to TLS, imported `trusted` metadata is reset, and the saved
  network type is the build's network. A legacy v1 active node is persisted only when it
  passes current transport and TLS policy. Otherwise onboarding shows node setup instead
  of leaving a restored wallet silently offline.

## Network anonymity and remote services

[Transport selection](../architecture/network-transport.md#choose-a-route)
determines which services the wallet can contact. The
[observer table](../architecture/network-transport.md#what-each-participant-can-observe)
describes the information available to local routers, network providers,
proxies, VPNs and operators. Multiple observers can combine their records.

### Losing the approved route

After profile authentication, the wallet checks the destination, acquires
the selected route and checks the wallet and settings again. Embedded
Tor requires a valid loopback SOCKS listener. A missing provider,
canceled acquisition or proxy failure cannot authorize a direct
connection. Recovery must reauthorize the current wallet, profile,
transport and server. An invalidated route leaves refresh paused,
the wallet offline and daemon trust cleared.

System VPN is the only mode that clears both SOCKS proxies. An active
default VPN and a registered network callback are required. Registration
failure, replacement and loss can interrupt service. Per-app exclusions,
existing sockets and the interval before Android reports a change can
still expose traffic. Verify DNS, IPv4, IPv6 and VPN loss with controlled
endpoints. Android's VPN indicator alone cannot establish routing.

Android denies framework cleartext traffic. Native HTTP needs its own
checks. Clearnet RPC and LWS require TLS except for direct loopback in
system VPN mode. Through SOCKS, loopback can refer to the proxy machine.
A remote custom proxy requires TLS even for onion and I2P destinations.
TLS protects content in transit but leaves connection metadata visible.
Verify certificate and hostname rejection on device. The
[wallet HTTPS patch](../../external-libs/patches/0008-enforce-tls-for-https-daemon-address.patch) applies to wallet initialization.
The separate manager-level RPC client retains autodetection and must
stay out of these HTTPS and LWS paths.

### Shared state and daemon trust

MAIN retains legacy preference names. DECOY starts with embedded Tor
and LWS disabled. Active RPC credentials, route settings and LWS approval
are profile-specific. The saved node catalog, logs, cache and persistent
Tor directories are shared within the installation. Saved RPC credentials
in preferences and DataStore can be read from a copy of app data.
Stopping embedded Tor on profile change cannot isolate external provider
logs or guarantee separate circuits.

Automatic selection and preference for trusted nodes default to off.
The catalog label affects ordering. Independently, the app sets the
wallet2 trusted-daemon flag for full RPC. This allows operations that
require native trust, including NERO key image import. The flag cannot
establish an operator's honesty. Light sessions require untrusted daemon
state before and after login.

### Native LWS trust and recovery

Enabling LWS or changing an enabled endpoint requires approval for the
profile, host, port and TLS setting. The handler rechecks the saved
baseline and transport before writing. A stale screen or pasted port
must never redirect disclosure. Missing fields cannot authorize editor
defaults. Wrong types disable LWS and clear the loaded host. An invalid
transport blocks acquisition. If saving and the attempt to disable LWS
both fail, verify the stored state before reopening. No login failure
authorizes a substitute server. Pausing cannot recall an in-flight call.

The assets are the address and view key, account linkage, balances, output
ownership, spend authority and the selected network path. An operator can
retain the view key, omit transfers, invent fees and heights, influence decoy
selection and associate submission with previous queries. Proxy observers can
correlate timing. Even a uniform scan request and provisioning window can
identify the client implementation. Consent does not revoke a key already
disclosed. Use a server you control. No scan request needs a seed, secret
spend key, wallet birth height or local address counters.

Android's `AnonWalletHandler` checks the saved profile, consented endpoint
and applied proxies around login. The [native client](../architecture/light-wallet-server.md)
uses the wallet HTTP connector. The address and view key authenticate the
wallet. Additional requests reveal scan and subaddress coverage, requests
for decoys and, on submission, the signed transaction. A server can
associate those requests with each other. The client requests a full scan,
checks coherent heights, reconciles owned outputs and uses locally derived or
explicitly imported images. Prior indices and frozen outputs must survive.
An invalid response must not authorize a transaction or replace a validated
snapshot with a partial list. A stale snapshot can remain visible offline.
A consistent dishonest index can still hide activity or misrepresent the chain.
The wallet cannot independently authenticate server-selected decoys or prove
that a timed-out broadcast failed. Check transaction state before resubmitting.

Preserve profile preference keys, wallet cache format, account ownership,
signed-file restrictions and the distinction between ANON and NERO. Exercise
the [regression matrix](../build-and-release.md#native-lws-verification) with
concurrent refresh, reads, store and close under native sanitizers. Require
packet-level checks for proxy failure, TLS verification, DNS and VPN loss.
On regression stop distribution, disable LWS explicitly and reopen with a
separately approved full node for reconciliation. Roll back the native pins,
adapter, CI and patches as a unit after reviewing cache compatibility. Never
silently send the view key to a substitute operator.

NERO must import key images through a trusted full node. During recovery
only verified outputs can extend local address coverage within the fixed
window. Cross-account notifications must exclude change. Check these
cases and each missing consent field in both profiles.

## Local anonymity, stealth, decoy, and duress

The launcher and standard wallet and notification titles distinguish
ANON from NERO. Labels must never identify the profile or wallet.
Stealth mode reduces what a nearby observer can see.

- Redacted notification titles and messages
- Hidden amounts
- Optional automatic lock on `onStop`
- Suppression of new persistent log entries

Stealth mode and automatic locking have separate preferences. If either
has the wrong type, the app treats that setting as enabled. A malformed
stealth setting preserves redaction, but an explicit choice to disable
auto-lock still applies. [Activity lifecycle exceptions](../architecture/overview.md#ownership-during-refresh-lock-and-close)
also apply while a permission dialog or document picker is open.
A corrupt PIN or passphrase hash cannot match a credential, so the
affected unlock or secret flow fails closed.

The activity sets `FLAG_SECURE` for recents and screenshots even when stealth mode is off.
The background-sync lock overlay consumes pointer events and system Back and removes the
underlying navigation subtree from accessibility semantics. Dialogs and modal sheets close
and clear draft/secret state when the lock appears. A dialog or sheet must not remain above
the lock overlay.

Stealth mode cannot hide network activity, prevent transaction linkage, or
protect against root access, accessibility services, or a camera.

### Decoy profile and deletion

The duress PIN opens the decoy for that session. The decoy is a separate wallet file (`anon-alt`) with a separate Keystore secret, PIN hash,
passphrase hash, and restore height. `WalletSession.profile` is not persisted. Every process
start begins at MAIN and the entered PIN selects the profile. `resolvePin` always performs
both PIN derivations (using a dummy derivation when no decoy exists) to reduce timing differences.
This does not guarantee resistance to timing analysis.

Profile removal checks writes for both modern `walletSecret-` and legacy
`walletKey-` entries. A partial failure requires recovery with the wallet
closed. Wiping from the decoy removes only the decoy profile, its Keystore secret, hashes,
restore height, LWS/transport preferences and active RPC endpoint keys. It does not
delete or lock MAIN. Shared node-catalog, cache and logs remain device-scoped. The catalog
is cleared only when no profile remains, while logs/cache are reset as documented. Any
profile wipe also stops embedded Tor and removes the shared Tor state directories,
resetting Tor state for the device and surviving profile without deleting that profile’s
wallet, credentials or transport preferences. A failed wallet close aborts profile
deletion. The decoy cannot provide plausible deniability. Forensic access can reveal the
file, alias, and PIN hash. Network metadata may correlate the two profiles. Deletion
cannot guarantee erasure from flash storage, other devices, or exported backups.

## Logging, clipboard, and notifications

- Logs are persisted in DataStore and are user-shareable. Never log seeds, passphrases,
  PINs, wallet passwords, Keystore material, node credentials, or proxy credentials.
- No analytics, telemetry, crash-reporting SDK, remote config, or tracking identifiers.
  Do not add a client-side identifier that can link sessions or devices.
- Android backup is disabled (`allowBackup=false`). Both backup rule files exclude all
  domains. Do not re-enable cloud/device-transfer backup for wallet data.
- In all builds, `AnonLogTree` accepts warnings and errors outside stealth mode.
  `DiagnosticPolicy` uses a fixed tag, rounds timestamps to the minute, and
  substitutes a generic message for unknown text. Shared logs omit both the
  Android API level and hardware identifiers. Session resets discard
  queued writes from earlier log generations. The app clears old diagnostics
  at startup and cancels stale incoming notifications on unlock.
- Java crash forwarding uses a fixed exception. Native errors and operating
  system crash records remain outside Kotlin log suppression.
- Both wallet notifications request secret lock-screen visibility. Channels suppress
  badges, sound and vibration, use secret lock-screen visibility, and notification text
  omits exact heights, block counts and local Tor ports. Stealth mode also redacts titles,
  bodies and progress from the initial foreground notification onward.
  In the current source the service retries failed redaction
  and cancellation on subsequent updates, including during synchronization.
  Android can retain an earlier notification until an update succeeds. Listeners
  can retain content they already received. Device policy can affect rendering.
- The `FileProvider` exposes only `cache/logs`. Never add wallet files, backups,
  transaction exports, keys, or Keystore material to its paths.
- Notifications in stealth mode contain no balances, heights, addresses, transaction counts,
  or product name.

Android can still expose app identity, icons, channels and delivery
timing. Verify cold startup, toggling stealth during sync and incoming
events across products and locales.

### Sharing diagnostic files

Each share creates a fresh file under the provider root. Reusing an old
URI could let an earlier recipient read a later session's logs. Clearing
logs invalidates queued exports. Cleanup and writes must be serialized,
and the wallet and generation checked before the chooser opens.
Check stale grants, failed writes, cancellation and profile changes.
A recipient can retain a copy after access ends.

### Clipboard cleanup

`SecureClipboard` marks a copy sensitive and schedules expiration
after 60 seconds. It saves a random marker per copy and adds it to
the clip description. Readers can see this marker. It contains no
wallet or profile identifier and authorizes no wallet operation.
Startup and foreground recovery can retry missed cleanup.

Expiry compares descriptions to avoid clearing a replacement clip.
Android has no atomic conditional clear. Focus loss, denied access,
stripped metadata, process death or clipboard history may leave data
behind. A copied address or signature can link profiles. A clipboard
exception must never block lock, profile handoff or wipe. Check recopy,
replacement, expiry and denied access on API 29 and API 33 or later.

## Software integrity and verification limits

The [native patch series](../../external-libs/patches/README.md) contains seven
LGPL-3.0 patches adapted from `monero_c`, an Apache-2.0 patch for HTTPS
enforcement, two wallet2 LWS patches and three container-only patches.
Verify the upstream MIT header notices and the Blockchain Commons Bytewords
license before distribution. The Bytewords change rejects unsupported styles
even without assertions. It cannot authenticate exchanged data. Check both
UR directions on each ABI and hold distribution if decoding changes. Version pins, checksums,
and protected signing jobs constrain the build inputs and signing identities. The project does not include a
Gradle dependency lockfile or dependency verification metadata. A compromised
dependency, runner, or signing secret can still compromise a release.

The protections described here depend on wallet2, the [JNI adapter](../architecture/jni-boundary.md),
Android, and the selected network providers. Source inspection cannot show
that a device routes all traffic through a VPN, clears every sensitive memory
buffer, or resists side channels. Build and device checks cover specific
scenarios. They do not measure anonymity against traffic correlation or
establish cryptographic correctness.

### Signing and release identity

A repository writer could redirect a tag or replace assets between
review and publication. Protect immutable annotated release tags against
deletion and replacement. The tag, dispatched commit and checkout must
agree. Separate signing environments protect each app's identity. Only
the release workflow's `publish` job gets write access to stage a draft.
Repository collaborators can see draft metadata. Never include wallet
or device data in release evidence.

Compare the exact draft ID, asset names, digests and release notes with
the reviewed revision and signed inventory. A rebuild requires fresh
verification. A draft can change after a check, and administrators can
change policy. Withhold publication on mismatch, retain evidence and
investigate without overwriting existing assets. Recheck after publication.
See [build and release](../build-and-release.md) for the procedure and
[repository security](../development/github-security.md) for reporting and protections.

### Evidence and recovery

Run the manual checks for both products. Test profile changes, interrupted
unlock, failed writes and reconnects on physical devices. Inspect the
[device matrix](../development/validation.md#device-matrix) and [open checks](../development/validation.md#failure-and-recovery-scenarios) before
drawing conclusions. If a safeguard fails, keep the affected session
offline and withhold distribution. Preserve recovery files, roll back
coupled Kotlin and native changes together and recheck compatibility.
Rollback must never grant consent, replace missing keys or alter an
existing signing identity.
