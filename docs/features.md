# Wallet features

ANONERO's primary goal is anonymity, with privacy and security as required
supporting pillars. Choose **ANON** to create a wallet, sign payments, or use an
offline signer. Choose **NERO** to follow a wallet on a networked device without
giving that device the spend key. Both apps support Android 10 and later on ARM
devices with `arm64-v8a` or `armeabi-v7a`. They use separate application IDs and
store their data separately. Features below reduce specific exposures; none
guarantees anonymity or security.

## Choosing a wallet

| Flavor | Application ID | Capability |
| --- | --- | --- |
| `anon` | `dev.uhden.anon` | Full wallet: spend, accounts, decoy provisioning, encrypted backup |
| `nero` | `dev.uhden.nero` | View-only: watch balances/history, build and export unsigned transactions; no spend key, seed display, decoy provisioning, or backup export |

The release apps use Monero mainnet. For development, the debuggable
`stageNet` build adds `.stagenet` to the application ID and uses stagenet.

## First run and wallet provisioning

Wallet setup depends on the app and the recovery material you have.

- **Create a wallet in ANON.** Generates a Polyseed wallet, requires a passphrase, sets a PIN, and
  stores a random Keystore-wrapped wallet password. The PIN never encrypts the wallet.
- **Restore ANON from seed.** Accepts 16-word Polyseed and 25-word legacy mnemonics, normalizes
  Unicode separators, validates word count/height, and passes the mnemonic to wallet2.
- **Restore from encrypted backup.** Selects a backup, decrypts it, validates the archive
  layout, credential version/envelope and network, previews the metadata, and rebinds the
  restored files to this device. Extraction blocks duplicate submits and outside dismissal
  while in progress.
- **Set up NERO from keys.** NERO imports an address and private view key and creates a
  view-only wallet using the restore height supplied in the payload.
- **Node selection.** Automatic selection and the trusted-node preference are off by
  default; a saved node is never silently replaced after an incompatible transport
  change. Newly added nodes are not marked trusted.
- **Node/proxy setup.** Configures a daemon or LWS endpoint and the network path before the
  first sync. Embedded Tor starts only after wallet authentication when it is the selected
  transport; external Tor and I2P providers must already be running on a loopback
  unauthenticated SOCKS5 port, while custom SOCKS5 may use a remote numeric address;
  all proxy inputs expect an unauthenticated SOCKS5 port (not HTTP/SAM/control).
  Switching provider modes keeps drafts separate so an old endpoint is not silently
  reused. Malformed node ports, trailing-dot hosts and numeric lookalikes such as
  `0x7f.0.0.1` are rejected instead of silently replaced or passed to DNS. Clearnet nodes
  require TLS except direct loopback in system-VPN mode; a remote custom SOCKS5 proxy
  also requires TLS. Node selection requires the wallet's Monero network, onboarding
  preferences stay profile-scoped and preserve the saved scheme/TLS value, and node
  credentials are committed durably with rollback before onboarding continues.

`RestoreTarget.requireEmpty` blocks a new MAIN wallet when files, a wrapped secret, or
credentials already exist. It refuses symlinked or partially present targets rather than
overwriting them.

## Home, accounts, and subaddresses

- The app starts at the lock screen unless the managed wallet is already open and
  healthy. Reopening a wallet resets the active account, sync state, and shortcuts.
- **Accounts** are subaddress accounts inside one wallet file, not separate wallets. The
  active account controls balances, history, coins, and transaction construction.
- **Subaddresses** are created on demand with labels. The receive screen issues a fresh
  subaddress by default; the + action requests another and does not intentionally reuse old ones.
- **Receive** displays the active account/subaddress, supports QR display, and copies
  addresses through `SecureClipboard`.
- **Transaction history** shows incoming/outgoing/pending transactions, confirmation count,
  notes, and details. Notes are stored through wallet2 and reloaded with history.

## Sending and coin control

- **Send** builds a wallet2 pending transaction for a single destination. It can sweep all
  spendable outputs or use selected UTXOs.
- **Pay to many** builds one wallet2 transaction set with multiple destinations and exact
  atomic amounts. The app checks the submitted list again before preparing the
  payment, blocks duplicate preparation, and masks totals when amounts are hidden.
  ANON broadcasts the reviewed set; NERO builds and exports it unsigned after the
  key-image exchange described below.
- **Amounts** for both single and multiple recipients must be positive decimals
  with at most 12 decimal places. The app rejects invalid or overflowing amounts
  before constructing a payment.
- **Payment URI metadata.** Standard Monero `monero:` URIs accept `tx_amount`,
  `tx_payment_id`, `recipient_name` and `tx_description`; `payment_id` is accepted as
  a documented compatibility alias but both parameter names together are rejected.
  Single sends support only 64-hex long payment IDs, bind the requested payment ID to
  pending review, and display wallet2's imported payment ID. Multi-recipient sends
  reject a scanned URI with a payment ID instead of silently dropping it.
- **Coin control** lists unspent outputs, supports freeze/thaw by output public key, and
  passes selected key images to wallet2 for construction. The app checks the
  refreshed output status after freezing or thawing. If a selected output is
  missing, spent, or frozen, a single payment cannot silently use other coins.
- Pay-to-many reduces the number of transactions but links its outputs in one set. Coin
  control can reduce unintended input linkage only when used correctly; a poor manual
  selection can worsen linkability. Neither is an anonymity guarantee.
- **Review** compares pending recipients, account and amounts with the construction
  request and wallet2 total. It displays the fee and total separately. For
  imported unsigned transactions, rows come from wallet2's `confirmationMessage`; parsed summaries
  also show change, transaction count and minimum ring size. If parsing fails, the raw sentence is shown. The advisory destination/amount getters are
  not used as a review source.
- **Broadcast** commits a pending transaction in ANON. The UI does not
  return to the filled send form after a successful broadcast. A later refresh
  error leaves the successful payment status intact.

### View-only sending

NERO has no spend key. Its flow can build an unsigned single- or multi-recipient
transaction (importing outputs and key images when needed) and export it over QR/UR.
Signed-file relay is disabled in both builds until wallet2 can bind the signed payload
to the reviewed payment. ANON can sign an imported unsigned transaction and export the
signed file for external broadcast, but the app cannot submit that signed file itself.

## Airgapped QR/UR exchange

The airgapped flow uses the UR registry types in `AnonUrRegistryTypes`:

| Type | Purpose |
| --- | --- |
| `xmr-output` | Export/import outputs |
| `xmr-keyimage` | Export/import key images |
| `xmr-txunsigned` | Export/import an unsigned transaction |
| `xmr-txsigned` | Export a signed transaction from ANON |

`QRExchangeScreen` renders animated UR QR codes; `QRScanner`/`URQRScanner` assemble
fragments. QR payloads are bounded to 2 MiB, animated QR fragmentation is preflighted, and
non-regular or symbolic-link scratch files are rejected. Larger or unencodable exports
remain file-only, display the fallback message, and disable the QR confirmation CTA until
file export is chosen. Imported files use the exact names in `AnonConfig`, are removed after
success/failure/cancellation, and are cleared at lock, startup, wipe, or by
`AnonConfig.clearSpendCacheFiles`. Scanning a recipient field in pay-to-many accepts only
plain payment URIs; UR types are rejected before any wallet import. The ANON-to-NERO
view-key QR payload uses a versioned, validated codec and rejects unknown fields or
malformed keys. The restore-from-keys form clears its inputs when it leaves composition.
Restore previews omit seeds and node credentials and show only truncated identity metadata.

Airgapping keeps signing keys away from the networked device and can reduce key-exposure
and identity-correlation risk when the workflow is disciplined. It does not hide on-chain
data, the eventual broadcast path, or a compromised signer/recipient.

## Message signing and verification

`SignVerifyScreen` uses wallet2's `signMessage`/`verifySignedMessage`. The message is encoded
as UTF-8 in Kotlin before crossing JNI so non-BMP text is signed exactly as displayed. A
successful check can cover a view or spend key. It cannot establish personal identity,
spending authority or the truth of a message. ANON displays the active account's
index-zero address before PIN approval and verifies the result against that address
before offering a copy. Changes to the message, account or wallet invalidate the request.
NERO only verifies messages.

## Backups

- Only ANON’s main profile can export a backup. Export packs the wallet copy
  and `anon.json` in the `ANONBAK2` authenticated encryption envelope.
  Version 4 requires an independent password. The enclosed wallet uses its seed
  passphrase or retains its legacy PIN. Keep the archive password separate
  from the seed passphrase. You need the archive password to decrypt the file
  and the wallet credentials to restore it. Restore also reads versions 1 through 3.
- The archive reader checks the flat layout, rejects duplicate names and traversal,
  and writes regular files in fresh staging without restoring entry attributes.
  On extraction failure it attempts to remove the staging tree.
- The backup preview shows network/height/truncated address metadata and no seed or node
  password; a network mismatch aborts the restore. Backups record the account-0 primary
  address so restoration still validates when another account was active at export time.
- A restored wallet is re-keyed to a fresh device secret and bound to the new PIN. A failed
  bind targets only MAIN for cleanup and preserves a configured decoy. Node
  settings apply only after a successful bind. The app retains recovery files
  if it cannot confirm that a wallet has closed.

Backups protect wallet data at rest. They do not change on-chain privacy or network
anonymity, and a weak archive password weakens protection of the file.

## Network connections and synchronization

- **Embedded Tor** is the default. The wallet waits for a SOCKS endpoint and fails closed if
  it does not appear. The daemon restarts after an unexpected stop while wanted.
- **External Tor** (Orbot or InviZible Pro) and **I2P** (i2pd, InviZible Pro, or the official I2P for Android app) use a
  user-configured local SOCKS5 endpoint. Ports are not assumed: the UI asks for host and
  port. Tor modes require `.onion` nodes. I2P modes require `.i2p` nodes.
- **System VPN** uses clearnet nodes only while Android reports `TRANSPORT_VPN`. It never
  starts embedded Tor and never falls back to direct traffic when the VPN disappears. It is
  not network anonymity; it shifts trust to the VPN operator and does not prove per-app
  routing or leak-free DNS.
- **Custom SOCKS5** requires an explicit destination network (clearnet, `.onion`, or
  `.i2p`); a generic proxy is not assumed to provide Tor/I2P anonymity.
- **Full node** mode connects wallet2 to a Monero daemon over the selected path. The daemon
  is marked trusted after initialization for full-node data.
- **Light Wallet Server (LWS)** is optional. Host, port, and TLS scheme are stored separately; the
  destination must match the selected transport network (`.onion` on Tor, `.i2p` on I2P,
  clearnet on system VPN or an explicit custom-clearnet proxy). Clearnet LWS requires TLS
  except for loopback in system VPN mode; a remote custom SOCKS5 proxy also requires TLS.
  Hosts accept strict IPv4, strict IPv6 (bracketed in URIs, normalized without brackets
  for storage), DNS names, and `.onion`/`.i2p`. The server receives the public address
  and view key and is kept untrusted before and after login. Enabling LWS or changing the
  server requires consent bound to the saved baseline and approved server for that
  profile. A decoy starts with LWS disabled. Disabling preserves the saved endpoint.
  Toggling LWS or changing its endpoint takes effect on restart. A transport change
  reapplies the endpoint through the same `TransportController` path after compatibility
  validation. LWS sync height may legitimately trail the chain.
- **Offline signer** mode applies when ANON has no node host and LWS is disabled. It does not start network
  synchronization and is intended for airgapped signing.
- **I2P for Android** requires you to create an I2PTunnel SOCKS client tunnel.
  The app can detect `net.i2p.android` even when its tunnel is stopped.
- **Network & Nodes** exposes transport, proxy, automatic/manual node selection, active
  node, node network, LWS status, connection state, and anonymity/privacy/security
  warnings. A stored preference with an unexpected type cannot authorize a route or
  LWS login: transport acquisition fails closed and LWS stays disabled until a valid
  configuration is saved.

## Anonymity, privacy, and coercion features

ANONERO's primary product goal is anonymity. The features below contribute in different
ways; they are not interchangeable and none is an anonymity guarantee.

| Feature | Primary contribution | Limits |
| --- | --- | --- |
| Tor/I2P transport | Network-path anonymity | Traffic correlation, endpoint compromise, service metadata |
| System VPN / custom proxy | Trust shift; may hide IP from the destination | Not anonymity; VPN/proxy operator sees the connection |
| No intentional subaddress reuse | Reduces on-chain linkability | Wallet behavior and external identity links remain |
| Coin control / freeze-thaw | Avoids unintended input linkage | User must understand selection; not automatic |
| Airgapped signing | Keeps keys off networked devices | Does not hide on-chain data; workflow discipline required |
| LWS | Faster scanning; optional external index | Server sees address/view key and incoming metadata |
| Stealth mode | Local visual/notification exposure | Not network anonymity; root/accessibility can defeat it |
| Decoy wallet / duress PIN | Coercion and physical-access mitigation | Not plausible deniability or network anonymity |
| Secure wipe | Reduces residual local data | Cannot erase backups, remote copies, or forensic traces |

- **Stealth mode** redacts notification title/body, hides amounts, can auto-lock on
  `onStop`, and suppresses persisted logs. `FLAG_SECURE` is always set regardless of stealth.
  Notification channels are silent and badge-free, and notification content omits exact
  sync heights, block counts and Tor ports. The lock overlay blocks Back, pointer and
  accessibility traversal of the wallet UI, and dialogs or sheets close and clear drafts
  when locked.
- **Decoy wallet** is a separate `anon-alt` wallet with its own Keystore secret, PIN hash,
  passphrase hash, and restore height. It is created from the main profile and cannot be
  configured from the decoy session or the view-only build. If creation stops
  before the wallet closes, use the decoy recovery or removal controls.
- **Duress PIN** selects the decoy profile when entered on the lock screen. A duress PIN
  cannot equal the main PIN; a decoy passphrase cannot equal the main passphrase. PIN
  resolution performs both derivations to reduce timing differences.
- **Secure wipe** requires the seed passphrase, stops the foreground service, closes the
  active wallet, removes only that profile's files/secret/hashes/LWS/transport and active
  RPC keys, resets live route state, waits for embedded Tor to confirm shutdown before
  deleting the shared Tor state directories, cancels stale wallet notifications, resets
  the PIN throttle, and clears shared logs/cache (the shared node catalog only when no
  profile remains). Removing shared Tor state resets Tor for the surviving profile
  without deleting its wallet, credentials or transport preferences. A failed close
  aborts profile deletion. Wiping cannot guarantee that flash storage has erased every
  copy.
- **Secure clipboard** marks copied values sensitive and requests expiry after 60 seconds.
  The timer checks a one-time marker without reading the next clipboard value.
  Android access restrictions, clipboard history or a stopped process may prevent removal.

## Settings and language

In **Settings**, choose the system, light, or dark theme and switch between
English, Spanish (Spain), Russian, and Simplified Chinese. You can also change
your PIN, manage accounts and connections, and view diagnostics. Open
**Receive** to manage subaddresses.

Both notification types request hidden lock-screen content. Stealth mode
also redacts the notification text and suppresses new log entries. Shared
diagnostics contain fixed warning or error messages and timestamps rounded
to the minute. Even a coarse timestamp can reveal
when you used the app.

See the [security model](security-model.md) for what each protection covers
and the [network guide](architecture/network-transport.md) for provider
requirements, including numeric or loopback proxy addresses. A proxy or VPN
setting alone cannot establish how a particular device routes traffic.

### QR import limits

Only a single transaction is accepted in an unsigned import. Multiple
recipients within one payment are distinct from a set of transactions.
Output and key-image imports require a successful store before reporting
success. A failed store may leave an in-memory change. Reconcile wallet
state before retrying. Key-image import needs an active transport and a
trusted full daemon under the pinned wallet API. The operator may observe
spent-status queries. Do not rely on node ranking as a trust decision.
