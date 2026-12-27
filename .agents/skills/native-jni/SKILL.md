---
name: native-jni
description: "Use when touching ANONERO's C++ JNI adapter or the Kotlin/native boundary: external declarations, JNI exports, handles, callbacks, native memory, or app/CMakeLists.txt. Also use when reviewing JNI symbol parity."
---

# Native JNI boundary

## When to use

- Adding, changing, or reviewing a Kotlin `external` method and its C++ export.
- Changing a Kotlin model whose constructor is called from JNI.
- Reviewing native handle lifetime, callbacks, local/global references, exceptions, or
  memory.
- Changing `app/CMakeLists.txt` linkage.
- Auditing `scripts/check-jni-contract.py` output.

Do not use for wallet policy (use `monero-wallet`) or pure C++ upstream work
(`external-libs/AGENTS.md`).

## Read first

- `AGENTS.md`
- `app/AGENTS.md`
- `app/src/main/cpp/AGENTS.md`
- `app/src/main/cpp/anonero.cpp`
- `app/src/main/cpp/anonero.h`
- `app/CMakeLists.txt`
- `app/src/main/java/dev/uhden/model/Wallet.kt`
- `app/src/main/java/dev/uhden/model/WalletManager.kt`
- `app/src/main/java/dev/uhden/model/Coins.kt`
- `app/src/main/java/dev/uhden/model/PendingTransaction.kt`
- `app/src/main/java/dev/uhden/model/UnsignedTransaction.kt`
- `scripts/check-jni-contract.py`

## Invariants

- No alternate native runtime or FFI layer. No new C++ file unless the JNI boundary
  truly requires it.
- Kotlin `external` name and `Java_dev_uhden_<package>_<Class>_<method>` export must
  match exactly. The static script checks external symbols, source-level JNI
  types, four model constructor contracts and four listener callbacks. Review
  the receiver, return type and each parameter. Use `jobject` for instance
  methods including Kotlin object members and `jclass` for static methods.
  Generated signatures, bytecode and linkage require CI.
- JNI class names and constructor signatures are binary contracts. Update Kotlin and
  C++ together:
  - `dev/uhden/model/TransactionInfo`
  - `dev/uhden/model/Transfer`
  - `dev/uhden/model/WalletListener`
  - `dev/uhden/model/Wallet$Status`
  - `dev/uhden/model/CoinsInfo`
- Handles are opaque `jlong` pointers. Never expose them to UI code or dereference an
  unchecked value.
- Keep one native listener adapter installed from startup through successful wallet2 close.
  `setListenerJ` replaces or clears the global Java target under the listener mutex. An
  in-flight callback retains a local reference to its original target. Kotlin serializes
  listener updates with close on its listener lifecycle monitor. Failed close preserves
  both handles.
- Never let a C++ exception cross into Kotlin. Catch at the boundary and return a
  fail-closed result.
- Check and release every JNI string/array/local reference; check `ExceptionCheck()`.
- Validate every erased Java object-array element with `IsInstanceOf` before casting to
  `jstring`; `java2cpp_string_array` and `java2cpp_set` both preserve this fail-closed
  boundary and have static mutation coverage.
- No secrets or credentials in `LOGD`/`LOGE`.
- Validate array lengths and integer ranges before casting.

## Release hardening checks

- Match wallet2 argument order explicitly: `startMining(address, threads, background, ignore_battery)`
  takes a thread count before booleans. Do not leave implicit `jboolean` ordering to the call.
- Do not copy a default-constructed `Monero::optional<T>` with an uninitialized value; pass a
  default prvalue or value-initialize the optional.
- Credentials and proxy/daemon strings passed to wallet2 must use `WipedString`; do not create
  temporary `std::string` conversions from `ScopedUtfChars`.
- `getTxKey`/`getUserNote` validate 64-hex transaction hashes and map wallet2 failure status to
  a fixed JVM error while preserving a successful empty string. `getPolyseed` keeps the same
  background-sync guard as the legacy seed read.
- Native static policy checks cover these call semantics, optional/prvalue use, credential
  wiping, failure status checks and the Polyseed guard; keep them fail-closed.

## Procedure

1. **Confirm the boundary is necessary.** Can wallet2 or Kotlin already do it? If not,
   proceed.
2. **Add the Kotlin declaration.** Use a stable name; add a Kotlin wrapper that
   validates inputs and maps failure to a safe value.
3. **Add the export.** Match the JNI signature exactly. Use existing helpers
   (`ScopedUtfChars`, `ScopedLocalRef`, `ScopedCallbackEnv`, `java2cpp_*`).
4. **Check the contract.** If a Kotlin model constructor is involved, update the
   `GetMethodID` signature and argument order in `newCoinsInfo` /
   `newTransactionInfo` / `newTransferInstance`.
5. **Handle failure.** Return `null`, `0`, `false`, or a status string that Kotlin
   already treats as failure. Do not return a plausible success on error.
6. **Document lifetime.** State who owns the returned handle and how it is released.
7. **Review the parity script.** Extend `JNI_TYPES` and mutation coverage for
   new types. Verify erased objects separately. Add a comment explaining
   why the export/declaration is unmatched.
8. **Do not build locally.** Require CI `jni-contract` and `native`; device behavior
   requires instrumented CI.

## Static checks

```sh
python3 scripts/check-jni-contract.py
grep -n "GetStringUTFChars" app/src/main/cpp/anonero.cpp
grep -n "ReleaseStringUTFChars" app/src/main/cpp/anonero.cpp
grep -n "NewGlobalRef\|DeleteGlobalRef" app/src/main/cpp/anonero.cpp
grep -n "ExceptionCheck" app/src/main/cpp/anonero.cpp
grep -n "reinterpret_cast<jlong>\|static_cast<jlong>" app/src/main/cpp/anonero.cpp
grep -n "LOGD\|LOGE" app/src/main/cpp/anonero.cpp
```

For each `GetStringUTFChars`, confirm a null check and a release on every path. For
each `GetMethodID`, confirm the class and signature still match Kotlin.

## Completion criteria

- [ ] Kotlin declaration and export names match.
- [ ] Constructor signatures and field order match the model.
- [ ] All JNI resources checked and released.
- [ ] No C++ exception crosses the boundary.
- [ ] Handle ownership and lifetime documented.
- [ ] Failure is fail-closed.
- [ ] No secret logging.
- [ ] `check-jni-contract.py` passes; native/CI evidence is required.


Project-owned native diagnostics permit fixed warning/error literals only; verbose/debug/
info lifecycle logging and arbitrary `.what()` disclosure are forbidden. wallet2 logging
initializes silent at JNI load and logger init. Keep `scripts/check-native-diagnostics.py`
passing, without claiming full exception containment or callback/handle lifetime proof.


`check-jni-contract.py` now validates CoinsInfo, Transfer, TransactionInfo and Wallet.Status
constructor parameter order plus derived JVM descriptors. It does not prove every export
signature. Output/history snapshot conversion fails atomically, checks allocations and uses
ScopedLocalRef; refresh errors preserve JVM failures or raise a fixed Java error. Keep the
CI-only mutation tests under scripts/tests; never execute them locally under agent policy.

A pending JNI read error must stop the current operation. Preserve the distinction between an empty message and unreadable bytes, check erased key-image element types, and place native input allocations within exception handling.

If a conversion leaves a JVM exception pending, stop the operation before
another JNI string acquisition or result allocation. A normal null input can
still use an established fallback when no exception is pending. Include CheckJNI
in the failure-path verification for changes to this boundary.

Keep seed offset conversion and wallet2 seed/key reads inside the JNI catch
boundary. Use a fixed JVM error on native failure and preserve pending JVM
exceptions. A failed Polyseed lookup may reach the legacy mnemonic only when
wallet2 returns normally with false. Secret display callers must surface the
localized failure without logging material or treating the failed read as an
unlock. See [seed JNI failure paths](../../../docs/architecture/jni-boundary.md).

Keep allocating transaction review accessors inside a native exception boundary.
A failed read must raise a fixed Java error rather than collapse into an ordinary
zero, empty string, or empty summary. Publish review ownership only after the
review model is built from the authoritative transaction data.

Native status snapshots must also work on the error path. Keep wallet2 status
reads and native string copies inside the exception boundary. On native
failure use a critical status or disconnected result. Credential verification,
re-key and store must preserve the existing failure signal so callers can
recover without assuming the persisted file is unchanged.

## Native lifetime and conversion pitfalls

Range-check every wallet2 atomic amount, balance, fee and dust value against the
signed Kotlin Long domain before publishing a model or transaction review. Cover
the historical callback and both account and all-account paths. Check sums at
both the payment-array boundary and Kotlin consumers. Reject negative metadata
before converting it to wallet2's unsigned formatter. The native compile-time
boundary assertion and formatter device tests do not exercise a live large wallet.

Address/account readers and mutations must preserve pending JVM errors and
translate wallet2 failures into a fixed Java exception. Check account and
subaddress counts before narrowing to Int. wallet2's void account creation
and label setters can return after a rejected operation, so verify count or
raw label before the Kotlin caller stores and publishes success.

Transaction-note reads and transaction-key reads return nullable Kotlin strings.
Keep missing inputs, unavailable handles and native exceptions distinguishable
from a successful empty wallet2 value. Note writes must report failure before
their caller stores the wallet. Keep note text, transaction IDs and keys out of
diagnostics.

Never run `setupBackgroundSync` in wallet acquisition exports. The pinned
wallet2 precondition clears the acquisition status and rejects watch-only
wallets. Preserve the handle for Kotlin ownership, validate status and flavor
in the managed initialization path, and fail closed on setup rejection.
Auxiliary copies do not start sync. Verify NERO import, wrong credentials and
setup rejection followed by failed native close before releasing.

When classifying native diagnostics, separate Clang's template instantiations
by ABI. Confirm which CBOR length the specialization can select before
attributing a runtime shift. For easylogging++, inspect default arguments
as well as explicit calls. Verify the container's three file hash pairs,
both archive builds and the native manifest before closing a diagnostic.

Review erased collection semantics separately from JNI descriptors. For coin
control, all three construction exports require a non-null key-image list.
Read each entry into a fixed buffer only after checking its 64 UTF-16 units,
accept ASCII hex only and compare duplicate identities independently of case.
Only a successfully read empty list opts into wallet2 automatic selection.
Check the source guard and its mutation cases, then require device evidence
for actual selected inputs. Matching list sizes cannot detect replacement
of an element while reading.

For message signing, keep both standard UTF-8 byte arrays in the private
`signMessageJ` contract. wallet2 would treat an empty address as account zero,
so JNI and Kotlin both reject empty/blank input and require the exact reviewed
address; reject watch-only signing. Serialize access with native close and test
a nonzero account against a different address.

Cache the four listener method IDs in `JNI_OnLoad` and check each lookup for a
null result or pending exception before the next JNI call; release all cached
classes and fail initialization on any missing contract. Preserve the matching
R8 keep rules for JNI model classes, constructors, listener methods, native
method names and `handle`/`listenerHandle` fields in `app/proguard-rules.pro`;
a commented or removed rule must fail `scripts/check-jni-contract.py`.
`releaseJavaListener` runs under the listener mutex and clears the global target.
Every `Java_dev_uhden_*` export has a `catch (...)` boundary, including simple
readers and `moneroVersion`; check them with comment stripping and brace matching.

Use `ScopedLocalRef::release()` when returning a newly built list, and
`ScopedByteArrayElements` for borrowed byte arrays. Use checked helpers for
uint64/uint32/size_t narrowing into Kotlin values and clamp the native maximum
amount to `Long.MAX_VALUE` rather than throwing on every call. Reject invalid
`slowHash` variants outside `0..2` and wipe stack secrets after use.
`Wallet.nettype` returns `-1` on failure so Kotlin sees no network; secret key
exports raise the fixed seed failure instead of returning null; `verifySignedMessage`
rejects empty message/address/signature bytes in Kotlin and JNI; `setRestoreHeight`
and `addSubaddress` verify native status/readback and throw fixed errors.
`Wallet.signAndExportJ` remains private and unreferenced outside the wallet model.
After a confirmed native close, borrowed history/coins handles and native
dispose handles are invalidated; keep Kotlin wrappers from using them after close.
Keep module and submodule behavior compatible; never alter wallet file formats.

Patch-series safety edits must keep `external-libs/patches/*.patch` applicable:
keep the upstream `boost::lock` in `AUTO_LOCK_CMD` and its clarifying comment, use
fixed UR errors/statuses and `unique_ptr` ownership, copy unaligned key-image records with `std::memcpy`, wipe
Polyseed normalization/PBKDF2 buffers, pass `restoreHeight` to Polyseed generate and
return null on failed creation, initialize query device types, and avoid raw row
allocation/leaks in coin control. Do not leave dead accumulators beside
commented-out guards or compare an enum with an out-of-range constant in added
code; fix the code instead of suppressing Clang diagnostics. Do not remove the
LGPL/Apache attributions. Inspect the patch inventory with `git apply --numstat`.
That command cannot verify context. Review each patch against its pinned
preimage. In CI, the host applies wallet patches before nested checkout.
The container alone applies the dependency fixes to its copy and verifies
complete file hashes before and after the changes.

Keep LWS on the managed wallet handle. Reject login under unexpected daemon
trust, stale routing or RPC credentials. Verify the existing exports in each
APK and keep static wire symbols hidden. Review wallet2 snapshot locking
before transfer and history locks and release locks before callbacks.

## Maintenance & Continuous Learning

When a native signature changes, update the Kotlin declaration, implementation
and source checker together. Record remaining descriptor, linkage and lifetime
checks for both ABIs.

Review the [ownership and callback rules](../../../docs/architecture/jni-boundary.md)
and apply the [documentation procedure](../documentation/SKILL.md).
