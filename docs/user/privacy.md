# Protect the wallet on your device

Choose controls for the risk you face. Hiding an amount from someone
nearby has no effect on what a node or [light wallet server](light-wallet-server.md)
can learn. See the [security model](../security/threat-model.md) for limits.

## Lock the wallet and limit previews

1. Set a device screen lock and a separate wallet PIN. To change the
   wallet PIN, use **Settings → Change PIN**. Keep the seed passphrase
   and [backup credentials](backups.md) separately.
2. In **Settings**, enable **Stealth mode** to hide amounts, redact
   notification text and suppress new persistent logs. Check **Auto-lock
   in stealth mode** if you want the wallet to lock when the app stops.
3. Close sensitive screens and tap the **Lock** icon on the transaction
   screen. Verify the wallet is locked before handing over the device.
   Android can keep an app visible during multitasking.
4. Unlock with the appropriate PIN. Check the account and recheck all
   payment details. A lock can discard a draft. Background sync can
   continue without spending access. LWS sessions require a fresh wallet
   open after lock.

The app requests screen capture protection even with stealth off. A
privileged recorder, accessibility service, compromised device or
external camera may still observe sensitive content. Notification timing
and the presence of the app can also reveal activity.

The wallet marks clipboard entries sensitive and requests removal after
60 seconds. Clipboard history, another app or a stopped wallet process
can leave copies. Prefer a private direct QR exchange for sensitive data.

## Set up a decoy in ANON

A decoy is a separate wallet with real credentials and its own funds.
It cannot provide plausible deniability. Someone with access to the
device's files may discover both profiles.

1. From ANON's main profile open **Settings → Decoy wallet & duress PIN**.
   Choose a different seed passphrase and a different PIN from the main
   wallet. NERO cannot create a decoy.
2. Record the decoy seed and passphrase privately before acknowledging
   the seed. Main-wallet backups exclude the decoy. If setup is interrupted,
   inspect the recovery controls before considering removal.
3. At the initial lock screen after a cold start, enter the duress PIN to
   open the decoy. The regular PIN opens the main wallet. Entering the
   alternate PIN during an already open session cannot switch profiles.
4. Check the active profile before receiving or sending funds. Configure
   its route and active node separately. It starts with embedded Tor
   selected and LWS disabled.

The node catalog, logs, cache, Tor state and external providers can link
both profiles. Separate wallet files cannot establish separate circuits.
Before removing the decoy, verify its recovery material or move its funds.

## Wipe only after confirming recovery

**Secure Wipe can permanently remove access to funds.** Verify the active
profile and check its recovery material on a separate trusted device first.
For NERO, confirm that you still have access to the signing wallet.

1. Open **Settings → Secure Wipe**. Read the warning.
2. In ANON, enter the active profile's seed passphrase. NERO asks for
   confirmation without a seed passphrase. Proceed only if you intend
   to remove that profile.
3. Wait for completion. If the operation fails, preserve remaining files
   and assess recovery before uninstalling or clearing Android app data.

Wipe targets the active profile's wallet, keys and connection settings.
It can also clear shared logs, cache and Tor state and reset PIN throttling.
The node catalog is cleared when no profile remains. A surviving profile
may need to reconnect. Wipe cannot erase external backups, clipboard
history, remote records or all traces on flash storage.

## Appearance and language

In **Settings → Theme**, choose the system, light or dark appearance.
**Settings → Language** offers English, Spanish (Spain), Russian and
Simplified Chinese. These guides use the English screen labels.
