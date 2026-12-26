# ANONERO Monero wallet-API patch series

These patches extend the official Monero wallet API with support used by ANONERO's
JNI adapter and related wallet-API surface. `apply.sh` applies 0001–0008 and 0011–0012 in lexical
order with `git apply --index`. Apply against the pinned tree directly. Intermediate
blob hashes from patch development may be absent from a shallow checkout.
A rejected hunk must stop the build. The [Containerfile](../Containerfile) applies
0009, 0010 and 0013 only to its source copy after nested submodule checkout.

## Base

- Repository: `https://github.com/monero-project/monero.git`
- Commit: `618450bc6b3c9fc87f82156c9b6153f6af00b814` (v0.18.5.5)

## Origin and license

Seven patches are adapted from the Monero patches in
`MrCyjaneK/monero_c` (`patches/monero/`, `develop`):

| Local patch | Original patch | Author credit | Upstream commit ID |
| --- | --- | --- | --- |
| 0001 | `0004-use-proper-error-handling-in-get_seed.patch` | Czarek Nakamoto | `abc34b5463b9e0b2269093f77d22b4fa6483eee0` |
| 0002 | `0005-UR-functions.patch` | tobtoht | `dff5baee79f5e6785f5a7d0b168c2b9fc02bffda` |
| 0003 | `0006-add-dummy-device-for-ledger.patch` | Czarek Nakamoto | `1790eab7442a70d28362e84097410c1faa3c3370` |
| 0004 | `0007-polyseed.patch` | tobtoht and Czarek Nakamoto | `30af93455b97fd7f1ad437bbde95605737f0785d` |
| 0005 | `0008-coin-control.patch` | tobtoht | `c6a4f51fd6d7e4903f0dd986420de246ff23a59e` |
| 0006 | `0017-drop-generate_translations_header.c-requirement.patch` | Czarek Nakamoto | `245903d001216dd1521bad692b9d6c3911a427a2` |
| 0007 | `0011-add-monero-submodule-support.patch` | cyan | `45d10eb089ba60483a8d25bd22020f9673576995` |

`monero_c` is licensed under LGPL-3.0; the license text is in
`LICENSE-LGPL-3.0`. Adapted patch content retains that LGPL-3.0 licensing, while
Monero itself remains under its own BSD-3-Clause license. Project-original
scripts and patches in this directory remain Apache-2.0. Keep the applicable
notices with source and binary distributions, and review LGPL static-linking and
source-offer obligations before release.

`0008-enforce-tls-for-https-daemon-address.patch` is project-original and is
provided under Apache-2.0. It is not part of the `monero_c` series.

### License notice for patch 0008

```text
/*
 * Copyright (c) 2026, David Uhden Collado
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */
```

## Adaptations

- Rebased from the `monero_c` submodule commit
  `22578c3f7d7b4b6dd85ff7daa42a827d97cc53d0` onto the pinned
  `618450bc6b3c9fc87f82156c9b6153f6af00b814`.
- The `monero_c` RandomX-fork context in `.gitmodules` was replaced with the
  official `tevador/RandomX` entry. ANONERO does not need the iOS RandomX fork.
- No ANONERO application source, network, or consensus rule is changed. Patch 0004
  extends Monero's encrypted account keys blob and keys-file JSON with Polyseed data;
  existing-wallet compatibility requires native/device verification.
- Safety-only corrections applied to the adapted patches: 0002 keeps the upstream
  `AUTO_LOCK_CMD` mutex acquisition and adds a clarifying comment, uses fixed UR
  error text/status, `unique_ptr` ownership for loaded UR transactions, and
  `std::memcpy` for unaligned key-image records; 0003 initializes the device query
  result before assignment; 0004 wipes Polyseed normalization/PBKDF2 buffers, passes
  `restoreHeight`, and returns null on failed Polyseed creation; 0005 avoids a raw
  coin-row allocation leak, locks explicit coin-control transfer reads, and
  initializes `m_coinbase`. Network and consensus formats are unchanged; the
  Polyseed additions extend the encrypted wallet keys representation.

## What the series adds

- Polyseed creation, recovery, language list, and seed export. A zero restore
  height uses the embedded birthday; new-wallet generation ignores the override.
- Coin control: `Monero::Coins`, `Monero::CoinsInfo`, `Wallet::coins()`,
  `Wallet::viewOnlyBalance()`, and preferred-input parameters on
  `createTransaction`/`createTransactionMultDest`.
- UR signing/export helpers and `Wallet::hasUnknownKeyImages()` (the UR helpers
  remain available in the patched API even where not exposed by the adapter).
- A dummy hardware-device implementation so `createWalletFromDevice` and
  `queryWalletDevice` build without a Ledger dependency.
- Proper `get_seed` error handling used by the legacy-mnemonic fallback.
- Removal of the cross-compiled `generate_translations_header` tool. Monero otherwise
  builds it for the Android ABI and then tries to execute it on the x86_64 build host.
  wallet2 embedded translations become an empty table; Android UI localization is
  unaffected.
- A `wallet_rpc_server` call-site update for the new preferred-input parameter, plus
  `CMAKE_CURRENT_SOURCE_DIR` paths so the submodule build does not touch the parent tree.
- Enforced TLS for `https://` daemon/LWS addresses: wallet2's autodetect mode would
  otherwise retry in cleartext when the TLS handshake fails. A true JNI `use_tls` flag
  also forces TLS regardless of scheme. Plain `http://` endpoints use upstream autodetect
  only when `use_tls` is false; `.onion`/`.i2p` endpoints use `http://` and rely on their
  transport.

## Nested submodules

The patch series adds three gitlinks. `apply.sh` initializes them after the
patches are applied:

| Path | Commit | Upstream |
| --- | --- | --- |
| `external/bc-ur` | `d82e7c753e710b8000706dc3383b498438795208` | `MrCyjaneK/bc-ur` |
| `external/polyseed` | `bd79f5014c331273357277ed8a3d756fb61b9fa1` | `tevador/polyseed` |
| `external/utf8proc` | `3de4596fbe28956855df2ecb3c11c0bbc3535838` | `JuliaStrings/utf8proc` |

## Dependency patches

The project-authored changes in 0009, 0010 and 0013 carry the Apache-2.0 notice
in each patch. Retain the original MIT notices for the affected headers.

- [0009](0009-easylogging-empty-prefix.patch) gives the filename formatter an
  empty default prefix. The [easylogging++ header](https://github.com/monero-project/monero/blob/618450bc6b3c9fc87f82156c9b6153f6af00b814/external/easylogging%2B%2B/easylogging%2B%2B.h)
  credits Zuhd Web Services and @abumusamq (2012–2018).
- [0010](0010-bc-ur-wide-shifts.patch) widens the operands for high-byte
  shifts. The [CBOR-lite header](https://github.com/MrCyjaneK/bc-ur/blob/d82e7c753e710b8000706dc3383b498438795208/src/cbor-lite.hpp)
  credits Isode Limited and others.

- [0013](0013-bc-ur-bytewords.patch) rejects unknown encoding styles in
  release builds where assertions are disabled. Keep the Blockchain Commons
  [BSD-2-Clause-Patent notice](../../app/src/main/assets/licenses/bc-ur.txt)
  with the binary and preserve the original source attribution.

All three files remain in the native manifest's patch glob. The container copies
these patches after the toolchain and standalone dependencies. Changing one
invalidates the Monero build layer. A fresh copy of the pinned tree receives
each patch once, including on repeated builds from a previously prepared
wallet API checkout. Whole-file SHA-256 checks before and after application
reject modified inputs and incomplete results. Keep the three filenames in
sync with the exclusions in `apply.sh`.

## Validation

Review the complete series on the pinned base in native CI. Verify the nested
submodule revisions and check that both `apply.sh` and the Containerfile
recognize `struct CoinsInfo` and `viewOnlyBalance`. Check the TLS marker in
`src/wallet/api/wallet.cpp` even when earlier patches are present. Require
the native compile and Android link checks before accepting a new base.
Review each patch's license and attribution before redistribution.

### Diagnostic policy for patched sources

ANONERO omits activity diagnostics from the UR and coin-control changes in
0002 and 0005. Only fixed invalid-key and output-update failures are logged in the latter.
Start from a fresh pinned source tree when updating a previously patched
build. The helper rejects known old diagnostic markers without cleaning
the checkout. Validate both ARM builds and check that native logs stay
silent during import, export, freeze and spending.

## Light wallet patches

0011 adds the wire reader to the wallet target, extends the RPC fields, prevents
implicit trust or local address probing in LWS mode, bounds HTTP reception and
coordinates Wallet API access. 0012 adapts wallet2 login, scan, output validation,
fees, ring requests and relay. Both contain local Apache-2.0 changes against
BSD-3-Clause Monero sources. Preserve all upstream notices. The reader has a
separate [binary notice](../../app/src/main/assets/licenses/monero-lws.txt).
See the [endpoint contract](../../docs/architecture/light-wallet-server.md).
