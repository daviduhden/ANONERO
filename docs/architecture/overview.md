# Architecture overview

This document describes the code as it exists in the repository. It intentionally avoids
claims about runtime behavior that have not been verified by a build or device test. For the
audited state and known gaps, see [`repository-state.md`](repository-state.md). ANONERO's
primary product goal is anonymity; privacy and security are required pillars, not
synonyms.

## 1. Runtime layers

```mermaid
flowchart TB
    subgraph Android["Android application"]
        UI["Compose screens and navigation"]
        VM["ViewModels and screen state"]
        State["WalletState"]
        Handler["AnonWalletHandler"]
        MW["WalletManager"]
        Wallet["Wallet facade"]
        JNI["C++ JNI adapter"]
        Transport["TransportController"]
        Tor["TorService (embedded Tor)"]
        Svc["AnonNeroService (foreground sync)"]
    end

    subgraph Native["Native input"]
        W2["Monero wallet2 and dependencies"]
        Lib["libanonero.so"]
    end

    subgraph Data["On-device data"]
        Pref[("SharedPreferences anonPref")]
        KS[("Android Keystore")]
        DS[("DataStore nodes / logs")]
        Files[("filesDir/wallets")]
    end

    UI --> VM
    VM --> State
    State --> Handler
    Handler --> MW
    MW --> Wallet
    Wallet --> JNI
    JNI --> Lib
    Lib --> W2
    Transport -. "SOCKS5 / VPN" .-> W2
    Svc --> State
    Handler --> Transport
    Transport --> Tor
    Handler --> Pref
    Handler --> KS
    State --> Pref
    State --> DS
    Handler --> Files
```

The process can hold one managed wallet. `WalletManager` owns it, `WalletState` exposes
its state to the UI and `AnonWalletHandler` coordinates its lifecycle. `AnonNeroService`
provides the foreground service for ongoing sync and notifications.

## 2. Module responsibilities

| Layer | Main files | Responsibility |
| --- | --- | --- |
| Process bootstrap | `AnonApplication.kt`, `AnonConfig.kt`, `di/AppModule.kt` | Context, paths, locale, Koin, logging, crash handler, startup cleanup |
| Activity and navigation | `ui/MainActivity.kt`, `ui/home/graph/`, `ui/onboard/graph/` | Splash, `FLAG_SECURE`, lock overlay, typed navigation graphs |
| UI | `ui/home/`, `ui/onboard/`, `ui/components/`, `ui/theme/` | Compose screens, reusable components, QR/UR UI, theme, strings |
| Screen state | `ui/viewmodels/`, `ui/home/**/ViewModel` | Screen-scoped orchestration and form state |
| Wallet state | `services/WalletState.kt` | Single UI-facing source for balances, history, accounts, sync and connection |
| Wallet lifecycle | `services/AnonWalletHandler.kt` | PIN/profile resolution, open/close, proxy, daemon, LWS, wipe |
| Sync callbacks | `services/MoneroHandlerThread.kt` | Wallet listener, refresh decisions, reconnect |
| Foreground service | `services/AnonNeroService.kt` | Persistent notification and sync keep-alive |
| Transport | `network/TransportController.kt`, `network/TransportModels.kt` | Mode policy, proxy validation, VPN check, node-network matrix |
| Embedded Tor | `services/TorService.kt` | Embedded daemon, SOCKS endpoint, restart, logs |
| Wallet facade | `model/Wallet.kt`, `model/WalletManager.kt` | Kotlin view of wallet2 and native handles |
| Transaction models | `model/PendingTransaction.kt`, `model/UnsignedTransaction.kt`, `model/Coins.kt` | Pending/unsigned/coin-control state |
| Persistence | `util/Prefs.kt`, `store/*`, `util/backup/*` | Preferences, DataStore, wallet files, encrypted backups |
| Security utilities | `util/KeyStoreHelper.kt`, `WalletKey.kt`, `PinHash.kt`, `PinThrottle.kt`, `WalletProfiles.kt` | Keystore wrapping, PIN gate, decoy/duress profiles |
| Native adapter | `app/src/main/cpp/anonero.cpp`, `anonero.h` | JNI exports and wallet2 calls |
| Native build | `external-libs/` | Pinned Monero and dependency archives |

## 3. Process startup

`AnonApplication.onCreate` runs before Koin or UI:

1. Sets `AnonConfig.context`, attempts to discard previous-session diagnostics before
   DataStore opens, and applies the saved locale.
2. Starts the legacy asynchronous wallet-presence flag and initializes the wallet manager.
   The UI decides wallet presence with `WalletProfileStore.anyWalletExists`, not this flag.
3. Starts Koin with `appModule`.
4. Installs the log tree and crash handler.
5. Starts embedded Tor when it is the selected transport and a node host or LWS is
   configured; external providers are not started by ANONERO.
6. Attempts to delete transient spend, export and backup files from the cache.
7. Attempts recovery of an interrupted Keystore migration for the default wallet before
   the UI can open it.

`MainActivity` then installs the splash screen, sets `FLAG_SECURE`, loads theme/stealth
preferences, and hosts either the onboarding graph or the home graph. A lock overlay is
drawn above the graph while `WalletState.backgroundSyncFlow` is true.

## 4. Wallet lifecycle

```mermaid
sequenceDiagram
    participant UI as LockScreen / MainActivity
    participant VM as AppViewModel
    participant H as AnonWalletHandler
    participant P as WalletProfileStore
    participant K as WalletKey / Keystore
    participant WM as WalletManager
    participant T as TransportController
    participant W as Wallet / JNI
    participant N as Daemon or LWS

    UI->>VM: openWallet(pin)
    VM->>H: openWallet(pin)
    H->>P: resolvePin(pin)
    P-->>H: MAIN, DECOY, or null
    H->>K: load wrapped secret, or migrate legacy PIN
    K-->>H: wallet2 password
    H->>WM: openWallet(path, password)
    H->>H: suspend refresh and keep the session offline
    opt Remote endpoint configured
        H->>T: authorize selected path
        H->>W: apply endpoint and configure daemon or LWS
    end
    H->>W: init(lightWallet)
    alt LWS
        H->>W: setTrustedDaemon(false), login, retain untrusted state
        W->>N: address + view key
    else full node
        H->>W: setTrustedDaemon(true)
        W->>N: wallet RPC
    end
    opt Remote endpoint configured
        H->>H: activate current wallet and transport binding
        H->>W: startRefresh()
    end
    WM-->>UI: wallet state through WalletState
```

The normal flow opens one wallet per process. A profile switch (for example, an unlock
using the duress PIN after a failed main unlock) closes the previous wallet first and
refuses to continue if close fails. Decoy creation and backup re-keying use explicitly
unmanaged wallets so the live wallet is not replaced.

### Lock and background sync

`MainActivity.onUserLeaveHint` enters background sync when the user leaves the app; stealth
mode optionally does the same on `onStop`. `WalletState.enterBackgroundSync` calls wallet2's
`startBackgroundSync`, which removes spend capability. The lock overlay stays visible until
`WalletState.exitBackgroundSync` succeeds with `stopBackgroundSync` and the Keystore/PIN
credential. A native failure leaves the wallet locked rather than showing an unlocked UI.

## 5. State and concurrency

- `WalletState` is the only UI-facing wallet state owner. It publishes `StateFlow` and
  `SharedFlow` values for balances, history, accounts, subaddresses, coins, sync progress,
  connection state, offline mode, background sync, and unlock shortcuts.
- `WalletManager` is a lazy process singleton. It holds one managed `Wallet`; unmanaged
  wallets are explicit exceptions for decoy provisioning and backup copies.
- JNI invokes the `MoneroHandlerThread` listener on the calling wallet2 thread. Its
  own `Thread.run()` is empty. The `refreshed` callback can update wallet state or
  attempt a reconnect for the current wallet with an applied transport. LWS and full
  nodes have different reconnect conditions.
- Wallet2 calls can block on disk or network work. Follow the calling coroutine or
  native callback when assessing the thread that performs an operation.
- Security-sensitive operations (open/close, profile switch, proxy change, lock/unlock,
  wipe) are serialized or guarded. `WalletState` uses `@Synchronized` for account and
  output mutations; `AnonWalletHandler` uses the live manager/wallet identity checks to
  reject a result that belongs to a replaced session.
- `TransportController` authorizes an endpoint against the current configuration
  generation. After acquisition, `AnonWalletHandler` rechecks the wallet and profile
  identity and the authorization before retaining the applied endpoint. A transport
  change can invalidate the binding between a wallet and its endpoint.

## 6. Persistence

| Data | Location | Notes |
| --- | --- | --- |
| Wallet files | `filesDir/wallets/anon`, `anon-alt` plus `.keys`/cache | MAIN and decoy are separate files and secrets |
| Wallet flags and hashes | `SharedPreferences` file `anonPref` (`AnonConfig.PREFS`) | Injected under the Koin qualifier `WALLET_PREFERENCES`; `walletPref` is the qualifier string, not a second file |
| Wrapped wallet password | `SharedPreferences` file `wallet`, key `walletSecret-<wallet>` | AES-GCM ciphertext; the AES key lives in Android Keystore |
| Legacy wrapped wallet password | Same `wallet` file, prefix `walletKey-` | RSA/Keystore compatibility path |
| Nodes | DataStore `nodes_store` | Includes RPC credentials; app-private but not Keystore-encrypted |
| Logs | DataStore `logs`, max 250 entries | Suppressed entirely in stealth mode; cleared on unlock/wipe |
| Tor | `filesDir/tor`, `cacheDir/tor` | Working and cache directories for `TorRuntime` |
| Transient exports/backups | `cacheDir` | Deleted at startup, after wipe, and around backup/restore |
| Keystore aliases | Android Keystore | `MonerujoRSA` (legacy), `walletSecret-<wallet>` (current), `walletKey-<wallet>` (legacy) |

Do not add a second preference file for wallet state. Profile-dependent keys must go
through `WalletProfileStore`, which maps MAIN/DECOY to distinct names.

## 7. Networking: transports, anonymity, daemon, and LWS

The transport policy is implemented in `network/TransportController.kt` and described in
[`network-transport.md`](network-transport.md). The default is embedded Tor; the user may
select Orbot, InviZible Tor, system VPN, i2pd, InviZible I2P, official I2P Java, or a
custom SOCKS5 proxy.

```mermaid
sequenceDiagram
    participant H as AnonWalletHandler
    participant P as TransportController
    participant T as EmbeddedTorProvider
    participant W as wallet2
    participant D as Daemon/LWS

    H->>P: authorize()
    alt Embedded Tor
        P->>T: start + wait for SOCKS
        T-->>P: SOCKS5 endpoint
    else External Tor/I2P/custom
        P->>P: validate + probe configured SOCKS5
    else System VPN
        P->>P: require TRANSPORT_VPN
    end
    P-->>H: Socks5 or Direct
    H->>W: setProxy(socks5://...)/clearProxy()
    H->>W: setDaemon(node rpcUrl)
    W->>D: RPC over the selected path
```

- Embedded Tor waits for a real SOCKS endpoint and throws after 60 seconds; there is no
  direct fallback.
- External Tor/I2P/custom modes use the configured local SOCKS5 proxy and reject
  cross-network nodes.
- System VPN uses direct clearnet only while `TRANSPORT_VPN` is active; loss pauses refresh
  and marks the wallet offline.
- LWS uses the selected transport and remains untrusted before/after login. Its destination
  network must match the transport, and non-loopback clearnet requires TLS.
- `NodeSelectionPolicy` filters saved nodes by transport network and wallet network. Remote
  discovery is not implemented without a vetted, privacy-preserving source; see the
  transport document.

Tor hides the network path. It does not hide transaction amounts, timing, sync patterns,
the fact that a wallet is in use, or guarantee resistance to traffic correlation. I2P and
VPN provide different properties and no anonymity guarantee beyond their documented threat
models. System VPN and a custom clearnet proxy are not equivalent to onion/I2P destinations;
they shift trust rather than providing network anonymity.

## 8. UI and navigation

- `MainActivity` hosts a `NavHost` chosen by wallet presence:
  - no usable wallet: onboarding graph;
  - existing wallet: home graph, whose start destination is the lock screen unless the
    wallet is already open and healthy.
- Home navigation is a nested graph with bottom destinations Transactions, Receive, Send,
  and Settings. Settings links to accounts, subaddresses, node/proxy/LWS, seed, backup,
  logs, sign/verify, decoy settings, and secure wipe.
- Onboarding is a nested graph for create, seed restore, encrypted backup restore, node
  setup, passphrase, PIN, and view-only key import.
- Routes are serializable data classes/objects; arguments are passed through the route, not
  through global mutable navigation state.
- UI text is localized. All user-visible strings live in Android resources; the static
  `scripts/check-i18n.py` check enforces parity and catches hardcoded text.

`HomeGraph.kt` and `OnboardingGraph.kt` are the only navigation graph builders. The old
`ui/NavGraph.kt` stub was removed; do not reintroduce a second navigation source.

## 9. Native boundary and build

The app compiles only its JNI adapter (`app/CMakeLists.txt`). Monero and its dependencies are
built separately by `external-libs/` into `external-libs/<abi>/` and consumed as static
archives. The ABI set is `arm64-v8a` and `armeabi-v7a`.

Kotlin-to-native calls are C++ JNI exports (`Java_io_anonero_*`). See
[`jni-boundary.md`](jni-boundary.md) for the contract, handle ownership, callback threading,
and error mapping.

## 10. Cross-cutting behavior

- **Localization:** base, Spanish (Spain), Russian, and Simplified Chinese; plural and
  placeholder parity is checked in CI.
- **Logging:** `AnonLogTree` accepts warnings and errors from Timber in both build
  types. The diagnostic policy maps them to fixed events before persistence. Stealth
  mode suppresses persistence.
- **Clipboard:** `SecureClipboard` marks text sensitive on API 33+ and clears it after 60
  seconds if it is still the primary clip.
- **Backups:** the version 4 payload identifies a seed-keyed or PIN-keyed MAIN
  copy. An independent password protects the authenticated envelope. Restore
  also accepts v1–v3. Export checks the selected profile, unlocked state and
  managed wallet identity before and after the slow steps.
- **Failure policy:** proxy, Tor, LWS login, Keystore load, wallet init, transport/node
  validation, and transaction review fail closed. A failed daemon update pauses refresh,
  marks the wallet offline/disconnected, and clears the active daemon info. A static review
  is not a proof of runtime correctness.

## 11. What is not present

- An alternate native runtime, FFI layer, or project-owned Java.
- A checked-in Gradle dependency lockfile or verification metadata.
- Runtime, device, or cryptographic validation performed by this documentation pass.
- A measured traffic-correlation or anonymity study; the transport design is not an
  anonymity proof.
- A compiled native build from this checkout; the patch series is present, but the
  archives require the manual CI `native` job.

## 12. Related documents

- [JNI boundary](jni-boundary.md)
- [Anonymity, privacy, and security model](../security-model.md)
- [Features](../features.md)
- [Development](../development.md)
- [Build and release](../build-and-release.md)
- [Repository state](repository-state.md)
- [Dependencies](dependencies.md)


## Reviewed anonymity boundaries (2026-11-14)

LWS configuration is owned per profile through `LwsConfig`; transport and RPC catalog remain
process/shared contexts. `WalletState.resetSession` clears every new session after previous
close, and listeners check their captured managed wallet. `DiagnosticPolicy` constrains
persisted messages before asynchronous writes; clearing invalidates old queued writes.
See [source audit](anonymity-audit-2026-11.md); these boundaries do not establish native
lifetime synchronization or independent Tor circuits.


## Auxiliary ownership and shared editor iteration

WalletManager retains every unmanaged wallet until native close succeeds. Backup exports
serialize scratch use and profile removal runs through a closed-path registry action.
This is auxiliary ownership, not a global lease over all wallet/native operations.
Legacy proxy onboarding now delegates to NetworkSettings. Native snapshots propagate
failure atomically, and UI actions bind validation/results to their input context.
See [iteration](../development-iteration-2026-11.md).

The independent manual `agent-knowledge-validation.yml` workflow checks Python
validator regressions and instruction structure, with an optional base ref for
committed knowledge synchronization. It requires the owner gate, read-only repository
access and full history; it performs no Android builds or artifact publishing.
Workflow execution remains unverified until an authorized manual CI run.

Android production APKs use `dev.uhden.anon` and `dev.uhden.nero`. The Kotlin and JNI
namespace remains `io.anonero`. See [signing and registration](../android-release-signing.md).
