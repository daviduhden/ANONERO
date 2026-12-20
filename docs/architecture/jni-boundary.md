# JNI boundary

Kotlin declares calls to the Monero wallet API as `external` methods.
The C++ adapter in [anonero.cpp](../../app/src/main/cpp/anonero.cpp) and
[anonero.h](../../app/src/main/cpp/anonero.h) exports C symbols named
`Java_io_anonero_*`. These names follow Kotlin's package hierarchy across
both Android application IDs.

## Trace a call

```mermaid
flowchart LR
    K["Kotlin external declaration"] --> E["Java_io_anonero_* export"]
    E --> H["handle lookup (jlong -> pointer)"]
    H --> W["wallet2 C++ API"]
    W --> R["status, primitive, string, or constructed Kotlin object"]
    R --> K
```

The adapter is compiled by `app/CMakeLists.txt`. Monero and its dependencies are prebuilt
by `external-libs/` and linked as static archives. The app does not compile wallet2.

## Keep Kotlin and native declarations in sync

- Every Kotlin `external fun`/`external get` should have a matching export. The static
  checker is `scripts/check-jni-contract.py`.
- The checker compares export names, four listener callback descriptors and
  constructor descriptors and parameter order for `CoinsInfo`, `Transfer`,
  `TransactionInfo` and `Wallet.Status`. Two arguments of the same type can
  change places without changing the JVM descriptor. Review native call sites
  as well as parameter names when a constructor changes.
- `JNI_OnLoad` caches global references to
  `java/util/ArrayList`, `io/anonero/model/TransactionInfo`, `io/anonero/model/Transfer`,
  `io/anonero/model/WalletListener`, `io/anonero/model/Wallet$Status`, and
  `io/anonero/model/CoinsInfo`.
- If a Kotlin class is renamed or moved, update `JNI_OnLoad` and every `FindClass`/
  `GetMethodID` before expecting the app to start.

## Apply a network route

`WalletManager.setProxyJ` and `Wallet.setProxyJ` receive the wallet2 proxy URI. ANONERO
sends an explicit `socks5://host:port` (bracketed IPv6) so `.onion`/`.i2p` names are
resolved by the proxy, and sends an empty string to clear the proxy in system-VPN mode.
A successful setter means wallet2 accepted the connector. Reachability is
a separate check. JNI exposes no native proxy getter, so the handler must keep
the manager and live wallet aligned when applying or clearing a route. See
[network transport](network-transport.md) for rollback and authorization.

## Convert values

| Kotlin / JNI | Native representation | Notes |
| --- | --- | --- |
| `String` / `jstring` | `std::string` | JNI modified UTF-8. Use `ScopedUtfChars` and check `get()` for null |
| `Long` / `jlong` | `int64_t` or pointer | Handles are raw pointers encoded as `jlong` |
| `Int` / `jint` | `int`/enums | Validate range before casting to unsigned or enum types |
| `Boolean` / `jboolean` | `bool` | `JNI_TRUE`/`JNI_FALSE` |
| `ByteArray` / `jbyteArray` | byte buffer | Message helpers copy input. The legacy hash borrows input and releases it with `JNI_ABORT` |
| `Array<String>` / `jobjectArray` | `std::vector<std::string>` | Validate lengths before pairing with amounts |
| `ArrayList<String>` / `jobject` | `std::set<std::string>` | Used for key-image selection |
| `List<...>` / `jobject` | `ArrayList` construction | `newCoinsInfo`, `newTransactionInfo`, `newTransferList` |
| Kotlin object with `handle: Long` | pointer to wallet2 object | Lifetime is owned by the wallet layer |

## Track native ownership

| Kotlin wrapper | Native object | Owner / release |
| --- | --- | --- |
| `Wallet` | `Monero::Wallet*` | `WalletManager.close` calls `closeJ` |
| `TransactionHistory` | `Monero::TransactionHistory*` | Borrowed from the wallet until close |
| `Coins` | `Monero::Coins*` | Borrowed from the wallet until close |
| `PendingTransaction` | `Monero::PendingTransaction*` | Created by wallet transaction methods. Disposed by `Wallet.disposeTransaction` or when the wallet replaces it |
| `UnsignedTransaction` | `Monero::UnsignedTransaction*` | Loaded from an unsigned file. Disposed through `disposeUnsignedTransaction` and released before `Wallet.close` |
| `Wallet.listenerHandle` | `MyWalletListener*` | Installed by `setListenerJ`. Successful `closeJ` releases the Java target and deletes the adapter |
| `CoinsInfo`, `TransactionInfo`, `Transfer` | Kotlin objects constructed from C++ | Owned by Kotlin after construction |

`getHandle` in `anonero.h` performs no lifetime validation. It trusts that Kotlin only
passes a handle created from a live native object. Do not persist handles, send them over
IPC, or use them after a successful close. The [wallet lifecycle](overview.md)
explains how `ManagedWalletSlot` keeps a path reserved during close and how
`RetainedWallets` tracks auxiliary wallets for retry. A captured Java reference
alone cannot keep the underlying native object alive.

## Coordinate callbacks and close

- Wallet2 may invoke listener callbacks on its refresh thread.
- `_listenerMutex` protects the global Java target and acquisition of a local reference.
  Callbacks invoke Kotlin outside the mutex, using the target they acquired.
- `ScopedCallbackEnv` calls `attachJVM`. It detaches the thread only when it was the one that
  attached it. Do not call `DetachCurrentThread` on an already-attached thread.
- Callback work runs inline on the calling thread. The Kotlin listener can refresh
  local state, store the wallet, or restart its connection. Keep that execution context
  in mind when changing callback work or locks held during close.
- The adapter delivers `updated`, `refreshed`, `newBlock`, and
  `unconfirmedMoneyReceived`. `moneySpent`/`moneyReceived` are no-ops in this adapter.
- The first `setListenerJ` installs an adapter before refresh starts. Later calls replace
  or clear its global Java target. A callback holding a local reference can finish against
  the previous target.
- Kotlin serializes listener mutation and native close under a dedicated monitor. After
  wallet2 confirms close, `closeJ` zeros the wallet and listener handles and releases the
  adapter. Failed close preserves both handles. History and coin handles are still
  borrowed and must be kept within the owning wallet's lifetime.

## Return failures to Kotlin

Check the return convention of each export before interpreting its result.

- status enum (`Wallet::Status`, `PendingTransaction::Status`,
  `UnsignedTransaction::Status`)
- `null`/`0` for an object or string that could not be produced
- `false` for a failed boolean operation
- an operation-specific error string for the caller
  (`submitTransaction`, `importOutputs`, `importKeyImages`, `signAndExportJ`)
- `wallet->errorString()` when wallet2 reports failure without throwing.

Creation, open, recovery, and wallet-init exports return `0`/false when a required Java
string cannot be converted or when wallet2 returns a null wallet. They check the pointer
before invoking `setupBackgroundSync` or `init`. Transaction input conversion rejects the
batch on an unreadable element. History and coins refresh preserve an existing JVM
exception or raise a fixed Java failure when snapshot conversion cannot complete.

Exports must catch C++ exceptions and use the operation's failure contract. The static
symbol check covers names and model constructors. Exception containment requires a
separate review of each export.

Message signing and verification accept a readable zero-length byte array.
If a read fails, leave the Java exception pending and stop before calling
wallet2. A failed snapshot conversion must discard the partial list. Keep
container allocation and conversion inside the C++ exception guard and check
the runtime type of each element in an erased key-image collection.

Two additional transaction checks apply.

- `createTransactionMultDestJ` and `estimateTransactionFeeJ` reject empty inputs
  and unequal destination and amount counts.
- `importKeyImages` uses an atomic re-entry guard so concurrent imports cannot interleave.

## Manage borrowed memory

- Use `ScopedUtfChars` for borrowed UTF-8, `ScopedLocalRef` for local references, and
  `ScopedCallbackEnv` for callbacks.
- Check every `ScopedUtfChars::get()` result for null before constructing a `std::string`.
  The scoped wrapper releases the JNI string on every return path.
- Release every array/local reference on every return path.
- `java2cpp_bytes` treats the Java array as input. `slowHash` releases it with `JNI_ABORT`
  because the Java buffer must not be modified.
- Delete local references for constructed Kotlin objects after adding them to a list.
- Do not throw C++ exceptions across the boundary. Catch `std::exception` and `...` at the
  export.
- Validate `jint`/`jlong` before casting to `uint32_t`, `uint64_t`, or wallet2 enums.

## Review and sign the same transaction

- `Wallet.createTransactionJ`, `createTransactionMultDestJ`, and
  `createSweepTransaction` return a `jlong` handle. `0` means construction failed. All
  three validate nulls, ranges, and exceptions before returning.
- `PendingTransaction.commit("", true)` commits immediately. A nonempty filename asks
  wallet2 to write an unsigned/signed file instead.
- `UnsignedTransaction.confirmationMessageJ` returns wallet2's summary built from
  `splitted_dsts`. This is the review source. The scalar address/amount/fee getters are
  advisory.
- `UnsignedTransaction.signJ` signs the **loaded** object. `Wallet.signAndExportJ` reloads
  the file from disk. Reloading permits the file to change after review.
  Preserve the loaded object through confirmation and signing.
- NERO cannot bind an imported signed file to the reviewed destinations,
  change and fee. Its UI keeps signed-file broadcast disabled.
- `Wallet.getHistoryJ` and `getCoinsJ` return borrowed pointers. They must not outlive the
  wallet.
- `Coins.setFrozenJ`/`thawJ` use the output public key. Transaction construction uses the
  key image.

## Preserve legacy entry points

- `KeyStoreHelper.slowHash` is the legacy CryptoNight path used by CrazyPass. Kotlin
  selects which historical variant to try, including the ARM32 restriction. Native code
  checks the buffer length for legacy prehashed modes and returns a 32-byte hash. Kotlin
  zeroes it after encoding. This path exists for compatibility with stored credentials.
- `Wallet_setSeedLanguage`, `Wallet_getStatusJ`, and `Wallet_isSynchronizedJ` are intentional
  orphan exports retained for compatibility. They are allowlisted in
  `scripts/check-jni-contract.py`. Adding another requires a documented reason.

## Protect sensitive data

- Existing seed and private-key accessors return sensitive values to Kotlin for reviewed
  flows. Treat any additional export as a change to the secret-handling boundary.
- Native adapter diagnostics are fixed warning and error literals. Android sends them to
  logcat and the desktop adapter writes them to stderr. Keep credentials and wallet
  details out of both streams.
- Keep `wallet->errorString()` out of logs. It can contain a file path or node
  endpoint. Log the operation and use the structured status for the UI.
- Do not weaken `setTrustedDaemon(false)` for LWS on the native side.
- LWS and daemon RPC share transport configuration. `Wallet_initJ` passes the mode to
  wallet2, and `Wallet_lightWalletLogin` performs the LWS login. `https://` depends on
  `0008-enforce-tls-for-https-daemon-address.patch` forcing SSL support in the Monero
  wallet API. Do not reintroduce autodetect for a clearnet endpoint.
- Keep the wallet's proxy and trust state consistent with the Kotlin security policy. The
  native layer must not silently fall back to a direct connection.

## Review a boundary change

1. Trace the Kotlin declaration through the export and its wallet2 call.
   Compare class names, JVM descriptors, constructor arguments and callback
   signatures with [the contract checker](../../scripts/check-jni-contract.py).
2. Follow every failure path, including a pending Java exception, failed
   allocation, invalid handle and failed native close. Confirm that each
   buffer, reference and transaction has one responsible owner.
3. Check that the caller can distinguish failure from valid empty data.
   Confirm that diagnostics contain only reviewed literals.
4. Use the native build and instrumented tests to verify bytecode, linking
   and behavior. Exercise listener replacement, callbacks delayed across
   close, failed close and retry, and session replacement. Symbol matching
   alone cannot establish callback quiescence or exception containment.

See the [dependency guide](dependencies.md) for the patched wallet API
and the [security model](../security-model.md) for transaction and
credential handling.
