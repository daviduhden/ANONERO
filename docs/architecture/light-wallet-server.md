# Native Light Wallet Server client

This page describes the client in the **unreleased source**. See
[Use a Light Wallet Server](../user/light-wallet-server.md) for
version 2.4.0 setup and consent. The
[paired dependency record](dependencies.md#paired-monero-and-lws-update)
identifies the client and server revisions.

ANONERO builds a wallet2 client for a specific REST contract. The
upstream monero-lws server references Monero v0.18.5.4 internally.
The app uses its own pinned Monero revision and imports only the
generic wire reader and error handling from monero-lws. A service
advertised as MyMonero-compatible may omit required fields. Treat
interoperability as experimental pending live evidence on both ARM ABIs.

```mermaid
sequenceDiagram
    participant A as Android handler
    participant W as wallet2 client
    participant S as Approved server
    A->>W: Initialize approved route and require untrusted daemon
    W->>S: Login with address and private view key
    opt Newly registered account
        W->>S: Confirm login without another creation request
    end
    W->>S: Check subaddress coverage
    opt Incomplete coverage
        W->>S: Provision the fixed window
    end
    W->>S: Request full scan and check approval
    alt Approved and still authorized
        W->>S: Request account information, history and outputs
        W->>W: Check heights, ownership, prior outputs and fees
        W-->>A: Publish a complete snapshot on success
    else Approval pending or session invalid
        W-->>A: Refuse refresh
    end
```

The first request can disclose the view key even if login fails or
the connection drops. Requests for address coverage, import, account
information, history and outputs also use the view key. A later
error, route change or wallet lock cannot recall data already sent.
No request needs a seed, PIN or private spend key.

## Ownership and Android inventory

- **Android configuration** stays in `LwsConfig`, `LwsValidationError`,
  `LwsConsentApproval`, `Prefs` and `WalletProfileStore`. They validate a saved
  endpoint, check consent and separate MAIN and DECOY. The editor
  uses `LwsConfig.load` for repair. Session decisions use
  `loadForSession`. An incomplete record can no longer select RPC
  by appearing disabled. See the [backend decision table](network-transport.md#light-wallet-server).
- **Reusable transport policy** stays in `TransportConfig`, `TransportController`,
  `NodeSelectionPolicy` and `TorService`. `AnonWalletHandler` applies the proxy,
  checks the saved profile and route, revokes authorization and coordinates
  reconnects. `Node.fromSettings` constructs the endpoint directly.
  JSON storage for saved RPC nodes remains separate.
- **Lifecycle and state** stay in `WalletState`, `MoneroHandlerThread` and
  `WalletManager`. Wallet lock, background sync, QR, node settings and spending
  guards still apply. `Wallet.init`, `loginToUntrustedLws` and
  `untrustedLwsLogin` bind the existing JNI methods `initJ` and `lightWalletLogin`.
  Kotlin passes settings and receives wallet state. The HTTP client,
  protocol parser and fee calculations stay in the native library.
- **Monero** owns the client, account, wallet cache, HTTP connector, request
  serialization, output ownership, key images, unlock rules, transaction
  construction, signing and submission. Only an unlocked spending wallet can
  generate spend key images. NERO can prepare unsigned payments.
  Importing missing key images requires a connected
  [full node and a trust decision](network-transport.md#full-rpc-node).
  LWS cannot authorize key image import.
- **monero-lws** supplies `wire/read.cpp`, `wire/error.cpp`, `wire/json/read.cpp`,
  `wire/json/error.cpp` and headers. Its [RPC implementation](https://github.com/vtnerd/monero-lws/blob/59bd4984b768eb349953bae7269c8b216f301c11/src/rpc/light_wallet.cpp)
  reads client requests and writes server responses using database objects.
  The monero-lws scanner and its daemon RPC client stay out of the APK.
  The wallet retains Monero's daemon RPC path. The
  [adapter](../../external-libs/lws/lws_client.h) uses the upstream
  reader to map replies into wallet2 response types, including
  unsigned decimal strings.

## Wire contract

The [server dispatch table](https://github.com/vtnerd/monero-lws/blob/59bd4984b768eb349953bae7269c8b216f301c11/src/rest_server.cpp#L1801-L1812)
registers the ten routes below. The app calls nine directly, using
POST over the wallet's authorized HTTP client. The reader requires
HTTP 200 and a complete JSON document. It checks required fields,
rejects duplicate mapped keys and skips unknown fields. Android
receives wallet status and connection state. A failed operation
does not authorize an alternate server.

| Route | Client behavior |
| --- | --- |
| `/login` | Send address, view key, account creation request and a constant false generated-locally flag. Require a second login without creation after registration. |
| `/get_subaddrs` | Read inclusive ranges and check coverage from index zero. |
| `/provision_subaddrs` | Request 16 accounts with 256 addresses each if needed. Require coverage in the returned ranges. |
| `/upsert_subaddrs` | Available for explicit sparse ranges. The client uses the uniform provisioning operation, which calls the same server storage update. No separate sparse editor or request. |
| `/import_wallet_request` | Request a scan from the default height zero, preserving the server's reported lookahead. Require zero import fee and explicit fulfillment. Pending approval requires a later authenticated login. |
| `/get_address_info` | Check scan origin, chain and scan heights, lookahead failures and total received. |
| `/get_address_txs` | Decode ISO UTC dates, pool status, possible spends and transaction metadata. Compare both heights with address info. |
| `/get_unspent_outs` | Match outputs to history and owned addresses, reconcile images locally, preserve prior transfer indices and freeze state, validate per-byte fees and quantization mask. |
| `/get_random_outs` | Request at most 20 candidates per ring and 150 rings. Check counts, encodings and duplicates. Monero retains the required ring size. |
| `/submit_raw_tx` | Submit only the signed transaction hex through the existing wallet2 commit path. Require OK. There is no automatic broadcast retry. Signed-file relay remains disabled. |

The client requests a full scan and a fixed window to avoid sending the
wallet restore height or actual account counters. Provisioning needs
an allowance of at least 4,096 subaddresses and registration and
import approval. The [pinned server](https://github.com/vtnerd/monero-lws/blob/59bd4984b768eb349953bae7269c8b216f301c11/src/server_main.cpp)
defaults `--max-subaddresses` to zero. A wallet
outside the window can fail login before sending the request. Missing
prior outputs and changed transfer identities can block sync. A
failed scan gives no evidence of a zero balance.

## Lifetime, limits and verification

The managed wallet owns the HTTP client. LWS adds no JNI handle,
service, worker or listener. Wallet API readers and snapshot publication
share a recursive mutex. It precedes the transfer and history locks.
Balance callbacks run after release of the transfer and snapshot locks.
The daemon mutex protects each request and its response pointer.

Setting a proxy or taking the wallet offline revokes native LWS
authorization. Reinitialization clears prior heights, authorization
and fees. Startup, reconnect and
[transport reapplication](network-transport.md#native-lws-route-checks)
each require a successful untrusted login before refresh. Switching
between backends requires reopening the wallet. In an existing light
session, reapplying a route can use a newly approved server before
restart. Revocation checks between operations and before publication
cannot interrupt every blocking socket call.

Patch [0011](../../external-libs/patches/0011-lws-client.patch)
matches the nine requested paths explicitly. Each has an 8 MiB
cumulative HTTP receive budget, including headers and framing.
Both the HTTP body accumulator and the adapter check the 8 MiB body
limit. These path-specific limits do not cover ordinary full-node RPC.
The adapter passes a 20-second timeout and the HTTP receive loop
tracks its own deadline. Connection, TLS, send and receive times can
accumulate. The reader limits history and output lists to 16,384
each and spends per row to 4,096.
The output index must be below 4,096 with at most 262,144 aggregate output
slots. Network buffers, a JSON input copy, unknown-field skipping and parsed
collections still allocate memory. These limits do not bound total process RSS.
Request guards erase the principal view-key strings and serialized bodies.
Temporary serializer, socket and allocator copies may remain.

Review [transport assumptions](network-transport.md) and the
[threat model](../security/threat-model.md) before changing any boundary.
The [codec fixture](../../external-libs/lws/lws_contract.cpp) uses synthetic
replies without connecting to a server. It exercises parsing and the
adapter request boundary. It cannot verify the socket receive limit,
TLS, DNS, operator approval or concurrent shutdown. Those checks need
the [native and device verification matrix](../build-and-release.md#native-lws-verification).

A locally submitted transaction can remain pending when an operator omits it.
Its inputs stay reserved until reconciliation. An incomplete local input list
keeps all existing reservations. Reconcile unresolved submissions through a
separately approved full node before retrying. During recovery a pool payment
cannot expand address coverage. Confirmed outputs verified by wallet2 can
restore address indices within the scan window but cannot recover user labels.
