# How ANONERO manages a wallet

ANONERO is an anonymity-focused Monero wallet; anonymity is its primary goal
with privacy and security as supporting pillars. It builds two Android apps
from the same Kotlin and C++ sources. ANON (`dev.uhden.anon`) is the full wallet.
NERO (`dev.uhden.nero`) holds a view-only wallet and can exchange transaction
data with an offline signer. Both use the `dev.uhden` Kotlin namespace and the
same JNI library. Changing an Android application ID affects installation and
access to app data. Changing a Kotlin class name can break native lookups. No
implementation detail described here is an anonymity or security guarantee.

Gradle maps the `anon` and `nero` source sets to [ANON](../../app/src/dev/uhden/anon/) and [NERO](../../app/src/dev/uhden/nero/). Each owns its launcher artwork and a single non-translatable label. The shared manifest references `@string/app_name`.

The diagrams and paths below follow one process. Kotlin paths are relative to
[the app package](../../app/src/main/java/dev/uhden/).

```mermaid
flowchart TD
    UI[Compose screens] --> VM[ViewModels]
    VM --> H[AnonWalletHandler]
    H --> P[WalletProfileStore and WalletKey]
    H --> T[TransportController]
    H --> M[WalletManager]
    M --> W[Wallet]
    W --> JNI[libanonero.so]
    JNI --> API[Monero Wallet API]
    API --> W2[wallet2]
    W2 -->|Light wallet mode| C[LWS adapter and wire reader]
    W2 -->|Full node mode| RPC[Daemon RPC]
    C --> HTTP[wallet2 HTTP connector]
    RPC --> HTTP
    T -->|Selected route| HTTP
    API -->|listener callbacks through JNI| L[MoneroHandlerThread]
    L --> S[WalletState]
    S --> UI
    S --> N[AnonNeroService notifications]
```

## From process start to unlock

1. `AnonApplication.onCreate` sets the application context and attempts to
   remove the previous diagnostic store and cached exports before DataStore
   opens. It applies the locale, starts wallet-presence initialization and
   configures Koin through `di/AppModule.kt`.
2. The application initializes the wallet manager and notification channels,
   installs logging and crash handling, and removes temporary spend and backup
   files left by interrupted operations. It does not start embedded Tor before
   PIN/profile authentication; the authenticated startup path selects the
   configured node or light wallet server (LWS) route.
3. `ui/MainActivity.kt` sets `FLAG_SECURE`. Wallet presence determines which
   navigation graph to show. `OnboardingGraph` handles creation, recovery and
   import. `HomeGraph` includes the lock screen, transactions, receive, send
   and settings. Screen state belongs in the relevant view model.
4. `services/AnonWalletHandler.kt` resolves the PIN through `WalletProfileStore`.
   A process starts with MAIN as the default. The PIN selects MAIN or DECOY
   without saving the last profile. The resolver performs both derivations,
   using a dummy derivation when there is no decoy.
5. The handler coordinates the wallet password, including legacy credentials,
   with `WalletKey` and Android Keystore. It opens the selected wallet through
   `model/WalletManager.kt`. A profile switch stops if the old wallet cannot
   close. Each authenticated open resets session state, including selections
   and pending shortcuts, even when reopening the same profile.
6. The wallet stays offline during setup. The handler checks the selected
   [network route and service](network-transport.md) before starting refresh.
   An open wallet can remain offline when a service is unavailable.

## Ownership during refresh, lock and close

`services/WalletState.kt` publishes balances, account and output selections,
transaction history, synchronization progress and connection status. The
foreground service uses that status for notifications. Polling the node for
each notification would add observable network activity.

Despite its name, `MoneroHandlerThread` receives callbacks on the calling
wallet2 thread. A delayed callback must check the wallet it captured before
updating state or storing data. Code that suspends during authorization or
credential checks must also recheck the profile, wallet identity and relevant
inputs before publishing a result.

When the user leaves, `MainActivity` can enter background sync. Stealth
auto-lock also handles `onStop` with guards for configuration changes and
permission prompts. The lock overlay covers the navigation graph while
background sync is active. Restoring spend capability requires a successful
native transition with the wallet credential. A failed unlock keeps the
overlay in place. A light wallet cannot use the same background transition.
Locking closes the native light wallet and requires an authenticated reopen.
A background sync fault also requires a fresh unlock. Inspect the
[session lifecycle](jni-boundary.md#lws-session-lifetime) when diagnosing
a refresh that stops during lock.

`ManagedWalletSlot` reserves one canonical wallet path. If initialization
fails after acquisition, the slot still owns the handle for cleanup. Close
hides the wallet while retaining the path reservation. It releases the slot
monitor before calling native close because close can wait for a callback.
A failed close restores visibility. Only a successful close frees the path
for replacement or guarded deletion.

Decoy provisioning and backup rekeying use separate auxiliary wallets.
`RetainedWallets` retains ownership until close succeeds, so a failed close
can be retried before reusing a scratch path. These ownership checks have
limited scope. See the [JNI lifetime rules](jni-boundary.md) before changing
callbacks, transaction disposal or native handles.

## What survives a restart

| Data | Location and scope |
| --- | --- |
| Wallet and key files | Under `filesDir/wallets`, with base names `anon` for MAIN and `anon-alt` for DECOY |
| Profile settings | `WalletProfileStore` maps PIN and passphrase hashes and restore heights to separate keys in `anonPref`. The Koin qualifier `walletPref` selects this file. |
| Wallet password | The `wallet` preferences contain wrapped credentials under `walletSecret-<wallet>`. Android Keystore holds the wrapping key. Legacy readers also handle `walletKey-` entries. |
| Service settings | LWS configuration/consent, transport selection and active RPC endpoint keys belong to each profile. The saved RPC node catalog, logs and cache are shared. The app-private `nodes_store` can contain RPC credentials without Keystore encryption. |
| Tor state | The embedded runtime uses `filesDir/tor` and `cacheDir/tor`. |
| Diagnostics and temporary files | The `logs` DataStore and cache files can remain on disk until cleanup succeeds. They are outside the wallet recovery path. |

`util/backup/BackupHelper.kt` exports only an unlocked MAIN wallet in the
full-wallet build. It serializes scratch operations, verifies the captured
wallet and profile around slow work, and stores the wallet before copying.
The backup password protects the `ANONBAK2` envelope. Version 4 of the inner
payload identifies the credential for the copied wallet. A Keystore-bound
copy uses the seed passphrase after rekeying. A legacy PIN-keyed copy keeps
its PIN. Restore also recognizes earlier payloads and the legacy `Salted__`
envelope. Validate the entire version before choosing a credential.

## What a local observer can learn

`DiagnosticPolicy` maps warnings and errors to reviewed events with coarse
timestamps. Unknown tags, throwable text, QR contents, paths and endpoints
must stay out of storage and exports. A clear invalidates queued writes.
Recheck stealth mode at the actual write and sanitize previously stored
records on read. Diagnostic exports omit device and API identifiers. Each
explicit share uses a fresh file under the existing provider root. Java crash forwarding substitutes a fixed exception
to keep the original message and cause out of the default handler.

Notifications request secret lock-screen visibility. Stealth mode also
limits notification content and suppresses log persistence. Android channel
settings, foreground service activity, native crash records and clipboard
history remain separate exposure paths. Deleting a file cannot guarantee
physical erasure or recall copies the user has shared.

Profiles and accounts can still be linked through the device, a shared
operator, traffic timing or the use of outputs together. See the
[security model](../security/threat-model.md) for the limits of these controls and
the [dependency guide](dependencies.md) for the native and Android build
inputs.

## Session and payment checks

Managed acquisition checks the original wallet2 status inside the reserved
slot. The private JNI configuration step verifies the flavor before enabling
background sync in ANON. NERO and temporary copies skip setup. See the
[ownership sequence](jni-boundary.md#acquire-and-configure-a-session).

A pending payment carries its ordered input request and account in memory.
Review compares the wallet2 amount and route against that request. An
imported unsigned set uses its own wallet2 confirmation. These checks do
not independently authenticate native transaction construction.

The wallet network mutex serializes LWS changes with startup and reconnect.
Saving changed consent revokes the applied route before writing preferences.
See [network transport](network-transport.md) for VPN and proxy limitations.

### Light wallet data path

Android checks consent for the saved server and the selected transport.
`Wallet` passes the approved configuration through JNI to `WalletImpl`.
The [LWS client](light-wallet-server.md) reuses the wallet2 HTTP connector,
the monero-lws wire reader and the Monero transaction engine. The server
learns the public address and private view key during login. It can link
incoming transfers to the wallet even over Tor.

For each ARM ABI, [app CMake](../../app/CMakeLists.txt) links the JNI adapter,
`libwallet_api.a`, `libwallet.a` and their dependencies into `libanonero.so`.
The reader is part of `libwallet.a`. Both products use this same library
layout. See the [native build diagram](../build-and-release.md#3-native-build)
for the source and artifact boundaries.
