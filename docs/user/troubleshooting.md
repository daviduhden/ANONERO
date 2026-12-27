# Troubleshoot without exposing wallet data

If you suspect a payment already went through, check its status before
creating another one. If recovery is uncertain, keep the current app,
wallet files and backups intact.

## The wallet stays offline

Open **Settings → Network & Nodes** and find the first check that fails.

| What you see | What to check |
| --- | --- |
| Stopped or unavailable | Check that the selected Tor, I2P or VPN provider is ready. |
| Ready but RPC disconnected | For a full node, check the active node, port, credentials and TLS. |
| No saved nodes for this network | [Add a compatible node](networking.md#select-a-node-and-check-trust) for the selected route. |
| Restart required | Restart, unlock and check the active [LWS configuration](light-wallet-server.md). |

### Restore the intended connection

1. Check the active profile and **Settings → Network & Nodes**. Look for
   a pending LWS restart, an incompatible node or an empty node list.
   An intentionally offline ANON signer should stay disconnected.
2. Check the [route and destination](networking.md). Start any external
   provider, verify its SOCKS5 listener or VPN coverage, then reapply the
   settings. Check the node host, RPC port, TLS and credentials separately.
3. If LWS is enabled, restart after saving changes. Confirm server
   approval and [scan requirements](light-wallet-server.md). Selecting a
   different node cannot repair an active LWS session.
4. If the route is ready but the wallet remains disconnected, reopen and
   authenticate. Do not disable TLS, use an unknown server or send a view
   key as a diagnostic step.

## A payment or balance is missing

Check the wallet address, profile and account. Wait for synchronization
and use **Refresh** in the transaction menu. Check pending transactions,
locked or frozen outputs and fees. NERO may need [fresh key images](offline-signing.md).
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

A timeout, crash or failed refresh can occur after a transaction has been
accepted. Keep any transaction identifier private. Restore the original
connection, synchronize and check outgoing history for the same payment.
If you used an external broadcaster, check its result too. Do not repeat
the payment or sign a replacement while its state is unknown. A public
explorer can link the lookup to your connection.

## Unlock, restore or upgrade failed

- **PIN rejected.** Check the profile and wait through any delay. Avoid
  repeated guesses. A PIN cannot regenerate the signing keys. If you
  have a backup, check [which PIN the copy requires](backups.md#identify-the-credentials).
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
  that screen and the [exchange limits](offline-signing.md). Do not
  upload wallet QR codes to a decoder.

## A notification still shows wallet activity

Check **Settings → Stealth mode** and move the screen out of view. Android
can delay or reject an update. The service retries while running. Earlier
notices can remain in another app's history. Review [device privacy](privacy.md)
before relying on a shared device.

## Ask for help privately

Record the app name and version, Android version, broad route type and
the step that failed. In **Settings**, tap the app version to open logs.
Inspect diagnostics before sharing. Even timestamps rounded to the minute
can reveal activity. Stealth mode suppresses new log entries.

Never include a seed, passphrase, PIN, backup, wallet key, QR code, address,
payment identifier, exact amount, bridge address or proxy credentials.
Follow the [security policy](../../.github/SECURITY.md) for a suspected
vulnerability or tampered APK.
