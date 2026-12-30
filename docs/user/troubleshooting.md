# Troubleshoot without exposing wallet data

If you suspect a payment already went through,
[check its status](#submission-was-interrupted) before creating another
one. If recovery is uncertain, keep the current app, wallet files and
backups intact. The menu names here refer to version 2.4.0.

## The wallet stays offline

Open **Settings → Network & Nodes** and find the first check that
fails. Before restarting, check the saved [connection mode](../reference/terminology.md#how-a-wallet-connects),
operator and route. Startup can contact a node or disclose your
view key to an approved light wallet server immediately. If unsure,
keep the device disconnected.

| What you see | What to check |
| --- | --- |
| Stopped or unavailable | Check that the selected Tor, I2P or VPN provider is ready. |
| Ready but RPC disconnected | For a full node, check the active node, port, credentials and TLS. |
| No saved nodes for this network | [Add a compatible node](networking.md#select-a-node-and-check-trust) for the selected route. |
| Restart required | [Review the saved server and restart](light-wallet-server.md#enable-or-change-servers). After unlocking, verify the active session. |

### Restore the intended connection

1. Check the active profile and **Settings → Network & Nodes**. Look for
   a pending LWS restart, an incompatible node or an empty node list.
   An intentionally offline ANON signer should stay disconnected.
2. Check the [route and destination](networking.md). Start any external
   provider and verify its SOCKS5 listener or VPN coverage. Check the
   host, port, TLS and credentials before reapplying settings.
3. If you already use a light wallet server (LWS), **Apply** can connect
   to a newly approved server before restart. Verify the destination
   first. Switching between LWS and full-node mode requires a restart.
   Check [server approval and scan requirements](light-wallet-server.md).
   Choosing a different node cannot repair an active LWS session.
4. If the route is ready but the wallet remains disconnected, reopen and
   authenticate. Do not disable TLS, use an unknown server or send a view
   key as a diagnostic step.

## A payment or balance is missing

Check the wallet address, profile and account. Wait for synchronization
and use **Refresh** in the transaction menu. Check for locked or frozen
outputs and fees. Account for the [history display limits](payments.md#read-history-and-add-a-note).
NERO may need [fresh key images](offline-signing.md).
A restore height later than the payment may omit it. Confirm the original
height and recovery details before starting another scan.

For example, if NERO finds a deposit but reports an unexpected available
amount, compare the account and address with the signing wallet. Check
whether the deposit is unlocked and whether NERO has current key images.
Do not spend based on the displayed total alone.

**Resync blockchain** can take time and repeat network requests. Use it
only when the connection is stable and you understand why another scan
is needed. A rescan cannot fix a wrong seed passphrase or a missing key
image. For incomplete LWS history, compare against a synchronized full node.

## Submission was interrupted

**In 2.4.0, Retry attempts another submission immediately.** A timeout,
crash or failed refresh can occur after a transaction has been accepted.
Keep any transaction identifier private. Restore the original
connection, synchronize and check outgoing history for the same payment.
A [zero confirmation count](payments.md#read-history-and-add-a-note)
cannot establish failure. If you used an external broadcaster, check
its result too. Do not repeat the payment or sign a replacement while
its state is unknown. A public explorer can link the lookup to your
connection.

## Unlock, restore or upgrade failed

- **PIN rejected.** Check which app you opened and whether the screen
  asks for the current PIN or a new one. Avoid repeated guesses. After
  five counted attempts, the next check can require a 30-second wait.
  Further attempts increase the delay up to five minutes. A storage or
  Android Keystore failure can also prevent opening the wallet.
  Preserve the installation and check
  [which credentials your backup requires](backups.md#identify-the-credentials).
- **Welcome screen instead of a PIN prompt.** Check the app name and
  [package](getting-started.md#update-an-existing-installation) before
  entering anything. Do not initialize a replacement wallet while you
  are trying to locate the original.
- **Recovery words missing after setup.** Retry on the seed screen if
  offered. If ANON already opens, use
  [Settings → Seed](wallet-setup.md#check-recovery-information) privately.
  Keep the wallet empty until you have a complete recovery record.
- **Restore failed.** Check the [seed and height](wallet-setup.md) or
  [backup format and credentials](backups.md). Preserve any partial
  recovery. Never wipe a working wallet to clear a setup error.
- **Unexpected address after recovery.** Compare primary addresses,
  since **Receive** normally shows a fresh subaddress. Check the wallet,
  network, seed order and original passphrase. A longer scan cannot
  change the wallet's primary address.
- **Android refuses an update.** Check the [package and signing
  certificate](../android-release-signing.md). Keep your existing app.
  Historical package IDs use separate storage.
- **QR rejected.** Check camera permission, the type of QR requested by
  that screen and the [exchange limits](offline-signing.md). If a NERO
  [view-key scan](wallet-setup.md#set-up-a-view-only-wallet-in-nero)
  fails, reopen the form before trying again. Earlier entries may
  remain visible. Never upload wallet QR codes to a decoder.
- **Wipe or decoy removal stopped.** Part of the wallet may already
  have been removed. Keep the remaining files and check your
  [recovery material](privacy.md#wipe-only-after-confirming-recovery).
  Avoid repeating a destructive operation to dismiss an error.

## A notification still shows wallet activity

Move the screen out of view. Check **Settings → Stealth mode** and
Android's notification privacy controls. Android can delay or reject an
update. In 2.4.0, an earlier notification may stay visible during sync.
Other apps may retain earlier notices. Check
[device privacy](privacy.md#notifications-screenshots-and-clipboard)
before relying on a shared device.

## Ask for help privately

Record the app name and version, Android version, broad route type and
the step that failed. In 2.4.0, tap the app version in **Settings** to
open logs. If you are still on the welcome screen, press and hold the
logo. Stealth mode suppresses new persistent app logs.

Inspect diagnostics before sharing. Even timestamps rounded to the
minute can reveal activity. Send only the minimum relevant details.
Clearing local logs cannot remove a copy held by a recipient.

Never include a seed, passphrase, PIN, backup, wallet key, QR code, address,
payment identifier, exact amount, bridge address or proxy credentials.
Follow the [security policy](../../.github/SECURITY.md) for a suspected
vulnerability or tampered APK.
