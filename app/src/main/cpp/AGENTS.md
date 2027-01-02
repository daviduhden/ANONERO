# C++ JNI adapter — Agent Instructions

These rules cover `app/src/main/cpp/` and `app/CMakeLists.txt`.
Follow the [root policy](../../../../AGENTS.md), the
[Android rules](../../../AGENTS.md) and the
[native JNI procedure](../../../../.agents/skills/native-jni/SKILL.md).
Use the [JNI reference](../../../../docs/architecture/jni-boundary.md)
for the current ownership and failure contracts.

## 1. Scope and language policy

- Keep one project-owned C++ adapter in `anonero.cpp` and `anonero.h`
  and one `libanonero.so`. Add a C++ source only when the boundary
  requires it. Do not introduce another runtime or FFI layer.
- Keep Android UI and wallet policy in Kotlin. Use the pinned Monero
  implementation for wallet and cryptographic operations. Keep LWS
  decoding with wallet2 in `external-libs/lws/lws_client.h`.
- Follow the [native dependency rules](../../../../external-libs/AGENTS.md)
  for patches. Never edit the Monero submodule directly.

## 2. Contract with Kotlin

- Match every Kotlin external method or property getter to its
  `Java_dev_uhden_*` export. Check the return type, receiver and
  arguments. A Kotlin object member without `@JvmStatic` receives
  `jobject`. Verify generated signatures and linkage separately.
- Preserve the three [legacy exports](../../../../docs/architecture/jni-boundary.md#preserve-legacy-entry-points).
  A new unmatched export needs a documented reason and Kotlin review.
- Keep `JNI_OnLoad` class names, four listener method descriptors and
  four model constructor descriptors in sync with Kotlin. Check
  argument order in `newCoinsInfo`, `newTransactionInfo`,
  `newTransferInstance` and status construction. Equal JVM types can
  hide transposed fields. Preserve [R8 rules](../../../proguard-rules.pro).
- Treat handles as process-local opaque `jlong` pointers. Never log,
  persist or expose them to the UI. A nonzero value cannot prove a
  live object. Identify the owner before each lookup and again
  after suspension.
- The manager owns the wallet. History and coins borrow pointers.
  Invalidate the borrowed handles only after native close succeeds.
  Use `wallet->disposeTransaction` for a pending transaction and
  `disposeUnsignedTransaction` for the owned unsigned object.
  Do not add a competing finalizer. Review disposal failure separately
  from wallet close, since clearing the draft slot precedes both.

## 3. Memory and JNI rules

Use `ScopedUtfChars`, `ScopedLocalRef`, `ScopedByteArrayElements`,
`ScopedCallbackEnv` and `ScopedAtomicFlagReset`. Check acquisitions
and allocations before use. Release local references in loops.
Use `JNI_ABORT` for input arrays. Return a constructed list through
`ScopedLocalRef::release()` only when all rows succeeded.

Preserve a pending Java exception when converting inputs or snapshots.
Stop before acquiring another string or allocating a fallback result.
Check `ExceptionCheck()` after calls that can raise a JVM exception.
Check every `GetStringUTFChars` result before constructing a string.
Guard allocations and wallet2 calls inside the export's exception
boundary. Never propagate a C++ exception through JNI.

Validate lengths and element types before casting or indexing. Keep
`java2cpp_long`, `java2cpp_bytes`, `java2cpp_string_array` and
`java2cpp_set` atomic. A failed read cannot produce a partial list,
an empty selection or an apparently valid message. Reject empty or
unequal recipient and amount arrays in construction and estimation.

Check signed ranges before casting to unsigned or enum values.
Use `supportedNetwork` for the three network types. Reject negative
restore heights and validate address and payment ID input without
logging it. Check native amounts, heights, metadata and collection
sizes before narrowing. Never encode arithmetic values as pointers.

## 4. Concurrency

- Install one `MyWalletListener` before refresh. Under
  `_listenerMutex` replace the global Java target or acquire a local
  callback reference. Release the mutex before calling Kotlin.
  A callback can still hold an earlier target.
- Use the calling thread's `JNIEnv`. Detach only a thread attached by
  the current callback helper. Serialize Kotlin listener changes
  with native close using the dedicated lifecycle monitor, separate
  from `store()`.
- Preserve wallet and listener handles on failed close. Destroy the
  adapter only after wallet2 confirms close. Never infer that all
  other native callers have stopped from a listener swap alone.
- Keep re-entry guards atomic. Reset only a flag this invocation
  acquired. Do not add network calls, waits or sleeps to JNI.
- Review wallet callbacks against the Kotlin lock order. When both
  locks are required, acquire `walletNetworkMutex` before
  `transportApplyMutex`. Avoid waiting on a lock held by a caller
  joining the callback thread.

## 5. Security

Keep native diagnostics to fixed warning and error literals. Never
log wallet data, secrets, endpoints, credentials, exception text or
`wallet->errorString()`. Return the latter only through structured
status. Preserve reviewed key access paths. Never expose additional
key material unless both the existing wallet2 API and the documented
Kotlin flow require it.

Preserve the [per-operation failure contract](../../../../docs/architecture/jni-boundary.md#return-failures-to-kotlin).
Never weaken validation to accommodate a test or screen.

- Never call `setupBackgroundSync` in an acquisition export. It can
  clear a prior failure and rejects watch-only wallets. Validate the
  handle, original status and flavor before managed setup. Keep
  auxiliary wallets out of sync. Retain ownership on failed close.
- Wallet initialization, proxy and trust setters, LWS login and
  background sync start or stop must report failures through their
  checked Boolean results. Reject negative limits before conversion.
- Void network controls must raise a fixed Java error on an
  unavailable handle or native exception. Check all revocation steps
  even if an earlier one failed. A partial stop requires a fresh
  authenticated session.
- Keep seed offsets and key reads within the exception boundary.
  Only a normal false Polyseed result permits legacy mnemonic
  fallback. Report native exceptions with a fixed Java error.
- Keep trust disabled for RPC and LWS initialization. Check the
  actual wallet2 flag. A full-node key image decision applies to
  one reviewed import. Patch 0014 must compare the approved endpoint
  inside the native watch-only operation. Reject attempts to enable
  daemon trust through JNI. Check concurrent refresh and failed reset.
  No LWS path may elevate trust.
- Forward the explicit TLS flag and wallet mode. Keep patch 0008
  enforcing HTTPS. Keep manager-level RPC methods out of HTTPS
  and LWS paths pending native changes and device verification.

## 6. Build integration

`app/CMakeLists.txt` links prebuilt static archives under
`external-libs/<abi>/`. Keep the `--start-group` and `--end-group`
link group for cyclic references and `--exclude-libs,ALL` for symbol
visibility. Review archive order and dependencies together.

Preserve `arm64-v8a` and `armeabi-v7a`. Desktop x86-64 uses
`-Wl,-z,noexecstack` for the wallet-crypto archive. Keep desktop
and Android targets separate. An Android ABI change needs matching
archives, build definitions, packaging and CI evidence.

## 7. Procedure for a new native method

1. Confirm no existing Kotlin or wallet2 call satisfies the need.
   Record the asset, inputs, ownership, failure contract and rollback.
2. Add the Kotlin declaration, validating wrapper and matching export.
   Check `JNIEnv*`, receiver, argument types and return convention.
3. Update affected model constructors, method lookups, R8 rules and
   source checks together. Verify successful and failed conversions.
4. Add synthetic regression coverage. Pure Kotlin checks cannot cover
   native lifetime. Require native compilation, Android linkage and
   instrumented evidence before reporting verified behavior.

## 8. Static checks

```sh
python3 scripts/check-jni-contract.py
python3 scripts/check-native-diagnostics.py
rg -n 'GetStringUTFChars|ReleaseStringUTFChars|ExceptionCheck' app/src/main/cpp
rg -n 'NewGlobalRef|DeleteGlobalRef|reinterpret_cast<jlong>' app/src/main/cpp
bash -n external-libs/build.sh
```

Keep local work static. Never run CMake, make, Gradle, containers,
emulators, adb or tests locally.

## 9. Checklist

- [ ] Kotlin, exports, constructors, callbacks and keep rules agree.
- [ ] Resources have an owner through failure, disposal and close.
- [ ] Allocations, exceptions and list conversions fail atomically.
- [ ] No credential or identifying wallet data reaches diagnostics.
- [ ] Setup, routing and review checks match current callers.
- [ ] Require both `jni-contract` and `native` in authorized CI.
      Distinguish the Android build and optional instrumented jobs.
      Record missing device evidence for both ARM targets.

### Coin selection at the JNI boundary

Patch 0005 treats an empty set as automatic input selection. Only a
successfully read empty list may request that mode. A failed read must
never broaden the inputs and link unrelated outputs. Require non-null
lists for single, batch and sweep construction. Bound conversion
before allocation, reject malformed or duplicate key images and keep
them out of diagnostics.

Check automatic and explicit selections on both ABIs with CheckJNI,
including failed reads and duplicates. A valid list cannot prove
that a snapshot stayed current through construction. On regression,
hold distribution and roll back the converter and matching guard
together without migrating persisted data.
