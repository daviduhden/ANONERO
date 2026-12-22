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

# Free non-essential hosted-runner toolchains before heavy jobs.
# Android jobs must pass --keep-android so setup-android can keep using the
# preinstalled SDK under /usr/local/lib/android.
set -euo pipefail

keep_android=false
case "${1:-}" in
    "")
        ;;
    --keep-android)
        keep_android=true
        ;;
    *)
        echo "::error::Usage: $0 [--keep-android]" >&2
        exit 2
        ;;
esac

paths=(
    /usr/share/dotnet
    /opt/ghc
    /opt/hostedtoolcache/CodeQL
    /usr/local/share/boost
    /usr/share/swift
    /usr/local/.ghcup
)
if [[ "$keep_android" == false ]]; then
    # The native container job does not install the Android SDK.
    paths+=(/usr/local/lib/android)
fi
sudo rm -rf "${paths[@]}"

# Docker cache output is noisy and may be large; keep failures visible without
# failing a job solely because the optional prune command was unavailable.
if ! docker system prune -af >/dev/null; then
    echo "::warning::Docker cache prune failed; continuing with current disk state."
fi
df -h /
