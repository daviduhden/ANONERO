# Connect to a Monero node

These steps follow [ANON and NERO 2.5.2](../reference/release-history.md).

A **route** determines how the app connects. A **node** supplies blockchain
data. An optional [Light Wallet Server (LWS)](light-wallet-server.md)
scans for incoming payments in exchange for your private view key.
Choose the route and the operator separately. See
[how a wallet connects](../reference/terminology.md#how-a-wallet-connects)
for RPC, SOCKS5 and TLS.

With a full node, your wallet checks blockchain data locally. The node
can see requests and submission timing. A light wallet server learns
much more. Read [what each participant can observe](../architecture/network-transport.md#what-each-participant-can-observe)
before choosing a provider.

**For an offline ANON signer**, keep the device disconnected, leave
the node blank and keep LWS and automatic node selection off.
Applying a route with automatic selection on can connect to a saved
node even if the wallet started offline. See [offline signing](offline-signing.md).

**Choose an operator you trust before setup.** A full node starts
untrusted even after you connect it. It can still receive requests before
you open Settings. During key-image import the app names the endpoint and
asks for explicit one-time trust because the node can link outputs when the
wallet checks which ones have been spent. A node can also record request
timing or misreport chain state.

In the development build, approval covers one NERO import at the
displayed full node. The wallet keeps that node untrusted even during
the import. If the route changes, check the endpoint before retrying.

NERO requires a compatible full node during setup, even if you
intend to switch to LWS. ANON can leave **Node** blank. Configure a
light server separately in [LWS settings](light-wallet-server.md#enable-or-change-servers).

## Start with embedded Tor

1. Leave embedded Tor selected. It starts when an authenticated wallet
   needs this route.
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
4. Under **Connection status**, **Ready** means the app obtained a
   route. Look for **RPC: Connected** and check that the wallet scan
   progresses. A ready route alone cannot tell you whether the node
   still responds or the balance is current.

The welcome screen's **Proxy** option lets you set the route before setup.
After setup, use **Network & Nodes** to inspect the active connection.
If the transport has no compatible node, add or select one before syncing.

For example, an onion service might offer an RPC port while Orbot lists
a separate SOCKS5 port. The RPC port belongs in the **Node** address.
Enter the SOCKS5 port only in **Proxy port** when using Orbot. Embedded
Tor manages its own proxy port.

## Change route

Check the [route and destination matrix](../architecture/network-transport.md#choose-a-route)
before changing settings. Changing providers can expose a new link
between your device, the service and your activity. If you have enabled
LWS, check the [saved server](light-wallet-server.md#enable-or-change-servers)
before tapping **Apply**. The app can contact that server again.

- **External Tor.** Start Orbot or InviZible Pro in Tor mode. If you need
  bridges, configure them in that provider. Embedded Tor has no bridge
  editor. Use an onion destination.
- **I2P.** Start i2pd, InviZible Pro in I2P mode or the official I2P for
  Android app. For the Java app, create and start a SOCKS client tunnel in
  I2PTunnel bound to `127.0.0.1`. Copy the tunnel port and use an `.i2p`
  destination. An installed router can have a stopped tunnel.
  **Open official I2P downloads** asks before opening an external
  browser. The browser uses its own network settings and the site may
  see your IP address.
- **System VPN.** Start the VPN and check its per-app rules for the exact
  ANON or NERO installation. Choose a clearnet destination. The app checks
  for a VPN network. Android reporting an active VPN cannot prove coverage
  of this app or its DNS queries. The operator may observe connections.
- **Custom proxy** uses SOCKS5. Verify the selected destination network
  even if a choice already appears in the form. Use a
  loopback or numeric proxy address and the actual SOCKS5 port. A generic
  proxy provides no assurance of Tor or I2P routing. A remote proxy sees
  your connection and requested destination.

Start external providers yourself. External Tor and I2P need a local,
unauthenticated SOCKS5 listener. Use a port from 1 through 65535.
HTTP, SAM, I2CP and control ports cannot serve as SOCKS5 ports.
In 2.4.0 the proxy fields appear below **Apply**. Check them and the
destination network before tapping the button. A responding listener
cannot identify the operator or prove how it routes requests.

Use TLS for clearnet. Only direct loopback in system VPN mode can omit it
on clearnet. A remote custom proxy requires TLS even for Tor or I2P.
SOCKS5 alone does not encrypt the hop to the proxy. If certificate
validation fails, verify the host and certificate with the operator.

## Select a node and check trust

Check the operator whenever you switch. The [same trust limits](#connect-to-a-monero-node)
apply to a saved node and one chosen automatically.

1. Open **Settings → Network & Nodes**. **Node Settings** can be hidden
   when offline. Use **Manage nodes** from **Network & Nodes** instead.
2. Select a compatible saved node or choose **Add Node**. For a new
   node, enter the complete RPC address, add credentials if required
   and tap **Connect**. Check the active node and connection status.
   A nickname can hide the actual address. In **Manage nodes**, compare
   the scheme, host and port. The displayed URL omits login details.
3. To remove an old entry, tap an inactive node in **Manage nodes** and
   select **Remove**. This changes the shared catalog. Connect to
   another compatible node first if the one you want to remove is
   still active.

**Select a compatible node automatically** and **Prefer trusted nodes**
start off. The switches save separately from **Apply**. Automatic
selection can keep a compatible current node or choose another
compatible entry in the saved catalog. The trusted label affects
ordering only. It cannot verify the operator. Leave automatic selection
off if you need to choose each operator yourself.

The main and decoy profiles have separate routes and active nodes.
They share the catalog, including saved RPC credentials. Reusing the
same login can link activity across profiles. Different settings
cannot establish separate Tor circuits. See the
[security model](../security/threat-model.md).

After a connection failure, check the selected provider and the saved
route. Embedded Tor may recover automatically. If the wallet stays
offline, restore the provider, reapply the intended settings and check
the active node and scan progress. See [connection recovery](troubleshooting.md).

## Apply transport edits

The [transport layer](../architecture/network-transport.md#full-rpc-node)
separates the saved transport from unapplied edits. **Apply** follows
the provider options. Removing an inactive entry asks for confirmation.

Full nodes start without automatic trust. **Trust this node for one
import?** displays the RPC endpoint before key-image import. Check the full
address and operator before choosing **Trust once and import**. Cancel if
either is unexpected. Approval covers this import only. The wallet
keeps automatic trust disabled during the import. The operator can
still link the outputs it checks.
