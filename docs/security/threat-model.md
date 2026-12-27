# Anonymity, privacy, and security model

Anonymity is ANONERO's primary product goal. Privacy and security are required
supporting pillars: privacy limits the metadata collected, retained, or
disclosed; security protects funds, keys, backups, integrity, and
communications.

The app aims to limit who can connect your identity to your wallet activity.
It defaults to embedded Tor, signs locally and requires consent before
sharing a private view key with a light wallet server. Each
protection has a specific scope. For example, Tor can hide your IP address from
a server that still learns when you synchronize.

A private transaction can still be linked to an exchange account, a payment
request, or a particular time. A compromised device can expose keys even when
the network path is private. No configuration guarantees anonymity or fund
safety, and static review is not a runtime or cryptographic proof.

For definitions, see [wallet and privacy terms](../reference/terminology.md).
Use the [route matrix](../architecture/network-transport.md#choose-a-route)
to check which providers can reach each destination.

## Assets

| Asset | Where it lives | Primary protection |
| --- | --- | --- |
| Recovery seed / passphrase | wallet2; displayed only on explicit seed screens | App sandbox, Keystore-wrapped wallet password, PIN gate, `FLAG_SECURE` |
| Spend key | wallet2 in ANON | Successful native background sync removes spend capability. See the failure case below |
| View key | wallet2; sent to LWS in light-wallet mode | Selected transport; LWS trust policy |
| Wallet password `W` | 256-bit random secret | Android Keystore AES-GCM wrapping; never derived from PIN |
| PIN | user input; stored as PBKDF2 hash | PBKDF2-HMAC-SHA256, throttle, constant-time compare |
| Encrypted backup | user-selected file | PBKDF2 600k + AES-256-GCM; v4 writer, v1–v3 readers |
| Transaction authenticity | wallet2 construction, review, signing | Review from `confirmationMessage`; sign the loaded object |
| Network identity | IP address, DNS, destinations, timing, and connection metadata | Transport policy, proxy/DNS rules, no silent fallback |
| Node credentials | `SharedPreferences` and DataStore | App sandbox only. A copy of app data can expose these credentials |
| Local identifying metadata | notifications, logs, clipboard, recents | Stealth mode, `FLAG_SECURE`, log suppression, sensitive clipboard |
| Build integrity | Gradle/Monero/dependency pins; CI | Version catalog, hashes, pinned Actions, protected release signing |

## Trust boundaries

| Boundary | Trusted for | Not trusted for |
| --- | --- | --- |
| Android OS and app sandbox | File isolation, process isolation, permission enforcement | Root/forensic access, compromised OS, screen capture |
| Android Keystore/TEE/StrongBox | Non-exportable key storage, AES-GCM wrapping | A fully compromised app process that can call the key |
| wallet2 | Key derivation, transaction construction, signing, wallet file format | UI policy, network proxy, PIN gate |
| Monero daemon | Chain data and wallet RPC | Honesty about chain state; it can lie or be malicious |
| Transport (Tor/I2P/VPN/custom) | Network-path anonymity/confidentiality according to the selected mode | Timing, amounts, sync patterns; correlation; a VPN cannot prove per-app routing |
| LWS | Remote indexing | Trust; it sees the view key and incoming metadata and can lie |
| Backup file | Portability | Confidentiality with a weak password, or integrity of unauthenticated v1 files |
| CI/release chain | Artifact provenance | A compromised dependency, action, runner, or signing secret |

The [repository security guide](../development/github-security.md) covers private reporting,
dependency monitoring, code scanning, and protections for changes and releases.
Repository workflows require manual dispatch and owner authorization.

## Threat model

### Adversaries and observations

| Adversary | Can observe | ANONERO mitigation | Residual risk |
| --- | --- | --- | --- |
| Monero RPC node operator | Source IP (unless proxied), RPC queries, broadcast timing, transaction set | Tor/I2P/custom proxy, fail-closed transport, node-network filtering, no clearnet fallback in Tor/I2P modes | The node can lie about chain state and correlate queries; traffic analysis remains |
| LWS operator | Public address, view key, incoming amounts/timing, connection IP unless proxied | Selected transport, TLS for clearnet except direct loopback and for remote custom proxies, untrusted-daemon policy, explicit consent, no automatic operator switch | The view key reveals incoming activity; the operator can lie or correlate |
| VPN provider | Source IP, DNS, destinations, connection metadata | Explicit system-VPN mode, TLS for clearnet LWS, no silent fallback | VPN can log; Android cannot prove per-app inclusion or leak-free DNS |
| Network/ISP observer | Destination IP, DNS/SNI, timing, volume where not encrypted | Tor/I2P paths, TLS, remote SOCKS resolution, no direct fallback | VPN/clearnet modes and traffic correlation remain observable |
| Correlation adversary | Repeated destinations, timing, amounts, sync patterns, reuse | Tor by default, no intentional subaddress reuse, LWS consent, airgapped flows | Monero graph analysis, timing correlation, and off-device identity links remain |
| Malicious app on device | Screen, clipboard, notifications, accessibility, logs | `FLAG_SECURE`, stealth mode, clipboard timeout, log suppression | Root, accessibility, screen capture, and privileged apps can defeat these |
| Person with physical access | Device, wallet files, recents, coercion | Keystore-wrapped secret, PIN gate, decoy/duress, wipe | Coercion and forensic access; decoy is not plausible deniability |
| Build/release compromise | Source, build artifacts, signing | Pinned inputs and signer certificates, hashes, manual CI, per-app protected signing | Compromised runner, dependency, action, or signing secret |

An attacker with a copy of app-private files may recover metadata even without
access to the device Keystore. Someone who controls the operating system,
the running app, or a privileged accessibility service can bypass protections
that depend on Android. A camera can record a seed displayed on screen.
Choose distinct credentials and keep offline recovery material separate from
the device and from any encrypted backup.

## Wallet creation and restore

`OnboardViewModel` writes credentials and the Keystore secret before creating the wallet
file. Cleanup after a failed creation targets only the incomplete MAIN profile
and must preserve files still in use. Before writing MAIN, the app rejects:

- a PIN that matches the configured duress PIN;
- a passphrase that matches the decoy passphrase;
- an existing MAIN wallet file or credential set (`RestoreTarget.requireEmpty`).

Seed restore accepts 16-word Polyseed and 25-word legacy mnemonics. The seed and passphrase
are passed to wallet2; the app does not reimplement mnemonic or key derivation. View-only
creation uses `WalletManager.createWalletWithKeys`, honors the payload restore height, and
the NERO build has no spend path. Key and backup restores reject invalid
restore heights before proceeding.

## PIN, Keystore, and migration

- `WalletKey.newSecret()` creates 32 random bytes (Base64 text) as the wallet2 password.
- `KeyStoreHelper` wraps it with an AES-256-GCM Keystore key, preferring StrongBox and
  falling back to TEE/software. The wrapped value is `IV || ciphertext||tag`, Base64.
- `PinHash` stores `v2:<iterations>:<salt>:<hash>` using PBKDF2-HMAC-SHA256 at 210,000
  iterations, a 16-byte salt, and a 256-bit key. Comparison is constant-time.
- Legacy reversible PIN values still verify and are replaced on the next successful unlock.
- The lock screen requires a successful commit of the attempt count before checking the
  PIN. Failed storage denies the current attempt. A wrong-typed throttle record is
  treated as locked until repaired rather than resetting the attempt count.
  The legacy CrAzYpass path uses `KeyStoreHelper.getCrazyPass` and the native `slowHash` with
  its ARM32 broken-variant compatibility rule; it is not a new key-derivation design.
- `PinThrottle` counts an attempt before checking it, uses the boot clock, and increases the
  wait after five attempts up to five minutes.
- `AnonWalletHandler.migrateToKeystore` snapshots `.keys` and the cache to `.premigrate`,
  re-keys the live wallet, wraps the new secret, and rolls back on failure.
  Recovery runs under a closed-path guard after PIN verification and before MAIN opens. It
  retains legacy snapshots through copy failures or any failed migration; even a
  successful in-memory rollback to the legacy PIN refuses that unlock and retries on a
  later open. A wrapped-secret preference alone cannot retire the fallback. Cleanup
  requires a successful verified migration. A cache-only sidecar cannot overwrite a newer cache.

**Limits:** the PIN is an app-level gate, not a device biometric. An attacker with live
app-context code execution can use the Keystore key. A Keystore reset or device change makes
the wrapped secret unavailable; the seed/backup is the recovery path.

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
PIN-authenticated open; it keeps the overlay until the Main-thread handoff and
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
  If parsing fails, the raw sentence is shown; the advisory scalar getters are not used as a
  fallback.
- `UnsignedTransaction.sign` signs the reviewed object. `Wallet.signAndExportJ` reloads the
  file from disk and is a different operation. A failed import validates the replacement
  before disposing an existing pending/unsigned draft. Both pending and imported sets are
  limited to one wallet2 transaction for review, and pending review binds the long payment
  ID supplied to construction. Review loading, signing, export, broadcasting and QR
  preparation hold the wallet network lock; review state checks the active account owner and
  only marks reviewed validity after the final session check.
- ANON broadcasts a reviewed pending transaction and reports
  success after wallet2 succeeds. A later refresh failure cannot undo the payment.
  Signed-file relay is disabled in ANON and NERO because the wallet cannot bind
  the actual outputs, fees, payment ID, and change of a returned signed file to the
  reviewed payment. ANON can sign an imported unsigned transaction and export the
  signed file for external broadcast only.

### Anonymity properties and limits

- Monero supplies ring signatures, stealth addresses, and confidential amounts; ANONERO
  does not reimplement consensus or transaction privacy.
- The wallet avoids intentional subaddress reuse. External addresses, exchange records,
  and on-chain graph analysis remain outside its control.
- Pay-to-many reduces the number of transactions but links the outputs in one set.
- Coin control and freeze/thaw can reduce unintended input linkage, but incorrect manual
  selection can worsen it. There is no automatic anonymity guarantee.
- Sign/verify flows provide authenticity, not transaction anonymity.

## Backups

- Export uses `ANONBAK2` with PBKDF2-HMAC-SHA256 at 600,000 iterations, AES-256-GCM,
  a 12-byte IV and a 128-bit tag. The payload version identifies the copied wallet's
  credential. The writer emits version 4. Version 3 copies use the seed
  passphrase. Version 2 copies preserve the legacy PIN. The live wallet keeps its existing secret.
- Restore checks the entire version value before selecting credentials. Integer versions
  and historical decimal spellings such as `"3.0"` are accepted. A nonzero
  fraction or trailing text must never select a supported version by prefix. Version 1
  requires the unauthenticated legacy `Salted__` CBC envelope; versions 2 and 3 require
  the authenticated `ANONBAK2` envelope; version 4 requires authentication and an explicit
  copy-credential field. Version 0 and envelope/version mismatches are rejected before
  credential selection.
- V4 uses the same authenticated envelope with an independent password (minimum
  12 Unicode code points after trimming, distinct from the trimmed seed passphrase).
  The password protects archive contents and activity metadata against someone who
  obtains a file and knows a weak seed passphrase. It does not prevent correlation
  after decryption or compensate for a weak archive password.
- A required v4 JSON field selects a seed-keyed or legacy PIN-keyed copy. Only a
  PIN-keyed copy needs a salted seed verifier inside the encrypted archive because
  opening that wallet checks only its PIN. A seed-keyed v4 copy never retries the
  PIN. Restore rebuilds the profile verifier from the original seed passphrase.
  Older strict JSON readers reject the additional field. New readers accept v1–v3.
- Losing the archive password prevents file recovery. Keep independent offline
  recovery material. Backup export is limited to the main profile in ANON
  and requires successful closure of the wallet copy.
- The reader also accepts v1 (`Salted__`, 11,000 iterations, AES-CBC). That envelope
  has no authentication tag.
- `BackupArchive` requires `anon.json` and `<wallet>.keys`. It also accepts
  `<wallet>` and `<wallet>.address.txt`. It checks the flat directory before
  writing regular files to fresh staging, rejects duplicate names and path
  traversal, and ignores ZIP attributes. Extraction limits are 256 MiB per
  entry and 512 MiB total. Android opens the ZIP directory before the app can
  check the four-entry limit.
- Restore stages the decrypted ZIP under app-private `tmp_backup` and removes it
  before publishing the preview. Extracted plaintext `anon.json` and wallet files
  remain under app-private `tmp_extract` until the preview is discarded or the
  process starts; they are never exposed through the FileProvider. Startup cleanup
  targets leftover staging data. A failed native close prevents a legacy PIN retry
  and defers deletion of the managed wallet’s files.
- The decoy cannot be exported through this path because a restore targets MAIN; use the
  decoy seed instead. Profile removal deletes both modern `walletSecret-` and legacy
  `walletKey-` references/aliases with checked writes; a failed removal preserves the
  wallet recovery path rather than publishing success.
- Backup extraction rejects outside dismissal and duplicate submissions while work is in
  progress. QR exchange clears prepared artifacts across lock/profile changes, and seed
  confirmation cannot advance when the seed could not be loaded.
- `BackupHelper.createBackUp` clears only transient backup/airgapped artifacts, preserving
  the live Tor cache and cache log. Cleanup after a failed restore targets only
  MAIN. Restored nodes become active only after a successful bind.
- Restored node records are validated by `BackupNodePolicy` with the same strict host
  authority rules as live selection: leading/trailing whitespace is trimmed; zones, loose
  numeric lookalikes, schemes, credentials, paths, remaining internal whitespace, embedded
  ports, malformed IPv6, and out-of-range ports are dropped.
  Clearnet hosts default to TLS, imported `trusted` metadata is reset, and the saved
  network type is the build's network. A legacy v1 active node is persisted only when it
  passes current transport and TLS policy; otherwise onboarding shows node setup instead
  of leaving a restored wallet silently offline.

## Network anonymity and remote services

- Transport is explicit: embedded Tor (default), external Tor, external I2P (i2pd, InviZible, official I2P Java), custom SOCKS5,
  or system VPN. Tor, I2P, and custom modes require their proxy and prohibit
  direct fallback.
- Transport modes are not equivalent for anonymity. Tor modes target `.onion`, I2P modes
  target `.i2p`, system VPN is a clearnet mode that shifts trust to the VPN operator, and a
  custom proxy provides only what its operator provides. None is a guarantee.
- Embedded Tor waits up to 60 seconds for SOCKS after authentication and throws on
  timeout; a splash timeout does not authorize a direct connection. Tor does not start
  before PIN/profile authentication, and the foreground service is not sticky. Tor actions
  are serialized and listener events carry a run token; intentional stop/dispose and
  daemon-off transitions invalidate the token so a late callback cannot republish an old
  port. Only a loopback listener with a valid port is published; timeout/failure releases
  the provider and stops embedded Tor. Stop waits for the runtime to confirm the daemon is
  off and fails closed on timeout/action failure; wipe relies on that confirmation. A
  transient restart reauthorizes and reapplies a new SOCKS endpoint only for the captured
  current wallet, profile, transport and LWS snapshot; failure leaves the wallet paused and
  offline with daemon trust cleared. A synchronous start failure keeps the
  daemon-may-be-running guard and queues a confirmed stop instead of assuming the daemon
  stopped. Tor event logs are bounded in-memory list state cleared on start, stop,
  dispose, profile change, wipe and UI lock.
- System VPN is the only mode without a SOCKS proxy. It requires an active
  `TRANSPORT_VPN` and blocks connections when the VPN is absent or lost. Android cannot prove that a VPN included this app,
  so this mode is not described as leak-proof.
- LWS uses the same selected transport as RPC. Its destination must match the transport
  network (`.onion` on Tor, `.i2p` on I2P, clearnet on system VPN or an explicit
  custom-clearnet proxy); a mismatch is rejected and leaves the wallet offline. The server
  receives the public address and view key, can observe incoming transactions/amounts/timing,
  and can lie about chain state.
- Clearnet LWS requires TLS except for loopback in system VPN mode with a
  local server. Onion and I2P endpoints can use HTTP through a local
  proxy. A non-loopback `CUSTOM_PROXY` requires TLS for both LWS and RPC.
  SOCKS5 alone would expose the view key on the device-to-proxy hop. Patch
  `0008-enforce-tls-for-https-daemon-address.patch` (case-insensitive `https://`) and the
  explicit JNI TLS flag force `WalletImpl::doInit` TLS instead of wallet2's autodetection.
  Upstream `WalletManagerImpl::setDaemonAddress` keeps autodetect; do not call
  manager-level RPC methods over HTTPS/LWS until that path is patched and device-tested.
  Certificate and hostname checks depend on the native TLS stack and device trust store.
- LWS settings/consent and transport/active-RPC keys belong to each profile. MAIN keeps
  the legacy keys; DECOY starts with embedded Tor and LWS disabled and never inherits
  MAIN's proxy, node selection or consent. The saved node catalog, logs, cache and
  persistent Tor directories remain device-shared. Enabling LWS or changing the host,
  port, or TLS setting requires consent. The app can reconnect to the authorized server.
  A wrong-typed transport or LWS preference is treated as absent: transport validation
  blocks the route and LWS loads disabled with an empty host until the user saves a valid
  configuration. Startup and security screens use type-safe preference reads so a corrupt
  value does not crash the process before the route policy runs. Transport and LWS writes
  share the wallet network lock, and consent uses a typed baseline+approved server
  approval rechecked against the saved baseline and transport snapshot before commit.
  Disabling LWS preserves the saved endpoint. An enabled record that is semantically
  invalid loads disabled. Hosts can be IPv4 or IPv6 literals, DNS names,
  or onion or I2P addresses. Only IPv6 accepts brackets. The app removes
  them for storage and restores them in URIs. It maps `localhost` to
  `127.0.0.1` and accepts IPv6 loopback `::1`. Malformed numeric addresses
  fail validation before connection.
- The JNI adapter reads back the wallet2 trust flag after setting it. Startup,
  reconfiguration, and reconnect require an untrusted LWS before and after
  login. A failed login cannot trigger a fallback to a full node. In contrast,
  the full-node RPC path sets the wallet2 trusted flag. That setting cannot
  guarantee that a remote operator supplies accurate chain data.
- After acquiring a proxy the app checks that the active profile and connection
  settings still match the request. Wallet open, wipe, transport apply, reconnect
  and LWS changes serialize through the wallet network and transport locks; native
  in-flight calls still cannot be revoked atomically, so device/native tests are
  required. Switching profiles releases the route and stops embedded Tor; external
  providers control their own state, and persistent Tor/node-catalog data remains
  shared. No per-profile circuit isolation is provided. Traffic timing and volume
  can link sessions even over Tor or I2P.
- External Tor and I2P require loopback proxies. Custom SOCKS5 allows a
  numeric remote address, but a remote proxy requires TLS for LWS/RPC by policy. See
  [network transport](../architecture/network-transport.md) for provider requirements and
  DNS limitations. Clearnet full-node RPC requires TLS except direct loopback in
  system VPN mode. Automatic node selection and preference for trusted
  nodes default to off. New entries start without the catalog trust label.
  This label affects selection independently of wallet2 daemon trust.
  Wallet2 `socks5://`, IPv6 authority, DNS
  and TLS handling remain unverified without native/device evidence.
- `AndroidManifest.xml` denies framework cleartext traffic. Wallet2 and LWS HTTP
  connections are native and remain restricted by the selected transport, including
  the [destination and TLS rules](../architecture/network-transport.md#choose-a-route).
  Native traffic needs independent checks for DNS and connection leaks.

## Local anonymity, stealth, decoy, and duress

Stealth mode reduces what a nearby observer can see. It supports the following controls.

- Redacted notification titles and messages
- Hidden amounts
- Optional automatic lock on `onStop`
- Suppression of new persistent log entries

If the stored stealth type is corrupt, the reader treats stealth mode and automatic
locking as enabled rather than disabling redaction. A corrupt PIN or passphrase hash
cannot match a credential, so the affected unlock or secret flow fails closed.

The activity sets `FLAG_SECURE` for recents and screenshots even when stealth mode is off.
The background-sync lock overlay consumes pointer events and system Back and removes the
underlying navigation subtree from accessibility semantics. Dialogs and modal sheets close
and clear draft/secret state when the lock appears; a dialog or sheet must not remain above
the lock overlay.

Stealth mode cannot hide network activity, prevent transaction linkage, or
protect against root access, accessibility services, or a camera.

The decoy is a separate wallet file (`anon-alt`) with a separate Keystore secret, PIN hash,
passphrase hash, and restore height. `WalletSession.profile` is not persisted; every process
start begins at MAIN and the entered PIN selects the profile. `resolvePin` always performs
both PIN derivations (using a dummy derivation when no decoy exists) to reduce timing differences.
This does not guarantee resistance to timing analysis.

Wiping from the decoy removes only the decoy profile, its Keystore secret, hashes,
restore height, LWS/transport preferences and active RPC endpoint keys; it does not
delete or lock MAIN. Shared node-catalog, cache and logs remain device-scoped: the catalog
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
- Android backup is disabled (`allowBackup=false`); both backup rule files exclude all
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
  bodies and progress and silences alerting. The service retries failed redaction
  and cancellation on subsequent updates, including during synchronization.
  Android can retain an earlier notification until an update succeeds. Listeners
  can retain content they already received. Device policy can affect rendering.
- `SecureClipboard` marks copied text as sensitive and attempts to clear it after 60 seconds
  only if it is still the primary clip. Clipboard managers and the OS may retain history.
- The `FileProvider` exposes only `cache/logs`. Never add wallet files, backups,
  transaction exports, keys, or Keystore material to its paths.
- Notifications in stealth mode contain no balances, heights, addresses, transaction counts,
  or product name.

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

See [wallet features](../user/features.md), the [architecture overview](../architecture/overview.md),
[dependencies](../architecture/dependencies.md), and [build and release](../build-and-release.md)
for implementation and distribution details.

### Regression review for endpoint consent and platform failures

- A pasted port, a stale settings screen or a proxy operator could redirect a
  view-key disclosure. Compare the exact host, port and TLS selection with
  the saved profile at confirmation. Serialize changes with wallet startup,
  pause the previous light session before changing consent and reject
  malformed input. SOCKS resolves loopback at the proxy, so the cleartext
  exception applies only in system VPN mode. No new identifiers are stored.
  An operator already given a view key retains it. Pausing cannot recall
  in-flight traffic or prove that a proxy routes honestly.
- Android reports default network changes to the process. A failed callback
  registration could leave wallet2 running after VPN loss. Require monitoring
  and a current VPN handle for direct authorization. Test callback refusal,
  replacement, loss and per-app exclusion on device. Existing sockets and
  the interval before Android reports a change remain exposure risks.
- A partial Keystore alias or a provider error must not silently replace
  a wallet wrapping key. Only explicit StrongBox unavailability permits the
  existing platform fallback after cleanup. Keep aliases and provider errors
  out of shareable logs. Check fresh creation, existing aliases, provider
  failure and legacy unlock on API 29 and current devices, with and without
  StrongBox. Hardware isolation still depends on the device.
- Payment review must show the imported wallet2 destinations even if stale
  navigation data exists. Exercise mixed routes, multiple outputs, unreadable
  summaries and cancellation with disposable wallets. A hostile sender can
  supply a misleading payment request. Review still depends on wallet2.
- Require both flavors in manual CI and device tests for profile changes,
  failed writes and interrupted reconnects. Existing preference names, key
  formats and JNI linkage remain compatible. On failure withhold the release,
  revert the affected change as a unit and keep the affected session offline.
  Never restore consent or replace a missing alias as part of rollback.

For pending payments, an old route can show another recipient with the same
total. Bind the account and ordered request to the pending object in memory
and reject different review rows. Only the sweep amount comes entirely from
wallet2. Display imported change separately from the payment. Do not copy
this comparison data to disk, logs or additional navigation arguments.
This checks app-side consistency, not a reconstruction of native outputs.
CI must cover same-total substitutions, sweeps, account changes, multi-send
and failed storage after signing. Withhold signing or export on failure.
Roll back the wrapper and review changes together without changing wallet
files, transaction serialization or JNI signatures.

A nearby observer or notification listener could correlate progress updates
and startup text with a wallet scan. The service applies one stealth decision
to title, body and progress, including the first foreground notification.
Enabling stealth replaces the service notice and cancels the last activity
notice while the service is running. Android can still expose app identity,
icons, channels and delivery timing. No permission, channel or preference
changes are required. Exercise cold restart, toggling during sync and incoming
events in both flavors and all locales. If redaction fails, block distribution
and revert the service and resource changes together.

Diagnostic sharing crosses a FileProvider grant. A recipient retaining an
old URI could read a later session's file if the same path were reused.
Each explicit share gets a fresh cache file. Invalidate queued exports on
clear, serialize file cleanup with writes and check the wallet and generation
again before showing the chooser. A recipient can retain a copy once read.
No stable identifier, new provider path or permission is needed. Check stale
grants, failed writes, stealth, canceled sharing and profile changes on both
flavors. On failure withhold sharing and clear cached files before rollback.

Listener installation and initial history conversion can fail before login.
Treat them as part of wallet startup, with the session offline until route
activation. JNI owns a global listener reference. Starting an empty JVM thread
does not protect a native callback against delayed delivery. Test replacement,
close, canceled startup and injected conversion failures under CheckJNI.
The callback contract and file formats remain unchanged. Preserve ownership
and revert startup changes together if callbacks outlive close.

### Review the exact release draft

A repository writer or stale run could replace a tag or upload different
bytes between review and publication. Keep the two signing identities in
their own environments. Only the `publish` job receives write access to
stage a new draft. Compare the protected tag with the run SHA, the remote
asset names and digests with the signed inventory, and the notes with the
reviewed revision. Keep the draft private until CI, physical devices and
the exact signed files pass review. Explicit advance owner authorization
can permit autonomous promotion of the same draft by ID through GitHub
CLI outside the workflow. Any change to the authorized inputs invalidates
the review. A new build requires a new inventory and verification.

The draft exposes public package metadata to repository collaborators and
links the publisher to the signing identities. It must contain no wallet
or device data. GitHub and authorized writers remain trusted between checks.
Preserve existing tags, package IDs, aliases and signing keys. CI must
reject missing digests, duplicate tags and incomplete inventories, and stop
before publication. On failure retain evidence, withhold approval and
investigate the draft without overwriting it. Recheck after publication.

### Interrupted unlock

Cancellation or an Android service error during profile cleanup could leave
an unlocked wallet behind a dismissed screen. Keep the acquired wallet
identity until the main thread starts the service. Close only that identity
on the I/O caller if handoff fails. A failed close retains ownership. No new
data, key formats or identifiers are introduced. Cancel during log clearing
and dispatch, then reopen each profile. Check clipboard, notifications and
the absence of background spend access. If teardown fails, block promotion,
preserve recovery files and investigate before retrying.

### Stable tag and signing boundary

Use `main` as the sole development and release branch. Before creating
an immutable annotated `v<SemVer>` tag, confirm that effective rules protect it against deletion
and replacement. For 2.4.0, verify that `v*` covers the exact tag
`v2.4.0`. A writer could otherwise redirect a trusted download to a
different commit. Dispatch from `main` with the per-app environment gates,
require the tag, checkout and build SHA to agree, and compare the signed
draft against the run before publication. No wallet data belongs in these
checks. Existing package identities and API 29 must survive upgrades.
Test stale tags, wrong versions and draft pre-release flags. On mismatch
withhold publication and retain verified artifacts for investigation.
Checks cannot prevent a compromised administrator from changing policy.

### Product labels and local exposure

The launcher, standard notification title and wallet header identify ANON
or NERO. An observer can distinguish the installed products. Stealth mode
keeps neutral wallet and notification titles, but cannot hide the installed
app from Android. Never include a profile or wallet identifier in the label.
Keep application IDs, signing identities and the shared JNI namespace intact.
Check both flavors in each locale and with stealth enabled in device CI.
If labels cross flavors, withhold release and revert the resource mapping
and label consumers together.

## Clipboard cleanup

A copied address, transaction identifier or signature can link activity across
profiles. A clipboard provider may deny reads or writes, replace a clip, or
retain history. An exception while locking must never prevent background
lock or interrupt wipe. Keep the existing explicit clear on lock, profile
handoff and wipe. For timed cleanup, use a random single-copy marker in
description extras, never a wallet value, profile name or reusable device
identifier. The marker is visible to clipboard readers. It authorizes no
wallet operation. Read only the description for expiry. Android offers no
atomic conditional clear, and focus loss, process death, stripped metadata
or clipboard history may leave data behind. Verify denied access, recopy,
replacement, expiry and lock on API 29 and 33+. No persisted format changes.
On regression disable affected copy actions until cleanup is safe.

## Account-specific message signing

A message requester could link the primary wallet to another account if the
signer silently selects account zero. Bind the exact UTF-8 message and the
displayed account address to PIN approval. Pass both through the private
JNI call to wallet2, reject missing addresses and watch-only signing, and
verify the result for that address before display. A valid signature alone
does not identify the person or prove spending authority. Check account 0
and a nonzero account, a changed message, profile switch and lock during
approval on both ABIs. This changes a private method descriptor, so ship
the Kotlin and native code together. If interoperability fails, withhold
signing rather than retrying with an implicit address.

### Output and history refresh

Concurrent sync and user actions can invalidate borrowed native rows while JNI copies
them, or apply a stale freeze request after a switch. Protect transaction metadata
and input selection by sharing one wrapper per wallet, serializing each snapshot
through conversion, and requiring the displayed wallet, account and unique unspent
output before mutation and on readback. A wrong flag can permit unwanted input
linkage. Keep keys, amounts and row counts out of diagnostics. No persisted format,
wallet2 selection rule or network path changes. Serialization does not prove that
every native caller respects close or that a failed store rolled back the flag.
Use disposable wallets on both ABIs in CI to race refresh, switch, close, lock and
freeze, including duplicate keys and storage failure. On a mismatch stop distribution,
reopen the test wallet to inspect persistence and revert the wrapper change as a unit.

### Multi-recipient preparation

A delayed click can cross a profile or account transition and associate recipients
with the wrong wallet. Capture the displayed owner before dispatch, pass its
major index explicitly to wallet2 and withhold navigation on stale ownership or
draft replacement. This adds no saved identifiers or transaction format changes.
Identity checks alone cannot serialize all pending native handle users. Race
lock, close, transport replacement and account changes during construction and
export in CI. Check the reviewed amounts and order on a private test network.
If ownership differs, stop distribution and discard the draft before retrying.

## Native LWS trust and recovery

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

For upgrades to 2.4.0, reject an enabled light wallet record that lacks an
explicit host, port or TLS setting. A missing field must never direct the view
key to a default service. Test deletion of each field in both profiles.
Keep NERO key image imports restricted to trusted full nodes. On restoration
extend local address labels only after checking ownership within the fixed
window. Cross-account notifications must exclude change. Check these cases
with synthetic wallets before permitting distribution.
