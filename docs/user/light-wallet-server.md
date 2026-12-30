# Use a Light Wallet Server

Light Wallet Server (LWS) mode is **optional and experimental** in ANON
and NERO. A server scans the blockchain for your wallet. To keep your
private view key on your devices, use a [full node](networking.md).
These steps follow [version 2.4.0](../reference/release-history.md).
The [development changes](#changes-in-development) are unpublished.

## Decide before sharing a view key

Login sends your public address and private view key to the selected
operator. Even a failed login may have reached the server. Later scan
requests can send the key again. The operator can link incoming payments,
amounts and approximate times. It can also observe requests for decoy
outputs and signed payments submitted through it. It may see your IP
address depending on the route. Tor cannot hide the address or view key
you give the server.
Using one operator for both profiles can link them. Switching to another
server can give a second operator access to the same payment history.

Prefer a server you control. The view key alone cannot sign a payment.
Signing stays on the spending wallet. Never give the operator a seed, PIN,
passphrase or private spend key. Disabling LWS cannot revoke an already
disclosed view key. Read the [security model](../security/threat-model.md).

### If this installation held another wallet

On a fresh installation LWS starts off. A successful profile removal
normally clears its settings. In 2.4.0, if setup accepts a new wallet
while old service settings remain, that wallet can use an earlier
approval in the same profile. The previous operator could receive the new view
key at startup. This applies to the main wallet and the decoy.

Keep the device disconnected while checking the profile, saved server
and route. If you cannot establish which settings will apply, stop
and use a fresh, trusted installation for recovery. Preserve the old
installation and your [recovery material](backups.md).

## Check server compatibility

The client targets monero-lws v1.0.6. Ask the operator whether registration,
a free full scan from height zero and **16 accounts with 256 addresses each**
are supported. The server must allow all 4,096 addresses and approve the
import. The upstream default allowance is zero. A general compatibility
claim is insufficient. See the [native client requirements](../architecture/light-wallet-server.md).

Use a full node for a wallet beyond this range, for coin control or to
import key images. For example, a wallet with 17 accounts exceeds the
requested range even if each account has only one address. If you have
not restored all your subaddresses, check history against a full node
before relying on the balance.

## Enable or change servers

**Before first use**, review [the setup connection](wallet-setup.md#choose-how-the-wallet-connects).
NERO requires a full node and can contact it before you reach LWS
settings. Use a trusted operator for that first connection. ANON can
leave **Node** blank. Enter the LWS host only in the LWS settings.

1. Check the active profile and [route](../architecture/network-transport.md#choose-a-route).
   Each profile has separate settings. Check for [earlier approval](#if-this-installation-held-another-wallet)
   before connecting.
2. Open **Settings → Light Wallet Server (LWS)** and turn on **Use LWS**.
   Enter just the host in **LWS host**. Leave out the scheme, port and
   path. Enter the port separately and set **Use HTTPS/TLS** to match
   the service. Apply the same [TLS rules](networking.md#change-route)
   as for nodes. Through SOCKS, loopback can refer to the proxy device.
3. Tap **Save**. Enabling LWS or changing an enabled endpoint opens
   **Send view key to this LWS?** Compare the exact host, port,
   transport and TLS choice with the operator's details. Cancel if
   anything differs. **Confirm** authorizes disclosure to that endpoint
   for this profile, including subsequent logins.
4. Wait for the saved message. To restart, return to the transaction
   screen, press Android Back and choose **Exit**. Reopen the app
   and unlock. A lock screen alone can leave a session open. Check
   **Settings → Network & Nodes** for the selected route and LWS
   connection. A pending restart message means the saved mode has yet
   to take effect. Wait for the scan to catch up before relying on
   the balance.

**Treat confirmation as permission to connect.** Switching between a
full node and LWS requires reopening the wallet. If the wallet is
already in LWS mode, tapping **Apply** in **Network & Nodes** can
contact the newly approved server before a restart. Changing to
another compatible route can also reconnect to the saved server
without asking again.

### Switch to a different network

For example, to move from an onion server to an I2P server, the
new server must match the new route. An enabled onion server can
prevent the route change. Keep the device disconnected while changing
both settings so it cannot contact an old node in between.

1. Turn off **Use LWS** and **Save**. Leave the wallet open.
2. In **Network & Nodes**, select the compatible provider and check
   the proxy fields. Tap **Apply**. A restart warning can appear
   after the route is saved. Verify the saved selection. If you
   cannot confirm it, stop and stay disconnected.
3. [Enter and approve the new server](#enable-or-change-servers).
   Check the host, port, TLS and provider before allowing any
   connection. Exit and reopen with the intended provider available.
   Verify the active session before using the balance.

## Recover or return to a full node

- **Registration or import pending.** Confirm approval with the operator
  without sending private data. Reopen and authenticate after approval.
  Login failure leaves the wallet offline.
- **Scan incomplete.** The server can lag the chain. An invalid reply,
  missing output or oversized response can stop synchronization. A failed
  scan is never evidence of a zero balance.
- **Return to RPC.** A saved node can reconnect on startup. It may
  be hidden while LWS is active. Disconnect the device, check automatic
  selection, disable **Use LWS** and tap **Save**. Exit and unlock
  again. Verify the node and credentials or [choose a node](networking.md#select-a-node-and-check-trust)
  before allowing network access. If unsure, stay disconnected.
  Disabling LWS keeps the server details. Re-enabling asks again.
- **Save failed or settings are missing.** Keep the device disconnected
  while checking the saved settings and intended operator. Version 2.4.0
  can read incomplete or invalid LWS settings as disabled, which may
  allow a saved full node to reconnect on startup. A failed login to
  a valid LWS leaves the wallet offline. Do not approve a different
  server to test connectivity.

If payment submission was interrupted, [check its status](troubleshooting.md)
before attempting another payment.

## Changes in development

The [current source](../architecture/network-transport.md#light-wallet-server)
uses **Review server and access** before confirmation. If the app
reports incomplete or invalid LWS settings, it blocks both connection
modes. Check the current profile and choose one of these actions in
**Settings → Light Wallet Server (LWS)**.

- To use a full node, check the intended RPC operator and choose
  **Save with LWS off**.
- To use LWS, turn on **Use LWS**, verify the server, port, route and
  TLS choice, then review and confirm the disclosure again.

After saving, restart and check the active connection. If saving
fails, keep the device disconnected until you can verify the settings.
