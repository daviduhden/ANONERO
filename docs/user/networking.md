# Connect to a Monero node

A **route** determines how the app connects. A **node** supplies blockchain
data. An optional [Light Wallet Server](light-wallet-server.md) scans for
incoming payments in exchange for your private view key. Choose the route
and the operator separately.

## Start with embedded Tor

1. Leave embedded Tor selected. It starts after wallet authentication.
   You do not need to enter a SOCKS port for this mode.
2. Obtain an onion node's host, RPC port and TLS setting from a source you
   trust. In the setup screen's **Node** field, use the operator's RPC
   address in the form `scheme://host:port`. Use `https` for TLS and
   `http` only for a service and route that permit it. Leave out paths.
   Enter any credentials separately. Use the proxy port only in the
   transport form.
3. After setup, open **Settings → Network & Nodes**. Check the profile,
   choose the route and tap **Apply**. Use **Manage nodes** to add a
   compatible node if needed, then select it in the list.
4. Check that the wallet connects and the scan progresses. A ready proxy
   alone does not mean the node is reachable or the balance is current.

The welcome screen's **Proxy** option lets you set the route before setup.
After setup, use **Network & Nodes** to inspect the active connection.
If the transport has no compatible node, add or select one before syncing.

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

Automatic selection and preference for trusted nodes start off. Automatic
selection considers your saved catalog and compatible network. A preferred
node label affects ordering. The wallet engine grants full RPC connections
daemon trust independently of that label. Choose an operator you trust,
especially for spent-status queries. A node can record request timing or
misreport chain state.

The main and decoy profiles have separate routes and active nodes. The
catalog is shared. Using different settings cannot establish separate Tor
circuits. See the [security model](../security/threat-model.md).

If a provider stops, expect the wallet to stay offline. Restore the selected
provider, reapply the settings and verify the active node before using the
balance. See [connection recovery](troubleshooting.md) for other failures.
