# Native Light Wallet Server client

For setup and consent, see [Use a Light Wallet Server](../user/light-wallet-server.md).
For the client source revisions and upgrade procedure, see the
[paired dependency record](dependencies.md#paired-monero-and-lws-update).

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

A successful login discloses the view key before any scan results can
be checked. A rejected or interrupted request may also have reached the
server. A later error cannot recall data already sent.

## Ownership and Android inventory

- **Android configuration** stays in `LwsConfig`, `LwsValidationError`,
  `LwsConsentApproval`, `Prefs` and `WalletProfileStore`. They validate a saved
  endpoint, check consent and separate MAIN and DECOY. `LwsSettings`,
  `NetworkSettings`, proxy settings and navigation own editing and presentation.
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
  generate spend key images. NERO retains its unsigned flows. When key images are missing, import them
  through a trusted full node. LWS cannot authorize a key image import.
- **monero-lws** supplies `wire/read.cpp`, `wire/error.cpp`, `wire/json/read.cpp`,
  `wire/json/error.cpp` and headers. Its [RPC implementation](https://github.com/vtnerd/monero-lws/blob/59bd4984b768eb349953bae7269c8b216f301c11/src/rpc/light_wallet.cpp)
  reads client requests and writes server responses using database objects.
  The monero-lws scanner and its daemon RPC client stay out of the APK.
  The wallet retains Monero’s own daemon RPC path. The [adapter](../../external-libs/lws/lws_client.h) maps the reverse
  direction directly into wallet2 response types using the upstream reader,
  including unsigned decimal strings. The server's RapidJSON and Monero
  dependencies are satisfied by the wallet build.

## Wire contract

The [server dispatch table](https://github.com/vtnerd/monero-lws/blob/59bd4984b768eb349953bae7269c8b216f301c11/src/rest_server.cpp#L1801-L1812)
registers the ten routes below. The app calls nine of them directly. Requests use POST over the wallet's authorized HTTP
client. Android receives the existing wallet status and connection state, never
the raw reply. A failed operation does not authorize an alternate server.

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

The full scan and fixed provisioning window avoid disclosing restore dates
and actual account counters. For provisioning, the operator must allow at least 4,096 subaddresses
and approve registration and import. The default upstream subaddress limit is
zero. A larger local wallet, a missing prior output or changed transfer identity
can block sync. A wallet restored without all previously used address labels may
require recovery with a full node. Never infer a zero balance from a failed scan.
Changing server settings requires explicit approval and a wallet restart.
If submission is interrupted, reconcile the transaction before attempting another.

## Lifetime, limits and verification

The existing managed wallet owns the HTTP client. There is no additional JNI
handle, service, worker or listener. Wallet API readers and snapshot publication
share a recursive mutex. Acquire it before transfer or history locks. Release
the transfer and snapshot locks before balance callbacks. The daemon mutex
protects each request and its response pointer. Reinitialization clears prior
heights, authorization and fees. A failed refresh takes the client offline.
Revocation and cancellation are checked between operations and before publication.
A blocking socket call can outlive a cancellation request.

The native client limits each response to 8 MiB including the HTTP receive
budget and uses a 20-second request timeout with a separate receive deadline.
Connection, TLS, send and receive phases can accumulate. The reader limits
history and output lists to 16,384 each and spends per row to 4,096.
The output index must be below 4,096 with at most 262,144 aggregate output
slots. Network buffers, a JSON input copy, unknown-field skipping and parsed
collections still allocate memory. These limits do not bound total process RSS.
Request guards erase the principal view-key strings and serialized bodies.
Temporary serializer, socket and allocator copies may remain.

Review [transport assumptions](network-transport.md) and the
[threat model](../security/threat-model.md) before changing any boundary.
The [codec fixture](../../external-libs/lws/lws_contract.cpp) uses synthetic
replies without connecting to a server. It exercises parsing and the request
boundary only. Require live interoperability, cancellation and device evidence
as described in the [build guide](../build-and-release.md).

A locally submitted transaction can remain pending when an operator omits it.
Its inputs stay reserved until reconciliation. An incomplete local input list
keeps all existing reservations. Reconcile unresolved submissions through a
separately approved full node before retrying. During recovery a pool payment
cannot expand address coverage. Confirmed outputs verified by wallet2 can
restore address indices within the scan window but cannot recover user labels.
