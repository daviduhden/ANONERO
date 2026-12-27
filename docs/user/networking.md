# Connect to a Monero node

A **route** determines how the app connects. A **node** supplies blockchain
data. An optional [Light Wallet Server](light-wallet-server.md) scans for
incoming payments in exchange for your private view key. Choose the route
and the operator separately.

With a full node, your wallet checks blockchain data locally. The node
can see requests and submission timing. A light wallet server learns
much more. Read [what each participant can observe](../architecture/network-transport.md#what-each-participant-can-observe)
before choosing a provider.

## Start with embedded Tor

1. Leave embedded Tor selected. It starts after wallet authentication.
   You do not need to enter a SOCKS port for this mode.
2. Obtain an onion node's host, RPC port and TLS setting from a source you
   trust. In the setup screen's **Node** field, use the operator's RPC
   address in the form `scheme://host:port`. Use `https` for TLS and
   `http` only for a service and route that permit it. Leave out paths.
   Enter any credentials separately. Use the proxy port only in the
   transport form.
3. After setup, open **Settings → Network & Nodes**. Check that the
   intended wallet is open, select **Embedded Tor** and tap **Apply**.
   If a node is missing, [add or select one](#select-a-node-and-check-trust).
4. Check **Connection status**. **Ready** means the route is available.
   Look for **RPC: Connected** and check that the wallet scan progresses.
   A ready route alone cannot tell you whether the balance is current.

The welcome screen's **Proxy** option lets you set the route before setup.
After setup, use **Network & Nodes** to inspect the active connection.
If the transport has no compatible node, add or select one before syncing.

For example, an onion service might offer an RPC port while Orbot lists
a separate SOCKS5 port. The RPC port belongs in the **Node** address.
Enter the SOCKS5 port only in **Proxy port** when using Orbot. Embedded
Tor manages its own proxy port.

## Change route

Check the [route and destination matrix](../architecture/network-transport.md#choose-a-route)
before changing settings. Changing providers can expose a new link between
your device, the service and your activity.

- **External Tor.** Start Orbot or InviZible Pro in Tor mode. If you need
  bridges, configure them in that provider. Embedded Tor has no bridge
  editor. Use an onion destination.
- **I2P.** Start i2pd, InviZible Pro in I2P mode or the official I2P for
  Android app. For the Java app, create and start a SOCKS client tunnel in
  I2PTunnel bound to `127.0.0.1`. Copy the tunnel port and use an `.i2p`
  destination. An installed router can have a stopped tunnel.
  **Open official I2P downloads** uses an external browser outside
  the wallet route. The site may see your IP address.
- **System VPN.** Start the VPN and check its per-app rules for the exact
  ANON or NERO installation. Choose a clearnet destination. The app checks
  for a VPN network. Android reporting an active VPN cannot prove coverage
  of this app or its DNS queries. The operator may observe connections.
- **Custom SOCKS5.** Choose the destination network explicitly. Use a
  loopback or numeric proxy address and the actual SOCKS5 port. A generic
  proxy provides no assurance of Tor or I2P routing. A remote proxy sees
  your connection and requested destination.

External Tor and I2P need a local, unauthenticated SOCKS5 listener. Use a
port from 1 through 65535. HTTP, SAM, I2CP and control ports cannot serve
as SOCKS5 ports. Start external providers yourself before applying settings.

Use TLS for clearnet. Only direct loopback in system VPN mode can omit it
on clearnet. A remote custom proxy requires TLS even for Tor or I2P.
SOCKS5 alone does not encrypt the hop to the proxy. If certificate
validation fails, verify the host and certificate with the operator.

## Select a node and check trust

**Choose an operator you trust before connecting.** The app treats a
connected full node as trusted for wallet operations such as checking
which outputs were spent. The operator can record request timing or
misreport chain state.

1. Open **Settings → Network & Nodes**. **Node Settings** can be hidden
   when offline. Use **Manage nodes** from **Network & Nodes** instead.
2. Select a compatible saved node or choose **Add Node**. For a new
   node, enter the complete RPC address, add credentials if required
   and tap **Connect**. Check the active node and connection status.
3. To remove an old entry, tap an inactive node in **Manage nodes** and
   select **Remove**. Connect to another compatible node first if
   the one you want to remove is still active.

**Select a compatible node automatically** and **Prefer trusted nodes**
start off. Automatic selection considers saved nodes on the compatible
network. The trusted label affects ordering only. It cannot verify
the operator or change the wallet's trust in an active full node.

The main and decoy profiles have separate routes and active nodes. The
catalog is shared. Using different settings cannot establish separate Tor
circuits. See the [security model](../security/threat-model.md).

If a provider stops, expect the wallet to stay offline. Restore the selected
provider, reapply the settings and verify the active node before using the
balance. See [connection recovery](troubleshooting.md) for other failures.
