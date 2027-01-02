# Native dependencies and Monero build — Agent Instructions

These instructions apply to `external-libs/`. The root `AGENTS.md` remains
authoritative for security, language, build, and Git policy.

## 1. Purpose

`external-libs/` builds the native inputs consumed by the Android app:

- official Monero wallet2 static archives (`libwallet_api.a`, `libwallet.a`, and the
  transitive archive set);
- libsodium, OpenSSL, Boost, zlib, libiconv, libzmq, expat, unbound, Polyseed,
  utf8proc, and bc-ur archives;
- `include/wallet2_api.h` for the JNI adapter.

The app's own JNI adapter is compiled separately by `app/CMakeLists.txt`. This
directory also supplies the native LWS adapter and its isolated CI fixture.

## 2. Pinned inputs

The build is intended to be reproducible. Treat every pin as a security input.

- `external-libs/monero` is a git submodule. The gitlink is the authoritative Monero
  commit. Compare it with the [paired dependency record](../docs/architecture/dependencies.md#paired-monero-and-lws-update)
  and review both upstream revisions together.
- `build.sh` pins dependency versions and SHA-256/SHA-1 hashes together. Never change
  a version without changing its hash and verifying the source.
- `Containerfile` pins the base image by digest and the Debian snapshot date.
- `Makefile` pins the base image digest, Debian snapshot, container engine, and
  `SOURCE_DATE_EPOCH`.
- `build.sh` pins the CMake archive, NDK revision, dependency versions, and their
  hashes.
- The ANONERO patch series under `patches/` is part of the Monero input. Apply
  wallet API patches to the official submodule and dependency patches to its
  container copy. Never commit a locally modified Monero tree.

Wallet API patches 0001 through 0008, 0011, 0012 and 0014 apply before
recursive submodule initialization. Three dependency patches, 0009,
0010 and 0013, apply only in the container. Keep the toolchain and
dependency fetch layers independent of those patches. Verify all three
whole-file SHA-256 pairs against the pinned sources and review the
[patch provenance](patches/README.md) on any change.

Keep the LGPL-3.0 license with the seven patches adapted from
`monero_c`. Preserve the original license for each upstream source.
Local changes in 0008, 0011, 0012, 0014 and the three dependency fixes
are Apache-2.0.

## 3. Hard rules

- Do not run `make`, `docker`/`podman`, `cmake`, or `build.sh` locally. CI is the
  build authority.
- Do not edit the Monero submodule working tree. Add a patch file and extend
  `patches/apply.sh` when changing the series.
- Do not remove `external-libs/.clang-format`; its `DisableFormat: true` prevents a
  recursive clang-format run from rewriting the vendored Monero tree.
- Do not modify a pinned dependency version or hash to “make it build”.
- Do not add a new native dependency unless it is required by Monero or the JNI
  adapter, is pinned, is license-compatible, and has a reproducible source URL.
- Do not add a new native runtime or FFI layer beyond the C++/JNI adapter.
- Do not commit `arm64-v8a/`, `armeabi-v7a/`, `linux-x86_64/`, `include/`, `VERSION`,
  `*.rej`, or `*.orig`.
- Do not change ABIs without updating the app's `ndk.abiFilters`, `splits`, CMake
  targets, and CI artifact checks.

## 4. Build model

The intended CI flow:

1. `make -C external-libs patches` applies the pinned patch series and initializes
   nested submodules.
2. `make -C external-libs android` builds `arm64-v8a` and `armeabi-v7a` in the pinned
   container.
3. `external-libs/<abi>/` receives the static archives and `monero/` receives the
   wallet2 archives.
4. CI stages those trees as the `anonero-native-<run_id>-<run_attempt>` artifact.
5. The Android build links `app/src/main/cpp/anonero.cpp` against them.

The desktop target (`linux-x86_64`) produces `libanonero.so` for desktop use and is not
part of Android releases. Track both the JNI source and header in its link rule.

Keep the collection list in `build.sh` synchronized with the imported archive
paths in `app/CMakeLists.txt`. Propagate copy failures and require nonempty,
regular files before staging. Linux additionally needs `libz.a` and
`monero/libwallet-crypto.a`. Check the synthetic collection fixture in
`scripts/tests/test_native_inventory.py` when changing any import.

## 5. Patch series

If restoring or changing the patch series:

- Keep the Monero submodule at the official pinned commit. Use `git apply --index`
  as `apply.sh` does so `git describe` remains deterministic.
- Add patches in application order with stable names.
- Use one short `#` comment explaining why each patch is needed before
  the first diff. Keep authorship, upstream references and license notices
  in the accompanying documentation. For header-only edits, compare the
  bytes from the first diff onward against the previous revision.
- Keep the explicit container-only exclusions in `apply.sh` synchronized
  with the Containerfile. It must apply all three dependency patches after
  checkout, before compiling Monero. Preserve the native manifest glob.
- Keep the marker check (`struct CoinsInfo`) consistent with the first/last patch.
  `apply.sh` also checks the TLS marker in `src/wallet/api/wallet.cpp` so an existing
  seven-patch checkout receives `0008` instead of skipping it.
- Do not create local commits in the submodule.
- Document the upstream methods the patches add and why upstream cannot provide them.
- Verify the Containerfile guard (`CoinsInfo`, `viewOnlyBalance`) matches the patch
  result.
- Check both native compilation and app linkage. Runtime wallet
  behavior needs separate evidence.

## 6. Reproducibility and supply chain

- Keep `SOURCE_DATE_EPOCH`, `ZERO_AR_DATE`, `TZ=UTC`, and `LC_ALL=C.UTF-8`.
- Keep the base image digest and Debian snapshot pinned.
- Keep dependency hashes next to versions.
- Do not add a network fetch that is not hash-verified.
- Do not add a build step that reads the host environment, host toolchain, or wall
  clock.
- Do not add a cache or artifact that can be poisoned between build and signing.
- Treat a failure to verify a hash as fatal.

## 7. Static checks

Allowed:

```sh
bash -n external-libs/build.sh
bash -n external-libs/patches/apply.sh
git ls-tree HEAD external-libs/monero
git -C external-libs/monero status --short
grep -n "SHA256\|SHA1\|commit\|VERSION" external-libs/build.sh
```

Forbidden locally: `make`, `docker`, `podman`, `cmake`, `build.sh` execution, and
downloading dependencies in order to build or execute them. Official release and
checksum metadata may be consulted for version research; never execute a downloaded
artifact locally.

## 8. Checklist

- [ ] Submodule gitlink, patch series, and README agree.
- [ ] Every dependency version has a matching hash.
- [ ] Base image and snapshot remain pinned.
- [ ] Containerfile guards match the patched API.
- [ ] ABIs match the app and CI artifact checks.
- [ ] No local build artifact or patched submodule change is committed.
- [ ] No alternate native runtime, no unpinned source, no unverified download.
- [ ] Native success is not claimed without a CI artifact.

The OpenSSL Android API selector patch is separate from the Monero series.
The container builds it from the checksum-pinned OpenSSL release and checks the
generated NDK compiler and macro flags before compiling. Keep API 29 for both
Android targets and validate application of the patch against the pinned source
after any OpenSSL update. See [CI troubleshooting](../docs/development/ci.md).

AndroidX library updates are resolved in the Android application. Check their
AAR manifest floors and compile SDK requirements against API 29 and the Android
toolchain. An AndroidX advisory alone does not require a change to Monero's ABI
list, the native API selector or the NDK pin.

When B2 reports no matching Histogram install alternative, inspect the
local visibility requirement against the parent Jamroot. Keep the parent
hidden visibility and warning flags intact. Reassess the Linux and Android
workaround on every Boost update and check both ABI outputs and JNI links.

### Wallet API diagnostic review

A local log reader could link key images, output keys, amounts, freeze state
and UR import progress across sessions. Review additions in 0002 and 0005
even when the application initializes wallet2 logging silently. Omit activity
traces and keep unavoidable failure diagnostics fixed. Preserve return values,
transaction review and status handling. Upstream diagnostics and internal
wallet errors still require independent review. This changes neither the
wallet format nor the JNI interface.

Validate from a fresh pinned checkout. The existing API and TLS markers
cannot detect earlier revisions of a patch already applied to a local tree.
The helper rejects known obsolete log statements. This limited check does
not verify the entire checkout. Keep the patch diagnostic guard in CI.
Require both ABI builds and redacted diagnostic checks for UR import/export,
coin selection, freeze and thaw on disposable wallets. If a regression
appears, hold the release and isolate the changed operation before reverting
the affected patch revision. Keep native logging disabled.

The pinned upstream PendingTransactionImpl::commit already logs the pending
count. Scope the stale UR diagnostic check to the single complete commitUR
definition. Keep the patch-addition scan independent. Apply the series with
the index against the pinned tree and reject mismatches without merging.

### LWS build boundary

Check the monero-lws commit in `build.sh` against the paired record.
Verify the codeload digest before extracting only src/wire. The container
copies the local adapter alongside wallet2. Keep the transport in wallet2,
remove response snippets from the upstream JSON error path, and review the exact
wire source list in patch 0011. The Linux contract executable is a CI input
only. Authenticate the adapter, build script and patches in every native
manifest. Check 0011, 0012 and 0014 against a fresh tree and reject
stale applications. Verify reverse applicability in the final tree.

Review 0011 for **both** RPC and LWS. Keep the untrusted argument to
`wallet2::init`, the checked JNI postcondition and the removal of
implicit local-address trust together. Compare against the pinned
`WalletImpl::doInit` after patch 0008. An old TLS marker cannot verify
these changes. Preserve the reverse index checks in `patches/apply.sh`.
Changing a patch requires fresh archives for each ABI. Verify the
[single-use key image approval](../docs/architecture/network-transport.md#full-rpc-node)
against concurrent native refresh, revocation and trust reset failure.

For each new or renamed REST path, compare wallet2 calls in 0012,
the HTTP receive path list in 0011, the adapter schema and the
[wire contract](../docs/architecture/light-wallet-server.md#wire-contract).
The adapter body limit runs after HTTP buffering. Keep both the
receive budget and body checks. The Linux fixture supplies replies
directly. It cannot verify socket reads, TLS, DNS or Android routing.

For LWS refresh, retain local pending key images even if the server omits
a transaction. Unknown input types or missing inputs must keep reservations.
A pool entry can use a restored address only within the range established
by confirmed outputs whose ownership wallet2 verified locally.
Before removing a local pending transaction compare the exact input key image
set with locally verified spends. A matching server hash and amount alone
cannot release a reservation. Reject a confirmed spend that returns to the pool.

Verify the libzmq configuration against the selected NDK's llvm-nm and
llvm-objdump and the isolated target pkg-config directory. Preserve host
compiler discovery for Linux. Report the generated CMake platform and
compiler for all three native builds.
