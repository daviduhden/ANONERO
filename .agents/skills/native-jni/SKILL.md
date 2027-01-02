---
name: native-jni
description: "Use for ANONERO Kotlin and C++ JNI contracts, method and model descriptors, native lifetime, failure paths, callback threading, symbol checks, R8 rules and app/CMakeLists.txt linkage."
---

# Native JNI boundary

## When to use

Apply this procedure when a Kotlin declaration, native export,
model, listener, lifetime rule or build change affects JNI. Include
changes to wallet policy that alter how callers interpret results.
Use [wallet policy](../monero-wallet/SKILL.md) for spending and
[dependency rules](../../../external-libs/AGENTS.md) for patches.

## Read first

Follow the [root policy](../../../AGENTS.md),
[Android rules](../../../app/AGENTS.md) and
[scoped JNI rules](../../../app/src/main/cpp/AGENTS.md).
Trace the [JNI reference](../../../docs/architecture/jni-boundary.md)
against these files before editing.

- `app/src/main/cpp/anonero.cpp`, `anonero.h`, `app/CMakeLists.txt`
  and `app/proguard-rules.pro`.
- `Wallet.kt`, `WalletManager.kt`, `Coins.kt`, `PendingTransaction.kt`
  and `UnsignedTransaction.kt` under `app/src/main/java/dev/uhden/model/`.
- `scripts/check-jni-contract.py`, `scripts/check-native-diagnostics.py`
  and their mutation cases under `scripts/tests/`.

## Invariants

Keep one native adapter and the existing wallet2 runtime. Handles
are process-local pointers. No handle value, including a nonzero
one, proves that a native object is still live. Keep handles out
of UI state, IPC, saved state and diagnostics.

Match every Kotlin external declaration to a `Java_dev_uhden_*`
export. Check receiver, return type, parameter order and widths.
Use `jobject` for instance methods, including Kotlin object members,
and `jclass` for static methods. Check erased element types at use.

Verify all four model constructors for `CoinsInfo`, `Transfer`,
`TransactionInfo` and `Wallet$Status`. Compare the descriptor and
argument order at every allocation. Cache the four `WalletListener`
method IDs in `JNI_OnLoad`. Check each lookup before the next JNI
call. Release cached classes on failed initialization. Keep R8 rules
for constructors, callbacks, native names, `handle` and
`listenerHandle`.

Only fixed warning and error literals may reach native diagnostics.
Keep wallet2 logging silent at load and logger initialization.
Exclude exception text, transaction details, endpoints and secrets.

## Release hardening checks

- Confirm wallet2's `startMining` argument order. Pass the address,
  thread count, background flag and battery override in that order.
- Use a default prvalue or value initialization for
  `Monero::optional<T>`. Avoid copying an uninitialized value.
- Use `WipedString` for credentials, daemon and proxy strings.
  Avoid extra `std::string` conversions from `ScopedUtfChars`.
  Wiping a buffer cannot erase copies retained by callers.
- Validate a 64-digit hexadecimal transaction ID before `getTxKey`
  and `getUserNote`. Distinguish invalid inputs, unavailable handles
  and failures from a successful empty string. Reject a failed note
  update before storing the wallet.
- Enforce the background sync guard on both mnemonic paths. Keep
  seed offsets and key reads inside the native exception boundary.
  Only a normal false Polyseed result permits legacy fallback.
  Preserve JVM exceptions and use a fixed error on native failure.
  Show a localized failure without unlocking or logging material.
- Keep the legacy `slowHash` variants within `0..2`. Check buffer
  sizes, release borrowed bytes with `JNI_ABORT` and wipe stack
  secrets. Preserve wallet and credential compatibility.

## Procedure

1. Check for an existing call. Document the asset, trust boundary,
   owner, disclosure, failure modes, mitigation and rollback before
   editing. Identify the caller on each product and ABI.
2. Trace the Kotlin wrapper, export, wallet2 implementation and
   return path together. Match the
   [operation's failure contract](../../../docs/architecture/jni-boundary.md#return-failures-to-kotlin).
   Check whether null, false, zero or empty data can be valid.
3. Review allocations inside the exception boundary. Catch C++
   failures at the export. Stop after a failed JNI read or pending
   exception. Do not acquire another string or allocate a fallback
   result while an exception is pending.
4. Verify each `ScopedUtfChars::get()` and all array acquisitions.
   Use `ScopedByteArrayElements` for borrowed bytes. Release local
   references in loops. Return a constructed list through
   `ScopedLocalRef::release()` only after every row succeeds.
   History and coin conversion must discard partial snapshots.
5. Identify who releases every pointer and what happens if release
   fails. Check callbacks, cancellation and close against the same
   timeline. Verify status reads and string copies on error paths.
6. Extend `JNI_TYPES`, descriptors, keep rules and mutation cases
   with relevant contract changes. Document any necessary legacy
   exception. Add regression cases for error paths and stale state.

## Static checks

```sh
python3 scripts/check-jni-contract.py
python3 scripts/check-native-diagnostics.py
rg -n 'GetStringUTFChars|ReleaseStringUTFChars|ExceptionCheck' app/src/main/cpp
rg -n 'NewGlobalRef|DeleteGlobalRef|GetMethodID|FindClass' app/src/main/cpp
rg -n 'reinterpret_cast<jlong>|static_cast<jlong>|LOG[DEW]' app/src/main/cpp
```

Inspect the surrounding code. A `catch (...)` found by a source
guard cannot establish that all allocations are protected. Review
`anonero.h` field lookup and exception handling separately.
Keep all local work static. Mutation tests run only in authorized CI.

## Completion criteria

- [ ] Kotlin and C++ signatures, fields, constructor order and
      callbacks agree. Check both source guards and R8 coverage.
- [ ] Verify owner, lifetime, disposal, failed close and pending JVM
      exceptions. No partial data or secret logging.
- [ ] Check the relevant failure paths below against Kotlin callers.
      Record compatibility and outstanding device evidence.
- [ ] Separate static evidence from manual `jni-contract`, `native`,
      Android linkage and optional instrumented results. Require
      generated descriptor and symbol checks in both APKs.
      Include CheckJNI on both ARM targets. An emulator running
      translated ARM64 code cannot establish that coverage.

## Native lifetime and conversion pitfalls

**Acquisition and close.** Never call `setupBackgroundSync` in an
acquisition export. The pinned precondition resets status and
rejects watch-only wallets. Preserve the handle, check status and
flavor, then configure the managed wallet. Auxiliary copies must not
start sync. Check NERO import, wrong credentials, failed setup and
failed close. A failed store or re-key cannot prove unchanged files.
Closing with `closeWallet(wallet, false)` does not persist changes.

**Callbacks.** Keep one adapter until successful close. Under
`_listenerMutex` replace the global target or acquire a local
reference. Call Kotlin after releasing the mutex. A callback can
retain the previous target. Use `ScopedCallbackEnv` and detach only
threads it attached. Serialize listener updates with close. A failed
close preserves both wallet and listener handles. Invalidate borrowed
coins and history only after successful close.

**Drafts.** Pending and unsigned objects share a slot. Check
[review timing](../../../docs/architecture/jni-boundary.md#review-and-sign-the-same-transaction)
before and after the first lookup. `ReviewRequest` captures the exact
wrapper identity, draft kind and single amount; test replacement in
the same wallet and account, equal totals, changed single amounts,
wrong-kind/cross-role imports and lock clearing. Review getters must
fail explicitly on unreadable data. Keep `signAndExportJ` out of the
review path. If disposal fails, retain the wrapper and refuse close
until ownership is reconciled.

**Amounts and sync.** Check amounts, balances, fees, dust, callbacks,
metadata and collection sizes before narrowing. Check sums at both
boundaries. Clamp only the advertised maximum to `Long.MAX_VALUE`.
Reject negative formatter input. The public chain height getters retain
zero sentinels, while `get*BlockChainHeightChecked()` returns `-1` for
unavailable handles, failures or overflow. Treat zero as valid only
after a successful checked read and current connected session, and
require equal positive heights before publishing completion. Inspect
restore and manager-level heights separately. Clearing the manager
endpoint revokes the manager RPC/DNS authorization gate; keep every
new manager export on that gate.

**Accounts and messages.** Check counts before narrowing to `Int`.
Verify wallet2 status and read back restore height, account or
subaddress counts and raw labels after void mutations. Preserve
`nettype` failure as `-1`. For `signMessageJ` keep message and
address as standard UTF-8 bytes. Require the exact reviewed address.
An empty address could select account zero in wallet2. Reject blank
addresses, empty messages and watch-only signing. Check a nonzero
account against a different address. Reject empty verification
signatures in Kotlin and JNI. Serialize access with close.

**Coin selection.** Only a readable empty list selects automatic
inputs. For single, batch and selected sweep payments require a
non-null list. The separate unmixable sweep takes no list.
Validate erased elements using `IsInstanceOf`. Read each key image
into a fixed buffer after checking its 64 UTF-16 units. Require
ASCII hex and reject duplicates regardless of case. Matching list
sizes cannot rule out replacement during a read. Verify actual
selected inputs on devices.

**Transport.** Check Boolean results and thrown errors separately
during shutdown. Review all revocation steps after partial failure.
Keep RPC and LWS untrusted at initialization and during import.
Patch 0014 checks the exact approved RPC URL and watch-only role
under the snapshot lock. Retain the original import guards, reject
trust elevation through JNI and verify both import RPCs on revocation.
Check concurrent refresh and failed trust reset.
Keep [LWS](../monero-lws/SKILL.md) on the managed wallet.
Reject stale routes, RPC credentials in light mode and unexpected
trust before or after login. Inspect snapshot lock order before
transfer and history locks. Release locks before callbacks.

**Dependencies.** Check the [patch adaptations](../../../external-libs/patches/README.md#adaptations)
against the pinned source. Preserve notices, lock acquisition,
aligned reads, ownership and buffer wiping. `git apply --numstat`
shows inventory only. Review Clang instantiations per ABI, CBOR
length selection and easylogging++ default arguments. Verify the
three container patch hash pairs, archive builds and native
manifest. Keep static wire symbols hidden.

## Maintenance & Continuous Learning

Update the JNI reference, scoped rules, affected callers, source
guards and regression cases together when contracts change. Record
remaining linkage, device and lifetime checks. Apply the
[documentation procedure](../documentation/SKILL.md).
