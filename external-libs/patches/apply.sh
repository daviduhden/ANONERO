#!/bin/sh
#
# Copyright (c) 2026, David Uhden Collado
# Copyright (c) 2022-2026, r4v3r23
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

set -eu

cd "$(dirname "$0")"

# `sudo make` runs this script as root, but the checkout and its .git metadata
# belong to the invoking user.  Drop back to that user so patching does not
# leave root-owned refs, logs, or working-tree files behind.
if [ "$(id -u)" -eq 0 ] && [ -n "${SUDO_UID:-}" ]; then
    exec setpriv --reuid="$SUDO_UID" --regid="${SUDO_GID:-$SUDO_UID}" \
        --init-groups "$0" "$@"
fi

ROOT=$(cd ../.. && pwd)
MONERO="$ROOT/external-libs/monero"
API="$MONERO/src/wallet/api/wallet2_api.h"
MARKER="struct CoinsInfo"

# Keep working even if the checkout was produced by an earlier root-owned run.
export GIT_CONFIG_COUNT=1
export GIT_CONFIG_KEY_0=safe.directory
export GIT_CONFIG_VALUE_0='*'

if [ ! -f "$MONERO/Makefile" ]; then
    cat >&2 <<'EOF'
Monero submodule is not initialised.

Run this from the repository root:
    git submodule update --init --recursive
EOF
    exit 1
fi

if [ "$(git -C "$MONERO" rev-parse HEAD)" != 618450bc6b3c9fc87f82156c9b6153f6af00b814 ]; then
    echo "Expected the pinned Monero v0.18.5.5 checkout." >&2
    exit 1
fi

if grep -q "$MARKER" "$API"; then
    # Patches 0001-0007 may already be applied in an older checkout; check the TLS
    # patch separately before treating the tree as ready. Do not treat the CoinsInfo
    # marker as proof that every patch was applied: a missing TLS patch would silently
    # restore wallet2's cleartext autodetect fallback.
    TLS_WALLET="$MONERO/src/wallet/api/wallet.cpp"
    TLS_MARKER="An explicit https:// endpoint must never fall back to cleartext"
    if grep -q "$TLS_MARKER" "$TLS_WALLET"; then
        echo "Monero patches already applied; ensuring nested submodules are present."
    else
        echo "Applying the ANONERO TLS-enforcement patch to an existing patched checkout..."
        git -C "$MONERO" apply --index \
            "$PWD/0008-enforce-tls-for-https-daemon-address.patch"
    fi
else
    if [ -n "$(git -C "$MONERO" status --porcelain)" ]; then
        cat >&2 <<'EOF'
The Monero submodule has local changes, so the pinned patch series was not
applied.  Reset it first if those changes are not yours:
    git -C external-libs/monero reset --hard
    git -C external-libs/monero clean -fd
EOF
        exit 1
    fi

    echo "Applying ANONERO wallet-API patches to official Monero v0.18.5.5..."
    # `apply --index` keeps the submodule at the tagged v0.18.5.5 commit, so
    # `git describe`/VERSION stay deterministic; no local commits are created.
    # Numeric filename prefixes define application order. The nested gitlinks
    # from the series must be present before the recursive submodule update.
    for patch in "$PWD"/*.patch; do
        # Dependency files are patched only in the container's source copy.
        case ${patch##*/} in
            0009-easylogging-empty-prefix.patch | 0010-bc-ur-wide-shifts.patch | 0013-bc-ur-bytewords.patch) continue ;;
        esac
        git -C "$MONERO" apply --index "$patch"
    done
fi

for patch in "$PWD"/001[12]-*.patch "$PWD"/0014-approved-key-image-import.patch; do
    git -C "$MONERO" apply --reverse --check --index "$patch" || {
        echo "Missing or stale wallet API patch. Use a fresh pinned checkout." >&2
        exit 1
    }
done

# The CoinsInfo and TLS markers also occur in older, more verbose patch sets.
# Never mark such a source tree as ready or edit a user's existing checkout.
# Upstream commit() has the same size log as the obsolete commitUR() patch.
# Require the complete patched method and inspect only its own body.
if ! awk -f check-commit-ur.awk "$MONERO/src/wallet/api/pending_transaction.cpp"; then
    echo "Missing, incomplete or stale commitUR patch. Use a fresh pinned Monero checkout." >&2
    exit 1
fi
for source in coins.cpp pending_transaction.cpp wallet.cpp; do
    file="$MONERO/src/wallet/api/$source"
    if grep -F -e 'LOG_PRINT_L2("Refreshing coins")' \
        -e 'LOG_ERROR("preferred input: "' -e 'LOG_ERROR("COIN: "' -e 'LOG_ERROR("hash: " << td.m_key_image' \
        "$file" >/dev/null; then
        echo "Stale diagnostic patch in $source. Use a fresh pinned Monero checkout." >&2
        exit 1
    else
        status=$?
        if [ "$status" -ne 1 ]; then exit "$status"; fi
    fi
done

# The patch series adds external/{bc-ur,polyseed,utf8proc}.  Initialise them
# (and Monero's existing nested submodules) at the exact pinned commits.
git -C "$MONERO" submodule update --init --recursive --depth 1

echo "Monero API ready: $(git -C "$MONERO" describe --tags --always 2>/dev/null || echo unknown)"
