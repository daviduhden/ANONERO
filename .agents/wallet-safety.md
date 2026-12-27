# Wallet safety checks

Apply these requirements before changing any wallet, network, UI or secret boundary. Pair them with the [engineering review](engineering.md) and the [threat model](../docs/security/threat-model.md).

## Anonymity, privacy, and security invariants

These are non-negotiable. A change that weakens one requires an explicit decision and
documentation, not a local workaround. The conceptual priority is anonymity, then privacy,
then security; when they conflict, do not silently trade one for another: stop and report.

1. **Anonymity is the primary design goal.** Minimize linkable identifiers, observable
   metadata, correlation surfaces, and unnecessary trust in third parties. Do not add
   tracking, persistent identifiers, or network paths outside the selected transport.
   Document residual linkability and never claim guaranteed anonymity.
2. **Fund safety is non-negotiable.** Prefer refusing an operation to guessing. Fail
   closed on missing keys, missing proxies, failed wallet init, failed login, or unknown
   transaction state.
3. **Protect seeds and keys.** Keep seed and spend material within the
   approved wallet, recovery, backup and display flows. Share a private view
   key only through explicit view-only transfer or approved LWS login.
   Never log secrets, persist them in plaintext, or put them in intents,
   clipboard, notifications, crash messages, navigation arguments,
   saved state, or test fixtures.
4. **The spend key is only present when the wallet is unlocked.** Background sync must
   not expose spend capability; a light-wallet lock closes the native wallet and requires
   a fresh authenticated open when background sync cannot remove spend capability. The
   lock screen must remain above the UI until `stopBackgroundSync` or that fresh open
   succeeds, consume Back/pointer input, and hide the underlying subtree from
   accessibility. Dialog windows and sheets must close and clear drafts on lock. Seed
   confirmation cannot be skipped when seed loading fails.
5. **Transport is explicit and fail-closed.** Embedded Tor is the default and preferred
   path. The allowed transports are embedded Tor, external Tor (Orbot/InviZible),
   external I2P (i2pd/InviZible/official I2P Java), a custom SOCKS5 proxy, and the user-selected system
   VPN. Tor, I2P, and custom-proxy modes require the configured proxy and must never
   fall back to direct clearnet. Only system VPN can clear the proxy for a connection. It requires an
   active `TRANSPORT_VPN`, uses clearnet nodes, and must fail closed when the VPN is
   absent or lost. LWS uses the same selected transport: Tor modes reach `.onion`,
   I2P modes reach `.i2p`, system VPN reaches clearnet, and a custom proxy reaches the
   network the user explicitly chose. An LWS destination whose network does not match
   the selected transport is rejected; there is no cross-transport or clearnet fallback.
   A non-loopback custom SOCKS5 proxy requires TLS for LWS and RPC because SOCKS5 does
   not encrypt the device-to-proxy payload.
6. **LWS is untrusted.** Keep `setTrustedDaemon(false)` before and after login. Only
   the public address and view key may serve as wallet credentials.
   Review transaction submission, decoy and coverage requests for linkability. Enabling or changing a server requires
   consent bound to the saved baseline and approved configuration; disabling preserves
   the saved endpoint, and strict IPv4/IPv6 hosts are normalized before storage.
7. **Profile isolation.** Main and decoy wallets have separate files, Keystore secrets,
   PIN hashes, passphrase hashes, restore heights, LWS settings, transport settings and
   active RPC endpoint keys. Never read, copy, back up, or wipe the other profile
   implicitly. The saved node catalog, logs, cache and Tor state directory remain
   device-scoped and are documented limits.
8. **Encryption stays authenticated.** V4 backups retain the ANONBAK2 AEAD format. Do not
   write new data with the legacy unauthenticated CBC format. Do not lower KDF
   iteration counts or key sizes. A plaintext backup archive may exist only in the
   transient `tmp_backup` directory and must be purged at startup.
9. **JNI boundaries are hostile.** Validate nulls, lengths, handles, and exceptions.
   Never let a C++ exception cross into Kotlin. Never expose raw pointers to UI code.
10. **Secrets stay out of logs.** `Timber` output is persisted and shareable. Never log
   seeds, passphrases, PINs, wallet passwords, Keystore material, node credentials, or
   full addresses/amounts in sensitive paths.
11. **No silent downgrade.** A failure in Tor, Keystore, backup authentication, or
    transaction review must surface as an error, not as a less private or less safe
    mode.

### Required anonymity review for every feature

Before implementing any new feature, answer: (1) what additional information does it
reveal; (2) can it link identities, connections or activities; (3) how can that exposure
be reduced without harming fund safety? Record the answers for new/changed boundaries.
Persist only reviewed fixed diagnostic events. LWS configuration/consent, transport
selection and active RPC endpoint keys are per profile: MAIN keeps legacy keys; DECOY
uses separate `decoyLws*` and `decoyNetwork*` keys, disabled/default embedded Tor, and
never inherits MAIN's proxy or node selection. Shared node catalog, cache, logs, Tor
directories and external providers do not provide per-profile circuit isolation. See
`docs/security/threat-model.md` for implemented controls, threat models, regression
requirements and remaining boundaries.

## Compatibility guards

- Signed-file relay is disabled in both ANON and NERO. Resume it only when wallet2 can
  validate actual outputs, fees, payment ID and change against the reviewed payment and
  submit the same validated object. Include substituted and multi-transaction fixtures in
  CI. Exported signed files are for external broadcast; label the UI accordingly. The Kotlin
  native declaration stays private and the static boundary check rejects application
  call sites.
- V4 archives require an independent password. Keep the seed passphrase for
  wallet identity, and never retry a PIN after a v4 seed credential failure.
  Preserve v1–v3 restore and the ANONBAK2 envelope. Test both v4 copy types.

### Wallet lifecycle contracts

The managed slot stays reserved through native close and profile deletion checks
both managed and auxiliary ownership. Never treat the absence of a visible
wallet during close as authorization to reopen or delete its files.
Auxiliary wallets remain owned until native close explicitly succeeds. Use the retained
registry and its deletion guard; never discard a failed-close wrapper, delete its backing
files/credentials or publish backup/decoy success first. Backup export rejects NERO and
DECOY before accessing MAIN scratch state. Native output/history conversion is atomic:
failed allocation/conversion must raise an error, never expose a partial successful list.
JNI checks compare Kotlin declarations with native source types, four model
constructors and four callbacks. Generated descriptors, linkage and native lifetime
still require CI and device review. Acquire managed ownership before configuring
background sync and reject mismatched watch-only status. Legacy proxy onboarding uses the common
transport editor.

Never infer a local LWS from a SOCKS destination. Cleartext clearnet LWS is
limited to loopback in system VPN mode; `localhost` normalizes to `127.0.0.1`.
Remote custom proxies require TLS; malformed/whitespace hosts and invalid transport
configurations are rejected before persistence or compatibility checks.
Direct authorization requires successful VPN monitoring and retries registration
only on a later authorization. Compare the latest saved profile before reusing
consent. Pending payment rows must match the request supplied to JNI, including
order, account and amounts. Imported signing summaries take precedence over routes.

For outbound wallet activity, reject stale profile or transport snapshots after
proxy acquisition. Refresh callbacks must keep an offline wallet offline and must
have a current ready transport before reconnecting. Compare route identity rather
than node-selection preferences when reusing an applied route; clear applied and
recovery state under the transport lock on failure. Serialize embedded-Tor actions
and tag listener publications with a run token; reject stale callbacks and reapply
a restarted endpoint only for the captured wallet/profile/config/LWS snapshot.
Validate embedded listeners as loopback with a valid port, confirm daemon-off on
stop, fail startup/timeout closed, keep the daemon-may-be-running guard and queue a
confirmed stop after a partial start, and stop embedded Tor on failed wallet startup.
Clear in-memory Tor event logs on start, stop, dispose, profile change, wipe and UI
lock; finish diagnostic clear/export cleanup across cancellation.
Publish the lock overlay and clear clipboard/cache/route drafts before waiting on the
wallet network and transport locks; serialize backup export with the wallet network
lock and reject a blank recovery seed. Failed LWS commits leave LWS disabled while
restoring previous endpoint fields; failed node commits restore each key's presence
and value. Network-setting failures revoke the applied route and clear native/UI
daemon trust. The receive screen issues a fresh subaddress when opened or requested.
Serialize wallet open, wipe, transport changes and reconnects through the wallet
network lock; clear native and UI daemon trust and sync state on failure.
Single-recipient and multi-recipient construction and unsigned export bind the
displayed wallet, profile and account through the exact pending wrapper; reject
and dispose failed native pending objects before publishing them, refresh wallet
state after successful QR imports, preserve an existing draft when an unsigned import
fails validation, and keep signed-file relay disabled in both builds. QR imports and
exports serialize with wallet lifecycle operations, cap payloads (2 MiB for animated QR),
and remove scratch files on every exit path. Use the versioned view-only key payload
codec (`NeroKeyPayloadCodec`) and reject unsupported versions or malformed keys; restore
previews must not display seeds or node credentials. Wrong-typed preferences cannot crash startup or grant network/view-key
authority: LWS loads disabled, transport blocks the route, credential hashes do not
match, corrupt PIN throttles stay locked, and stealth redaction stays enabled.
Transport/LWS writes share the wallet network lock. Backup validation distinguishes
unauthenticated legacy v1 CBC from authenticated ANONBAK2 v2/v3 and v4, validates and
untrusts restored nodes, and persists a legacy active node only when current transport
and TLS policy accepts it. Profile removal clears legacy as well as current wrapped-key
references and only the active profile's LWS/transport/active-node keys.

A background-sync fault must require a fresh PIN-authenticated wallet open, clear
sensitive lock state and pending drafts, and keep the lock overlay until the Main-thread
handoff and session sanitation complete. Route pending-draft disposal through the
WalletState seam installed by AnonWalletHandler so pure JVM fault tests do not load
WalletManager or the native wallet library. Fresh unlock runs on the process-owned wallet
scope rather than a composition scope. NERO Send/Pay to Many must reach the
unknown-key-image preflight before enforcing a view-only balance, then resubmit from
refreshed state after import. Clearing the onboarding host must remove profile-scoped
node keys instead of silently reconnecting to a previously saved node, and a saved
transport without a compatible node must remain offline until a node is added or
selected. Receive must preserve its displayed subaddress across lock and recreation;
backup readers bound input/decrypted bytes and retry staged plaintext cleanup on discard;
LWS failure rollback restores the complete saved endpoint; node rollback restores key
presence; decoy creation/duress changes use synchronous submission latches and retain an
unacknowledged seed across lock/recreation until acknowledged.

### Account-scoped operations

Capture WalletState.accountOwner before dispatch. Recheck isCurrentAccount
before using or publishing account data. Never default an absent signing
address to account zero. Ensure one wrapper per native history or output
collection and serialize refresh through conversion. Review pending handle
lifetime independently of account checks. Clipboard expiry may inspect its
one-copy marker, never a later clipboard payload.

### Native light wallet contract

Keep the scan origin and provisioning window independent of local activity.
Never accept a pending import as a completed scan. Recheck the authorized
profile, proxy and exact URL around login. A snapshot requires matching heights,
owned outputs, consistent totals and current authorization. Hold the snapshot
lock before transfer locks and release both before callbacks. Keep the
[client contract](../docs/architecture/light-wallet-server.md), native fixtures,
localized disclosure and pins synchronized. Require live ARM interoperability
and routing evidence separately from the isolated codec job.
