# How ANONERO manages a wallet

This guide follows the 2.5.2 source. For the controls in a
published APK, start with the [wallet guides](../README.md#use-the-wallet).
The [release record](../reference/release-history.md) identifies the
corresponding source revision.

ANONERO builds two Android apps from one Kotlin and C++ codebase.
Both use the `dev.uhden` namespace and load `libanonero.so`. The app
ID determines which installation owns each sandbox. JNI looks up Kotlin
classes by their package names.

| App | Production ID | Wallet capabilities | Flavor resources |
| --- | --- | --- | --- |
| ANON | `dev.uhden.anon` | Full wallet. Can sign locally, including offline. | [app/src/dev/uhden/anon/](../../app/src/dev/uhden/anon/) |
| NERO | `dev.uhden.nero` | View-only wallet. Can prepare unsigned payments for a separate signer. | [app/src/dev/uhden/nero/](../../app/src/dev/uhden/nero/) |

Each flavor supplies its launcher artwork and a nontranslatable
`app_name` for the shared manifest. Both support debug, stageNet and
release builds. Debug uses the `.debug` suffix and stageNet uses
`.stagenet`. Only stageNet selects the Monero staging network.
See the [build toolchain](dependencies.md#build-toolchain) and
[security model](../security/threat-model.md) for compatibility and trust limits.

## Components and data flow

The diagram follows one process. Kotlin paths are relative to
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
   installs logging and crash handling, and attempts to remove temporary
   spend and backup files left by interrupted operations. Embedded
   Tor waits for PIN and profile authentication. Authenticated startup
   selects the configured node or light wallet server (LWS) route.
3. [MainActivity](../../app/src/main/java/dev/uhden/ui/MainActivity.kt)
   applies `FLAG_SECURE` and holds the splash screen until an I/O check
   of `WalletProfileStore.anyWalletExists` completes. That check covers
   the MAIN file and a configured DECOY. A `SecurityException` during
   the check selects the existing-wallet path. The earlier default-file
   check in `AnonConfig` alone cannot decide which graph to open. On
   a cold start the activity discards the saved instance bundle. Only
   recreation with a retained owner passes it to the framework.
   Version 2.4.0 passed saved state through on cold starts too. See
   [screen ownership](design-system.md#navigation-and-state) for the
   distinction between PIN entry and the lock overlay.
4. `services/AnonWalletHandler.kt` resolves the PIN through `WalletProfileStore`.
   A process starts with MAIN as the default. The PIN selects MAIN or DECOY
   without saving the last profile. The resolver checks both gates and
   does dummy work if no duress credential is present. See the
   [limits of PIN verification](../security/threat-model.md#pin-keystore-and-migration).
5. The handler coordinates the wallet password, including legacy credentials,
   with `WalletKey` and Android Keystore. It opens the selected wallet through
   `model/WalletManager.kt`. A profile switch stops if the old wallet cannot
   close. Each authenticated open resets session state, including selections
   and pending shortcuts, even when reopening the same profile.
6. Before refresh, the handler reads profile-specific service settings
   and checks the [route and destination](network-transport.md). An empty
   RPC host with LWS disabled skips network startup. Applying settings
   can later select a node. Both flavors have network permission, so
   keeping an offline signer disconnected also requires device controls.

### Creating a new profile

The presence check determines navigation. It cannot authorize overwriting
wallet files. Creation, decoy provisioning and backup restore must
separately check for existing files, credentials and recovery artifacts.
[WalletProfileStore](../../app/src/main/java/dev/uhden/util/WalletProfiles.kt)
has distinct checks for an empty destination and for a usable decoy.
Incomplete artifacts can block creation without yielding a usable wallet.

In the 2.5.2 source, `resetEndpointConsent` removes the target
profile's LWS settings before provisioning. MAIN onboarding keeps the
current node fields. The reset itself cannot establish when those
fields were chosen. Decoy creation and backup restore clear active
node fields too. This operation does not clear the shared
node catalog or disable automatic selection. See
[backup compatibility](../user/backups.md) before interpreting settings
in an older archive.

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

When the user leaves, `MainActivity.onUserLeaveHint` requests background
sync. With stealth and auto-lock enabled, `onStop` also requests it.
The `onStop` path skips configuration changes and activity shutdown.
In development, a permission prompt can defer a lock for five seconds.
A document picker has a separate 30-second grace period, retained across
live activity recreation. The activity checks elapsed time including
sleep before forwarding the result. Screen-off, expiry or resuming
without a result requests a lock and invalidates the selection. A
late response becomes a cancellation without document data. Shares,
browsers and device settings follow the usual leave policy.

The activity observes `backgroundSyncFlow`. A true value locks the UI.
It does **not** prove that wallet2 is syncing. On lock,
[WalletState](../../app/src/main/java/dev/uhden/services/WalletState.kt)
first hides the wallet and drops transient route data. A lock request is
latched even when no wallet is visible; onboarding forms are removed
from composition, clear focus and sensitive state, and an unconfigured
no-wallet overlay is dismissed back to the welcome step after that
cleanup, except while provisioning retains only its needed CREATE
passphrase until seed display. Fresh unlock waits for route, initialization and login
readiness before clearing the lock gate. It attempts to
dispose of a pending draft under the operation locks.

| Session when locking | Native transition in the 2.5.2 source | Requirement to return |
| --- | --- | --- |
| NERO | Skip the spend-key transition. The view-only session can remain open. | Authenticate against the current owner. |
| ANON using an applied full-node route | Try to start wallet2 background sync. | Check the PIN and stop native background sync with the wallet credential. |
| ANON with LWS, offline or without an applied route | Pause refresh, set offline and try to close the managed wallet. | Reopen with authentication. |
| Failed native transition | Record a fault and attempt to revoke network access. Neither key disposal nor socket closure follows from a locked screen. | Treat the old session as unusable. Require a fresh authenticated open. |

The NERO branch runs before the light-wallet check. Distinguish it
from the [ANON light-wallet lifecycle](jni-boundary.md#lws-session-lifetime).
Configuration changes keep the service owners. On ordinary activity
teardown the app attempts a store, close and Tor shutdown, clears
transient files and notifications, then requests process termination.
An abrupt process death can bypass cleanup.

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
| Service settings | Profile-specific LWS consent, transport selection and active RPC endpoint. The RPC node catalog in app-private `nodes_store` is shared and can hold credentials without Keystore encryption. |
| Presentation | The app's theme, language and stealth preferences can affect more than one profile. A decoy does not create another Android sandbox. |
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

The [security model](../security/threat-model.md) explains how local observers
can link activity through notifications, diagnostics, clipboard history
and shared state. An app sandbox cannot protect a copy already exported
to another application.

## Session and payment checks

Managed acquisition checks the original wallet2 status inside the reserved
slot. The private JNI configuration step verifies the flavor before enabling
background sync in ANON. NERO and temporary copies skip setup. See the
[ownership sequence](jni-boundary.md#acquire-and-configure-a-session).

[HomeRoutes](../../app/src/main/java/dev/uhden/ui/home/graph/routes/HomeRoutes.kt)
holds payment requests in process memory. A route token looks up the
request, which captures the draft kind, exact native wrapper identity,
single-recipient amount and ordered fields. The review screen validates
that identity before publishing and again before each action; lock or
request loss clears the retained request. A replacement before the
first lookup, wrong-kind or cross-role import fails closed. Imported
unsigned sets use their own wallet2 confirmation. See the
[review scenarios](../development/validation.md#failure-and-recovery-scenarios).

The wallet network mutex serializes LWS changes with startup and reconnect.
Saving changed consent revokes the applied route before writing preferences.
See [network transport](network-transport.md) for VPN and proxy limitations.

## Light wallet data path

Android checks consent for the saved server and the selected transport.
`Wallet` passes the approved configuration through JNI to `WalletImpl`.
The [LWS client](light-wallet-server.md) reuses the wallet2 HTTP connector,
the monero-lws wire reader and the Monero transaction engine. The server
receives the public address and private view key during login and
subsequent scan requests. It can link incoming transfers to the
wallet even over Tor.

For each ARM ABI, [app CMake](../../app/CMakeLists.txt) links the JNI adapter,
`libwallet_api.a`, `libwallet.a` and their dependencies into `libanonero.so`.
The reader is part of `libwallet.a`. Both products use this same library
layout. See the [native build diagram](../build-and-release.md#native-build)
for the source and artifact boundaries.
