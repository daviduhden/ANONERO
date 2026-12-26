#!/usr/bin/env bash
#
# Copyright (c) 2026, David Uhden Collado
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

# Verify downloaded native archives against the dispatched commit and Monero gitlink,
# recompute patch and file checksums from disk, reject symlinks/extra/missing entries,
# then install. Fails closed before modifying external-libs/.
set -euo pipefail
export LC_ALL=C

root=native-artifact
if [[ -d "$root/native-out" ]]; then
    root="$root/native-out"
fi
manifest="$root/NATIVE-MANIFEST.txt"
monero=$(git rev-parse HEAD:external-libs/monero)
if [[ "$(git rev-parse HEAD)" != "${GITHUB_SHA:?}" ||
    "$(head -n 1 "$manifest")" != "source_sha=$GITHUB_SHA" ||
    "$(sed -n '2p' "$manifest")" != "monero_sha=$monero" ]]; then
    echo "::error::Native archive provenance does not match the checkout"
    exit 1
fi

# Recompute the complete inventory from disk. Never open a path taken from
# the downloaded checksum file or overlay the source tree with extra entries.
inventory=$(mktemp)
trap 'rm -f -- "$inventory"' EXIT
[[ -z "$(find "$root" -type l -print -quit)" ]]
{
    sha256sum external-libs/patches/*.patch external-libs/lws/* external-libs/build.sh
    (
        cd "$root"
        find . -type f ! -path ./NATIVE-MANIFEST.txt -print0 |
            sort -z | xargs -0 -r sha256sum -- | sed 's|  \./|  native-out/|'
    )
} | sort >"$inventory"
tail -n +4 "$manifest" | sort | diff -u "$inventory" -
for file in {arm64-v8a,armeabi-v7a}/monero/{libwallet,libwallet_api}.a include/wallet2_api.h VERSION; do
    [[ -s "$root/$file" ]] || {
        echo "::error::Missing native artifact $file"
        exit 1
    }
done
cp -a "$root"/{arm64-v8a,armeabi-v7a,include,VERSION} external-libs/
echo "Verified native archives for $GITHUB_SHA and Monero $monero"
