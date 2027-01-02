# Anonymity, privacy, and security model

ANONERO aims to limit who can connect your identity to wallet activity.
Embedded Tor is the default route. A full node lets the wallet scan
locally. An enabled light wallet server (LWS) can receive your
private view key under a [saved profile approval](#native-lws-trust-and-recovery)
and recognize incoming payments even over Tor. Changing routes
cannot take that key back.

This model describes the 2.5.2 source and
[released APKs](../reference/release-history.md): design goals, code paths
and known limits. The [wallet guides](../README.md#use-the-wallet) cover the
controls in 2.5.2. Controls described only in source cannot protect earlier APKs.

A private transaction can still be linked to an exchange account, a payment
request or a particular time. Someone controlling your unlocked device can
observe secrets before encryption. No configuration guarantees anonymity
or fund safety. For terminology, see [wallet and privacy terms](../reference/terminology.md).

| Before you… | Review these boundaries |
| --- | --- |
| Upgrade, move phones or recover access | [PIN and Keystore](#pin-keystore-and-migration), [backup credentials](#archive-authentication-and-credentials) and [restored nodes](#network-settings-in-a-restored-wallet) |
| Approve a payment | [Payment review](#transaction-construction-review-and-signing), [draft substitution](#recipient-substitution-and-stale-drafts) and [input linkage](#anonymity-properties-and-limits) |
| Choose a service | [Route loss](#losing-the-approved-route), [node trust](#shared-state-and-daemon-trust) and [server approval](#native-lws-trust-and-recovery) |
| Leave a device unattended | [Background sync](#locking-and-background-sync), [local privacy](#local-anonymity-stealth-decoy-and-duress) and [clipboard and notification limits](#logging-clipboard-and-notifications) |

## Threat model

| Observer or failure | What is at risk | Controls and remaining limits |
| --- | --- | --- |
| Node operator or network observer | IP address, destinations, DNS, timing, volume and broadcast activity | [Transport policy](#network-anonymity-and-remote-services) limits routes. An operator can record requests or misreport chain state. Timing can link sessions. |
| Light wallet operator | View key, incoming activity, fee and decoy queries | [Endpoint consent](#native-lws-trust-and-recovery) limits disclosure. The operator can retain the key and omit transfers. |
| Counterparty or malicious payment request | Recipient, amount, account linkage and change | [Payment review](#transaction-construction-review-and-signing) checks the owner and the captured object. Check the recipient and amount directly. Draft replacement before capture remains a separate risk. |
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

### Trust boundaries

| Boundary | What crosses it | What each side must establish |
| --- | --- | --- |
| ANON and NERO | View credentials, outputs, key images and unsigned payments by QR code. Exports can also pass to a document provider or another tool. | Each app has its own sandbox and signing certificate. A decoded payload alone proves neither its sender nor the intended payment. Check the wallet, account and contents independently. |
| App and Android | Credentials protected by Keystore, files, camera input, clipboard, notifications and picker requests | Android enforces isolation. A keyboard, device administrator, document provider or notification listener may retain data it receives. |
| Kotlin and native code | Wallet paths, keys, handles, payment intent, responses and callbacks within one process | Kotlin owns the session and user decisions. JNI checks conversions and ownership. Native memory faults can affect the entire process. |
| Wallet and service | A full node serves chain data. An LWS receives the address and view key and indexes activity. | Authenticate the endpoint and check data locally. Neither service needs the seed or private spend key. |
| Wallet and transport | Destination and connection metadata, sometimes plaintext between local components | A selected provider or open listener cannot attest to the whole route. A device sharing traffic with other apps can still be correlated. |
| Repository and installed app | Third-party code, local patches, build products, certificates and updates | Review the actual inputs and verify the installed package's identity. A valid signature alone cannot establish source integrity. |

Authentication establishes which party or key took part. Integrity
protects the content from undetected change. Neither makes a disclosed
identifier anonymous. See [the glossary](../reference/terminology.md#what-a-protection-does)
for the other distinctions.

## Wallet creation and restore

`OnboardViewModel` writes credentials and the Keystore secret before
creating the wallet file. Failed creation can leave partial state.
Cleanup must preserve in-use files and the other profile. MAIN creation
rejects an existing target, a PIN matching the configured duress PIN or
a passphrase matching the decoy passphrase. Check the
[empty-target and endpoint rules](../architecture/overview.md#creating-a-new-profile)
even if the launcher shows first-run setup.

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
- For a new PIN, [PinHash](../../app/src/main/java/dev/uhden/util/PinHash.kt)
  writes `v2:<iterations>:<salt>:<hash>` with PBKDF2-HMAC-SHA256 at
  210,000 iterations, a 16-byte salt and a 256-bit result. The final
  byte comparison calls `constantTimeEquals`. The time to unlock also
  depends on the record format, stored work factor and errors.
- Legacy reversible PINs follow a separate verification path. The app
  attempts to replace them after successful verification.
- [PinThrottle](../../app/src/main/java/dev/uhden/util/PinThrottle.kt)
  records each attempt before checking the PIN. A failed write denies
  that attempt. Malformed or negative throttle state is quarantined
  into a valid maximum-wait record, keeping the gate closed for five
  minutes before one counted attempt is allowed. The wait uses elapsed
  time since boot and rises after five counted attempts, up to five
  minutes.
- The legacy CrAzYpass path uses `KeyStoreHelper.getCrazyPass` and
  native `slowHash`. Preserve the historical ARM32 variant rules for
  affected records. See the [legacy entry points](../architecture/jni-boundary.md#preserve-legacy-entry-points).

The PIN gates access inside the app. A Keystore reset or a device change
can make the wrapped password unusable. Recover spending access with
the ordered words and original seed passphrase, or with a usable
[backup and its credentials](../user/backups.md#identify-the-credentials).
NERO can import the view credentials again but cannot recover spending
access. Check provider refusal, partial aliases and legacy unlock on
devices with and without StrongBox. Never log aliases or provider errors.

### Interrupted password migration

After PIN verification the handler checks for interrupted migration
while holding MAIN's wallet path closed.
[WalletKey](../../app/src/main/java/dev/uhden/util/WalletKey.kt)
and [KeyStoreHelper](../../app/src/main/java/dev/uhden/util/KeyStoreHelper.kt)
classify the wrapped password preference as `ABSENT`, `PRESENT` or
`CORRUPT` before choosing an open, recovery or backup path.

| Stored reference | Effect on opening the wallet |
| --- | --- |
| `PRESENT` | Attempt to unwrap it. Failure denies the open, even if recovery snapshots exist. |
| `ABSENT` | MAIN can restore legacy files and attempt a PIN-based open. DECOY has no legacy PIN path. |
| `CORRUPT` (empty, wrong type, malformed or too short) | Fail closed without restoring snapshots, falling back to a PIN or classifying a backup as PIN-keyed. |

A corrupt reference indicates possible damage. Treat the live files,
encrypted credential and recovery copies as one set when diagnosing a
failure. Keep recovery copies and never restore a snapshot over live
files merely because a preference exists or has the wrong shape.

Only the legacy `ABSENT` path may restore a `.keys.premigrate`
snapshot and, if present, the matching cache snapshot. A keys-only
snapshot can precede the cache copy. A cache-only snapshot can follow
interrupted cleanup. In either case the live cache stays in place.
A successful open allows the handler to retire earlier snapshots.

For a legacy MAIN wallet, [AnonWalletHandler](../../app/src/main/java/dev/uhden/services/AnonWalletHandler.kt)
takes fresh snapshots of the keys and cache, in that order. It
changes the password, stores the wallet, wraps and reads back the new
secret, then commits the PIN verifier before removing the snapshots.
Failure during migration triggers a rollback attempt and denies the
unlock, even if the in-memory rollback succeeds. Snapshot cleanup
after a successful commit is separate. A cleanup error can deny that
unlock and leave partial recovery files without reverting the new
wallet password.

## Locking and background sync

In 2.4.0, `WalletState.enterBackgroundSync` returns before raising the
overlay if no wallet is open; sensitive setup or restore forms can be
visible in that state. The 2.5.2 source latches the lock request
before checking wallet visibility. When no persisted wallet exists and
provisioning is not running, the activity clears focus and the IME,
removes onboarding fields and dialogs from composition, clears the
onboarding ViewModel's sensitive state and route payloads, returns to
the welcome step, then dismisses the no-wallet overlay. An in-flight
provisioning flow keeps only the CREATE passphrase needed to reveal
the newly created seed after completion. A configured wallet whose
managed slot is closed keeps the lock. Device locking remains
essential either way.

The development activity observes `WalletState` to cover the UI on lock.
It clears the covered tree's accessibility semantics, blocks covered
content with a full-screen pointer guard behind the unlock surface,
keeps system Back in the lock screen, and dismisses onboarding dialogs
from composition while locked. The guard must not wrap the unlock
controls: an ancestor that consumes final-pass pointer changes cancels
descendant taps when a touch emits movement, which froze the 2.4.0
background unlock screen. Check dialogs, other windows, accessibility
focus, hardware keyboards and the on-screen keyboard separately. The
lock requests cleanup of the clipboard, cached exports, route payloads
and pending drafts. These requests can fail. The
[session table](../architecture/overview.md#ownership-during-refresh-lock-and-close)
distinguishes an overlay, native background sync and a closed wallet.

- **NERO** has no private spend key. Locking can leave the view-only
  native session open, including in light mode. Treat network activity
  and viewing data as sensitive while the screen is locked.
- **ANON** can enter wallet2 background sync on a usable full-node
  route. After PIN verification, `stopBackgroundSync` uses the wrapped
  wallet secret or a legacy PIN. For LWS, offline operation or an
  unapplied route, the 2.5.2 path attempts a close and requires
  a fresh authenticated open.
- **Transition failure** can leave native keys or resources live.
  The UI must stay locked through a fresh open and main-thread
  handoff. Revocation requests offline mode, paused refresh and
  untrusted daemon state. Inspect each result separately.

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
- Single and multiple recipients use a wallet2 transaction set. Check
  amounts, counts, ordering, account, selected outputs and exact totals.
  A failed pending object must be disposed of before another attempt.
  In **2.4.0**, both forms can call `pending.commit(path, true)` with
  a nonempty cache path before review in either product. This file
  operation is separate from network submission. Protect the cache
  even if review is canceled. The 2.5.2 path defers NERO's
  unsigned file creation until explicit export after review. QR import
  can change outputs, key images and history before the next submission.
- Coin control uses key images for construction and output public keys for freeze/thaw.
  The selected outputs must still be spendable at construction. The app
  checks the updated frozen flag and treats incomplete native output or
  history conversion as an error.
- Unsigned review is built from wallet2's `confirmationMessage`, parsed by `SigningSummary`.
  If parsing fails, the raw sentence is shown. The advisory scalar getters are not used as a
  fallback.
- `UnsignedTransaction.sign` signs the reviewed object. `Wallet.signAndExportJ` reloads the
  file from disk and is a different operation. [Unsigned import](../architecture/jni-boundary.md#track-native-ownership)
  checks status, count and account before replacing the draft. A
  later failure to read the confirmation cannot recover the old draft.
  Review accepts one wallet2 transaction. Pending review binds the long payment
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

In **2.4.0** a single-payment amount edit can leave **Sweep all**
selected. A structured review can also leave confirmation enabled with
amounts masked. For an exact payment, turn off sweep and check every
output and the fee. If values are [hidden](../user/payments.md#if-review-hides-amounts),
leave without confirming. Recheck each row after
scanning in [Pay to Many](../user/payments.md#pay-one-or-more-recipients).

In the 2.5.2 path a process-only `ReviewRequest` holds the
account, wallet, profile, draft kind, exact native pending or unsigned
wrapper identity, ordered rows, single amount and payment ID. It never
enters navigation arguments or saved state. Review initialization and
later export, sign and broadcast checks require that exact wrapper and
kind to remain current; a replacement before the first lookup or during
review is rejected. Single-recipient review checks the captured amount
against wallet2's amount, while a sweep still takes its amount from
wallet2. Imported sets use their own confirmation. Raw and structured
review both require visible values before action, and lock or request
loss clears the retained request and draft reference.

Test a replacement before the screen loads, a change during review and a
late export callback. Also cover lock, profile and account changes,
cancellation, same-total substitutions, sweeps, reordered recipients and
wrong-role imports. Never persist these comparison inputs in logs or
navigation arguments.

### Output and history refresh

A refresh can invalidate a borrowed row while JNI copies it. An
account switch can invalidate a pending freeze request. Share one
history wrapper and one coin wrapper per wallet. Serialize snapshot
conversion and [check the output](../architecture/jni-boundary.md#trace-a-call)
against the displayed wallet and account before changing its state
and on readback. A wrong flag can link inputs the user meant to
keep separate. Keep keys, amounts and row counts out of diagnostics.

Serialization alone cannot show that every native caller respects
close or that a failed store rolled back the flag. On both ABIs, use
disposable wallets in CI to overlap refresh, switch, close, lock and
freeze. Include duplicate keys and storage failure. On a mismatch
stop distribution, reopen the test wallet to check persistence and
revert the wrapper change as a unit.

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
- A fresh receiving subaddress reduces reuse. Payers can still share
  addresses, and exchanges can correlate their own records.
- Pay-to-many reduces the number of transactions but links the outputs in one set.
- Coin control and freezing can limit input linkage. The selection
  passed to **Send** does not carry over to **Pay to many**. The batch
  form starts without those manual input restrictions. Check the
  [spending scope](../user/payments.md#choose-or-freeze-outputs)
  before approving a payment.
- Message signatures can authenticate a statement while linking it to
  an address.

## Backups

Only an unlocked MAIN wallet in ANON can export a backup. The copy
must close successfully. The live wallet keeps its original password.
Archive restoration targets MAIN. Preserve the decoy's recovery words
and its separate seed passphrase outside that backup.

### Archive authentication and credentials

The current writer uses `ANONBAK2` with PBKDF2-HMAC-SHA256 at 600,000
iterations, AES-256-GCM, a 12-byte IV and a 128-bit tag. The inner
payload version determines which metadata and PIN prompt to expect.

| Payload | Required envelope | Credential prompts after decryption |
| --- | --- | --- |
| 1 | Legacy `Salted__`, 11,000 iterations and AES-CBC without authentication | Original PIN |
| 2 | Authenticated `ANONBAK2` | Original PIN |
| 3 | Authenticated `ANONBAK2` | New local PIN |
| 4 (current writer) | Authenticated `ANONBAK2` with an independent password | Seed passphrase and either the original or a new PIN, depending on the copy |

The [credentials to keep](../user/backups.md#identify-the-credentials)
differ from the sequence used to open the wallet inside the archive.
Payloads 1–3 exclude `pinKeyedCopy`. For all three,
[BackupHelper](../../app/src/main/java/dev/uhden/util/backup/BackupHelper.kt)
tries the seed passphrase first. If that fails, it can try the PIN
entered on the restore screen. It must first confirm closure of any
wallet returned by the failed attempt. Configuration failure or
unconfirmed close stops this sequence. Version 4 requires an explicit
`pinKeyedCopy` flag and selects exactly one credential.

Restore checks the entire version value before selecting credentials.
It recognizes integer versions and historical decimal spellings such
as `"3.0"`. A nonzero fraction, trailing text, version zero or a
mismatched envelope must fail before credential selection.

The development build asks the user to confirm the origin of a version
1 backup after reading its preview and before requesting the PIN. This
decision cannot authenticate the file or protect the initial parsing
step. Approval is valid for one submission with the exact staged payload.
Canceling, returning from PIN entry, locking or leaving the preview
discards it. No approval is written to storage.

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
  traversal, and ignores ZIP attributes. The development build limits
  `anon.json` to 1 MiB of UTF-8 data, each wallet file to 256 MiB and
  all entries together to 512 MiB. It checks the same limits on export.
  Android opens the ZIP directory before the app can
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
- `BackupHelper.createBackUp` targets transient files for cleanup.
  A document provider can retain exported copies or a partially written
  file. A successful picker result alone cannot establish readability.
  The 2.5.2 path also checks the encrypted file limit of
  512 MiB plus 64 KiB and decrypted ZIP limit of 512 MiB plus 1 MiB.
  These limits are separate from extraction bounds. They do not bound
  the provider's buffering or the time it spends on an operation.

### Network settings in a restored wallet

An archive cannot establish that its former service operator should
receive new requests. A valid backup password says nothing about the
node's current owner. In **2.4.0**, a compatible legacy active node,
including saved RPC credentials, can be persisted after binding the
wallet. Restore offline and check the actual endpoint, TLS, credentials
and route before reconnecting. See the [backup guide](../user/backups.md).

In the 2.5.2 source, restore clears active MAIN endpoint fields
and LWS approval before installation. It checks the managed instance
and wallet role. The address check uses the archive's primary address
or its fallback address, and runs only if one is present. Verify the
full address against an independent record before using the wallet.
Optional catalog entries require an empty decoy target. `BackupNodePolicy` checks the
host and port and rejects embedded credentials, paths, zones and
ambiguous numeric forms. `restoredNodeCandidate` sets the build's
network, drops login details, resets the trust label and forces TLS for
non-loopback clearnet candidates. Route policy still applies. A catalog
failure need not invalidate a successfully bound wallet. Automatic
node selection can still choose a compatible catalog entry later.

## Network anonymity and remote services

[Transport selection](../architecture/network-transport.md#choose-a-route)
determines which services the wallet can contact. The
[observer table](../architecture/network-transport.md#what-each-participant-can-observe)
describes the information available to local routers, network providers,
proxies, VPNs and operators. Multiple observers can combine their records.

### Losing the approved route

After profile authentication the wallet checks an enabled LWS endpoint
before acquiring a route. With a saved full node, it can start Tor or
probe an external provider before checking that node's compatibility.
It checks the session and settings again and applies the destination
policy before initializing the connected wallet. See the
[startup sequence](../architecture/network-transport.md#follow-a-connection).

Embedded Tor requires a valid loopback SOCKS listener. A missing provider,
canceled acquisition or proxy failure cannot authorize a direct
connection. Recovery must reauthorize the current wallet, profile,
transport and server. Invalidation requests a pause, offline mode
and cleared daemon trust. A failed native call can require a new
session. This does not recall a request already sent.

System VPN is the only online mode that clears both SOCKS proxies.
An offline signer with no endpoint also clears them. The VPN mode
requires an active default VPN, a registered network callback and
a verified process binding to the same network. The binding persists
on loss to prevent new native sockets and DNS lookups from using the
next default network. It cannot redirect existing sockets or prove
the VPN provider's routing policy. Test per-app exclusions, split
tunneling, DNS, IPv4, IPv6 and VPN loss with controlled endpoints.
Android's VPN indicator alone cannot establish routing.

Android denies framework cleartext traffic. Native HTTP needs its own
checks. Clearnet RPC and LWS require TLS except for direct loopback in
system VPN mode. Through SOCKS, loopback can refer to the proxy machine.
A remote custom proxy requires TLS even for onion and I2P destinations.
TLS protects content in transit but leaves connection metadata visible.
Verify certificate and hostname rejection on device. The
[wallet HTTPS patch](../../external-libs/patches/0008-enforce-tls-for-https-daemon-address.patch) applies to wallet initialization.
The separate manager-level RPC client retains autodetection and must
stay out of these HTTPS and LWS paths. In the 2.5.2 source, JNI
authorizes manager-level RPC and DNS exports only for an explicitly
configured plaintext clearnet RPC endpoint, never TLS, LWS, onion or
I2P. Lock, route revocation, fault, wipe, wallet close and manager reset
revoke that atomic gate. The old internal manager address is not
rewritten by revocation, so verify former-endpoint traffic on both ABIs
before relying on process isolation.

### Shared state and daemon trust

MAIN retains legacy preference names. A fresh DECOY uses embedded Tor
by default with LWS off. Active RPC credentials, route settings and LWS approval
are profile-specific. The saved node catalog, logs, cache and persistent
Tor directories are shared within the installation. Saved RPC credentials
in preferences and DataStore can be read from a copy of app data.
A profile switch requests a Tor stop. It cannot isolate external
provider logs or guarantee separate circuits.

Automatic selection and preference for trusted nodes default to off.
The catalog label affects ordering. In **2.4.0**, full RPC separately
enables wallet2's trusted-daemon flag. This permits key image import
without establishing that the operator is honest. Key images can link
spent outputs to one another and to an RPC session. Only use a node
you trust for this operation. Light sessions require untrusted state.

The 2.5.2 path initializes both modes as untrusted. For a key
image import, `KeyImageApproval` checks the displayed RPC target,
current owner, live route and applied proxy state. One approval can be
consumed once. The native importer checks the approved RPC URL,
view-only role and online state under the snapshot lock. It leaves
wallet-wide trust disabled during the import. The Kotlin caller checks
that policy before the call and in `finally`. Reset failure faults the
session and requests route revocation. Each import RPC checks offline
state under the daemon lock. Revocation cannot recall a request already
sent. Verify concurrent refresh, cancellation and reconnection on
devices. Native initialization and LWS login reset trust and offline
state on failure paths.

### Native LWS trust and recovery

Enabling LWS or changing an enabled endpoint requires approval for the
profile, host, port and TLS setting. The handler rechecks the saved
baseline and transport before writing. A stale screen or pasted port
must never redirect disclosure. Approval binds the endpoint settings.
It cannot bind the operator's future identity or policy. Changing
between full-node and light mode requires a restart. In light mode,
applying network settings can contact a newly approved server before
the next restart.

In **2.4.0** a complete saved approval belongs to a profile slot.
Successful removal normally clears that slot's settings. If settings
survive partial removal, provisioning another wallet in that slot can
send its view key to the earlier server. The 2.5.2 source adds
a [reset before provisioning](../architecture/overview.md#creating-a-new-profile).
Check each creation, restore and interrupted cleanup path separately.

In the 2.5.2 source `LwsConfig.load` supplies editor values.
`loadForSession` reads a single preference snapshot. No saved LWS
fields means the initial disabled choice. A complete, well-typed
disabled record can also select full-node operation. Missing fields
in a partial record, invalid types or a malformed enabled endpoint
authorize neither LWS nor a fallback to RPC. On a failed write the
code attempts to preserve the previous endpoint for editing, remove
the decision and persist a per-profile repair marker that blocks both
backends across process restart. If even that marker cannot be stored,
the write still fails closed. Pausing cannot recall an in-flight call.
After a backup restore clears endpoint consent, the active transport
controller reloads the same preferences before node setup or startup.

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
- A neutral private small icon instead of the product glyph
- Hidden amounts
- Optional automatic lock on `onStop`
- Suppression of new persistent log entries

Stealth mode does not hide the package identity, launcher icon or label,
recents label or notification channel name; treat those as observable on a
nearby or shared device. Launcher identity is static per ANON or NERO package,
and product notifications use the package glyph; Stealth Mode deliberately
swaps the notification small icon to a neutral private glyph. Neither choice
varies by hidden wallet profile.

Stealth mode and automatic locking have separate preferences. If either
has the wrong type, the app treats that setting as enabled. A malformed
stealth setting preserves redaction, but an explicit choice to disable
auto-lock still applies. [Activity lifecycle exceptions](../architecture/overview.md#ownership-during-refresh-lock-and-close)
in development allow five seconds for a permission dialog and 30 seconds
for a document picker. The app discards late results.
A corrupt PIN or passphrase hash cannot match a credential, so the
affected unlock or secret flow fails closed.

The activity requests `FLAG_SECURE` for screenshots and recent-app
snapshots even when stealth is off. The development build also rejects
touches that Android reports as fully or partially obscured in the
activity window, including transaction confirmation. It cancels an
active press and requires a new gesture. On Android 12 and later it
asks Android to hide non-system overlays over that window. A legitimate
floating window can also interrupt a gesture. A dialog or sheet in a
separate window needs independent checks. Verify those windows,
document pickers, permission prompts and screen readers on the device.

Stealth mode cannot hide network activity, prevent transaction linkage, or
protect against root access, accessibility services, or a camera.

### Decoy profile and deletion

In **2.4.0**, the keyboard's **Done** action in ANON's wipe passphrase
field can submit the wipe. Check your independent recovery material
before entering a passphrase there. The development dialog adds a
separate acknowledgment. See [deletion and recovery](../user/privacy.md#wipe-only-after-confirming-recovery).

The duress PIN opens the decoy for that session. Its file (`anon-alt`),
Keystore secret, PIN hash, passphrase hash and restore height are
separate. `WalletSession.profile` is not persisted. A process starts at
MAIN and the PIN selects the profile.

[WalletProfileStore.resolvePin](../../app/src/main/java/dev/uhden/util/WalletProfiles.kt)
evaluates both gates. A missing duress credential triggers dummy work.
Missing or malformed values, legacy credentials and stored work factors
can change the work performed. Do not assume constant-time unlock.

A failed wallet close aborts profile deletion. Removal checks writes for
both modern `walletSecret-` and legacy `walletKey-` entries. Wiping the
decoy targets its files, Keystore secret, credential hashes, restore
height, LWS and transport preferences and active RPC endpoint. The MAIN
wallet and its credentials are outside that deletion.

Cleanup after deletion can reset shared PIN throttling, stop embedded
Tor and remove its state directories, logs and cache. The saved node
catalog is cleared only if no wallet remains. Any surviving profile may
lose shared Tor state. A stop failure, interruption or session change
can leave cleanup incomplete even after files have been removed. Keep
the wallet closed during recovery.

A decoy cannot guarantee plausible deniability. Files, key aliases,
PIN hashes and traffic can reveal or link profiles. Wiping cannot
guarantee erasure from flash storage, other devices or exported backups.

## Logging, clipboard, and notifications

- Logs are persisted in DataStore and are user-shareable. Never log seeds, passphrases,
  PINs, wallet passwords, Keystore material, node credentials, or proxy credentials.
- The app does not intentionally collect analytics or send automatic
  crash reports. Review dependencies and merged manifests separately.
  Avoid identifiers that could link sessions or devices.
- The manifest sets `allowBackup=false`. The [legacy exclusions](../../app/src/main/res/xml/backup_rules.xml)
  and [cloud and device transfer rules](../../app/src/main/res/xml/data_extraction_rules.xml)
  name `root`, `file`, `database`, `sharedpref` and `external`.
  [Android backup behavior](https://developer.android.com/identity/data/autobackup)
  can vary with the device and transfer method. Check other storage
  domains and newer transfer channels before relying on these rules.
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

Timed expiry and marker recovery compare descriptions to avoid clearing
a replacement clip. On lock, wipe or normal shutdown, the explicit
`clear` operation can instead clear the current primary clip, including
a replacement from another app. Android has no atomic conditional
clear. Focus loss, denied access, stripped metadata, process death
or [clipboard history](https://developer.android.com/privacy-and-security/risks/secure-clipboard-handling)
may leave data behind. A copied address or signature can link profiles. A clipboard
exception must never block lock, profile handoff or wipe. Check recopy,
replacement, expiry and denied access on API 29 and API 33 or later.

## Software integrity and verification limits

The [native patch series](../../external-libs/patches/README.md) contains seven
LGPL-3.0 patches adapted from `monero_c`, an Apache-2.0 patch for HTTPS
enforcement, two wallet2 LWS patches and three container-only patches.
Verify the upstream MIT header notices and the Blockchain Commons Bytewords
license before distribution. The Bytewords change rejects unsupported styles
even without assertions. It cannot authenticate exchanged data. Check both
UR directions on each ABI and hold distribution if decoding changes.

Version pins, checksums and protected signing jobs constrain the
build inputs and signing identities. The project does not include a
Gradle dependency lockfile or dependency verification metadata. A
compromised dependency, runner or signing secret can still compromise
a release.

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
