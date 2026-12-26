# C++ JNI adapter — Agent Instructions

These instructions apply to `app/src/main/cpp/` and `app/CMakeLists.txt`. The root
`AGENTS.md` remains authoritative for security, language, build, and Git policy.

## 1. Scope and language policy

- This directory contains the project-owned C++ JNI adapter (`anonero.cpp`,
  `anonero.h`).
- Kotlin is the primary language. C++ is the only project-owned native language and is
  used here for the JNI boundary and build glue. Keep wire decoding in
  `external-libs/lws/lws_client.h` alongside wallet2 in the native build.
- Do not add a new native runtime or FFI layer; JNI to C++ is the permanent boundary.
- Do not add new C++ source files unless the JNI boundary genuinely requires it. UI,
  wallet policy, formatting, validation, and cryptography belong in Kotlin or in the
  pinned Monero libraries.
- Do not edit `external-libs/monero` directly. Monero changes are patches under
  `external-libs/patches/` and are applied by `apply.sh`.

## 2. Contract with Kotlin

- Every Kotlin `external fun` / `external get` must have a matching
  `Java_dev_uhden_*` export, and every export should have a Kotlin declaration.
  `scripts/check-jni-contract.py` checks export names and JNI source types,
  four model constructor contracts and four delivered listener callbacks.
  Verify generated signatures and linkage in CI. The receiver of a Kotlin
  object member without `@JvmStatic` is `jobject`, even when unused.
- Known intentional orphans are listed in `scripts/check-jni-contract.py`
  (`Wallet_setSeedLanguage`, `Wallet_getStatusJ`, `Wallet_isSynchronizedJ`). Do not add
  to that list without a documented reason and a Kotlin-side review.
- JNI class names in `JNI_OnLoad` and in `GetMethodID` calls are a binary contract:
  - `dev/uhden/model/TransactionInfo`
  - `dev/uhden/model/Transfer`
  - `dev/uhden/model/WalletListener`
  - `dev/uhden/model/Wallet$Status`
  - `dev/uhden/model/CoinsInfo`
- Constructor signatures are part of the contract. When changing a Kotlin model whose
  primary constructor is called from JNI, update the matching `GetMethodID` signature
  and the argument order together. Relevant sites:
  - `newCoinsInfo` in `anonero.cpp` and `model/CoinsInfo.kt`;
  - `newTransactionInfo` / `newTransferInstance` and `model/TransactionInfo.kt`,
    `model/Transfer.kt`;
  - status construction and `Wallet.Status`.
- Handles are `jlong` values holding raw C++ pointers. They are opaque to Kotlin.
  Never expose a raw pointer, dereference an unchecked handle, or keep a handle after
  the owning object is disposed.
- `PendingTransaction` is released through `Wallet.disposeTransaction` (wallet2 owns
  the object); `UnsignedTransaction` is deleted by
  `Wallet.disposeUnsignedTransaction`. Each wrapper has exactly one native owner. Do
  not add a second owner or a finalizer that races with disposal or wallet close.
- Install a single `MyWalletListener` per wallet during startup before enabling refresh.
  Replace or clear only its global Java target under the listener mutex. A callback
  holding a local reference can finish against that target. Destroy the adapter only
  after successful wallet2 close, which joins the native refresh thread. Failed close
  preserves both opaque handles.

## 3. Memory and JNI rules

Use the existing helpers instead of open-coding:

- `ScopedUtfChars` for borrowed UTF-8; always check `get()` for null.
- `ScopedLocalRef` for local references that must be released before return.
- `ScopedCallbackEnv` for attaching/detaching native callbacks.
- `ScopedAtomicFlagReset` for re-entry guards.
- `java2cpp_long`, `java2cpp_bytes`, `java2cpp_string_array`, `java2cpp_set` for
  conversions.

Transaction and message JNI exports must enclose allocating input conversion in
their catch boundaries. Never pass a partial recipient, amount, or key-image
collection to wallet2. An erased `ArrayList` must be checked before a member is
cast to `jstring`. Preserve pending JVM read exceptions and distinguish an
unreadable message from a successfully read empty byte array.

Additional rules:

- Check every `GetStringUTFChars` result before constructing `std::string`.
  Chained acquisitions must stop when the JVM raises an exception. A UTF failure
  may allocate a fallback Java string only if no exception is pending.
- Release every `GetStringUTFChars` / `GetByteArrayElements` / `GetArrayLength`-paired
  resource. `JNI_ABORT` is correct for input byte arrays that must not be copied back.
- Delete local references in loops and for created `jstring`/`jobject` values.
- Check `env->ExceptionCheck()` after JNI calls that can throw; clear or propagate
  deliberately. Never leave a pending exception while returning a normal value.
- Never throw a C++ exception across the JNI boundary. Catch `std::exception` and
  `...` at the boundary, log a redacted message, and return a status/error string or
  a null/zero handle.
- Validate array lengths before indexing. The multi-destination and fee-estimate paths
  already reject empty or mismatched destination/amount arrays; preserve that.
- Validate `jint`/`jlong` ranges before casting to `uint32_t`, `uint64_t`, or enum
  values.
- Check every incoming network value with `supportedNetwork` before converting
  to a wallet2 enum. Reject negative restore heights before unsigned casts.
  Address and payment ID validation must reject native parse failures without
  logging the input.
- Do not assume Java strings are non-null. Several existing methods check; new ones
  must too.
- Do not add `reinterpret_cast` from arithmetic values or use pointer values as
  integers beyond the handle pattern already in use.

## 4. Concurrency

- Native callbacks may arrive on wallet2 threads. `_listenerMutex` serializes the
  reference swap and acquisition of a local callback reference. Kotlin serializes
  listener mutation with native close on a dedicated monitor distinct from `store()`.
- `ScopedCallbackEnv` attaches the current thread and detaches only if it attached.
  Do not call `DetachCurrentThread` on a thread you did not attach.
- Do not hold `_listenerMutex` while calling into code that can re-enter the listener.
- Do not add blocking waits, sleeps, or network calls in JNI.
- Re-entry guards must be atomic and must reset only on the successful acquisition path
  (`ScopedAtomicFlagReset`).

## 5. Security

- Never log seeds, passphrases, PINs, wallet passwords, Keystore material, proxy
  credentials, or unredacted node credentials. `LOGD` output goes to logcat and may be
  persisted by the Kotlin logging tree.
- Do not add methods that expose the spend key or raw key material to Kotlin unless the
  existing wallet2 API and the Kotlin flow already require it and it is documented.
- Preserve the wallet2 status/error contract. If a native call fails, return a value
  that Kotlin will treat as failure; do not fabricate success.
- Wallet initialization, both proxy setters, LWS login and background-sync start/stop
  report native exceptions through their existing false result. Keep implicit string
  allocations inside the catch boundary and reject negative limits before conversion.
- Seed and key exports keep offset conversion and wallet2 calls inside the native
  catch boundary. A native exception raises a fixed Java error. The legacy mnemonic
  remains a fallback only when Polyseed lookup returns false normally.
- Keep `setTrustedDaemon`, `setProxy`, and light-wallet calls faithful to wallet2. Do
  not “fix” trust by hardcoding a safe-looking value on the native side.
- `Wallet.initJ` forwards the explicit TLS flag and light-wallet mode. Patch 0008 forces
  TLS for `https://` addresses and must not reintroduce autodetect for cleartext/LWS
  HTTPS paths. Upstream manager-level RPC methods keep their own autodetect HTTP client;
  do not use them for HTTPS/LWS until that native path is patched and device-tested.
- Never log `wallet->errorString()`; it may contain wallet paths or node endpoints.
  Return it only through the structured status result.
- Do not weaken validation to make a test or UI path easier.

## 6. Build integration

- `app/CMakeLists.txt` links prebuilt static archives from
  `external-libs/<abi>/`. The app build does not build Monero.
- Monero static archives are linked in a `--start-group`/`--end-group` block because of
  cyclic references. Do not reorder or remove archives without a link review.
- `--exclude-libs,ALL` hides static-library symbols; keep it.
- The desktop path adds `-Wl,-z,noexecstack` for the x86-64 `wallet-crypto` archive.
  Do not apply Android-specific flags to desktop or vice versa without review.
- ABIs are `arm64-v8a` and `armeabi-v7a`. Do not add `x86_64` to the app without a
  corresponding `external-libs` target and CI artifact.
- Do not run CMake or the native build locally. The CI `native` job builds the
  archives; the Android build consumes them.

## 7. Procedure for a new native method

1. Confirm the operation cannot be done with an existing Kotlin/wallet2 method.
2. Add the Kotlin `external` declaration with an explicit, stable name.
3. Add the matching `Java_dev_uhden_...` export with the correct `JNIEnv*`/`jobject`
   parameters.
4. Add a Kotlin wrapper that validates inputs, checks null/status, and maps failures to
   a safe result. Do not let callers see raw handles.
5. Update `scripts/check-jni-contract.py` only if a new intentional orphan is created.
6. If a Kotlin model constructor is involved, update both the constructor and the
   `GetMethodID` signature.
7. Add or update a JVM test only for pure Kotlin logic; native behavior needs CI and a
   device/instrumented test.
8. Require the CI `native` job and the `jni-contract` job before claiming success.

## 8. Static checks

Allowed:

```sh
python3 scripts/check-jni-contract.py
grep -n "GetStringUTFChars" app/src/main/cpp/anonero.cpp
grep -n "NewGlobalRef\|DeleteGlobalRef" app/src/main/cpp/anonero.cpp
grep -n "reinterpret_cast<jlong>" app/src/main/cpp/anonero.cpp
bash -n external-libs/build.sh
```

Forbidden: `cmake`, `make`, `./gradlew`, `docker`, emulator, `adb`.

## 9. Checklist

- [ ] No new C++ file without need; no alternate native runtime or FFI layer.
- [ ] Kotlin declaration and JNI export names match.
- [ ] Constructor signature and field order match the Kotlin model.
- [ ] All JNI strings/arrays/local refs are checked and released.
- [ ] No C++ exception crosses the boundary.
- [ ] Handles have one owner and a defined lifetime.
- [ ] No secret or credential logging.
- [ ] Failure returns are fail-closed and documented.
- [ ] CI `jni-contract` and `native` jobs are the evidence.


Snapshot constructors and list builders must preserve pending JVM errors and fail atomically;
never clear exceptions or skip failed records to return an apparently valid output/history
list. Use ScopedLocalRef for intermediate objects and check each allocation. The two refresh
exports translate native failures into fixed Java errors. closeJ preserves ownership on
false/exception; Kotlin retained resources must not be discarded until close succeeds.
The parity script also guards four model constructor descriptors and parameter order;
generated signatures and listener quiescence still require CI/native review.

Never run `setupBackgroundSync` in wallet acquisition exports. The pinned
wallet2 precondition clears the acquisition status and rejects watch-only
wallets. Preserve the handle for Kotlin ownership, validate status and flavor
in the managed initialization path, and fail closed on setup rejection.
Auxiliary copies do not start sync. Verify NERO import, wrong credentials and
setup rejection followed by failed native close before releasing.

### Coin selection at the JNI boundary

The Kotlin wrapper validates selected outputs against a wallet snapshot. A
malformed caller or failed list read must never broaden that selection. Patch
0005 treats an empty set as automatic input selection, which can link unrelated
outputs in a payment or sweep. Only an explicit empty list requests that mode.
Reject a missing list, invalid key images and duplicate identities before
wallet2. Bound native string conversion before allocating and never record
the images. Java has already allocated the original list and strings.

Preserve the JNI signatures and wallet2's selection and fee rules. CheckJNI
on both ABIs must cover automatic selection, duplicate and malformed entries,
failed reads and valid explicit inputs for single, multiple and sweep payments.
This does not prevent stale snapshots or concurrent close. If valid selection
regresses, hold the release and revert the converter and matching source guard
together. No persisted data needs migration.
