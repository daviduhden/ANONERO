# Use a Light Wallet Server

Light Wallet Server (LWS) mode is **optional and experimental** in ANON and
NERO. A server scans the blockchain for your wallet. If you want to keep
your private view key on your devices, use a [full node](networking.md).

## Decide before sharing a view key

Login sends your public address and private view key to the selected
operator. The operator can link incoming payments, amounts and approximate
times. It can record connection data and may see your IP address depending
on the route. Tor cannot hide the address or view key you give the server.
Using one operator for both profiles can link them.

Prefer a server you control. The view key alone cannot sign a payment.
Signing stays on the spending wallet. Never give the operator a seed, PIN,
passphrase or private spend key. Disabling LWS cannot revoke an already
disclosed view key. Read the [security model](../security/threat-model.md).

## Check server compatibility

The client targets monero-lws v1.0.6. Ask the operator whether registration,
a free full scan from height zero and **16 accounts with 256 addresses each**
are supported. The server must allow all 4,096 addresses and approve the
import. The upstream default allowance is zero. A general compatibility
claim is insufficient. See the [native client requirements](../architecture/light-wallet-server.md).

Use a full node for a wallet beyond this range, for coin control or to
import key images. If you have not restored all your subaddresses, verify
history against a full node before relying on the balance.

## Enable or change servers

1. Check the active profile and [route](../architecture/network-transport.md#choose-a-route).
   The decoy starts with LWS disabled and needs its own approval.
2. In **Settings → Light Wallet Server (LWS)**, enable the option and
   enter the host and port separately. Set **Use HTTPS/TLS** to match the
   service. Apply the same [TLS rules](networking.md) as for nodes. Through
   SOCKS, loopback can refer to the proxy's own device.
3. Check the exact host, port, transport and TLS choice in **Send view key
   to this LWS?** Cancel if any detail is unexpected. Enabling or changing
   the active server needs explicit consent.
4. Save and restart the app. Unlock and check the active LWS status in
   **Network & Nodes**. Regular node settings are ignored while LWS is
   active. Wait for the scan to catch up before using the balance.

## Recover or return to a full node

- **Registration or import pending.** Confirm approval with the operator
  without sending private data. Reopen and authenticate after approval.
  Login failure leaves the wallet offline.
- **Scan incomplete.** The server can lag the chain. An invalid reply,
  missing output or oversized response can stop synchronization. A failed
  scan is never evidence of a zero balance.
- **Return to RPC.** Disable LWS, save, restart and unlock. Check that
  full-node mode is active, then select a compatible node. Disabling keeps
  the saved endpoint for later use.
- **Save failed.** Reopen settings and check the stored values and active
  status before reconnecting. Do not approve another server just to test
  connectivity.

If payment submission was interrupted, [check its status](troubleshooting.md)
before attempting another payment.
