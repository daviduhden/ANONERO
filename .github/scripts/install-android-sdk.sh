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

# Install Android SDK packages for checkout-based CI jobs: unpinned
# platform-tools, the pinned platform and build tools, and, in "native" mode,
# the pinned NDK and Android SDK CMake package.
set -euo pipefail

mode="${1:-standard}"
case "$mode" in
    standard | native)
        ;;
    *)
        echo "::error::Usage: $0 [standard|native]" >&2
        exit 2
        ;;
esac

: "${ANDROID_SDK_ROOT:?ANDROID_SDK_ROOT is required}"
: "${ANDROID_COMPILE_SDK:?ANDROID_COMPILE_SDK is required}"
: "${ANDROID_COMPILE_SDK_MINOR:?ANDROID_COMPILE_SDK_MINOR is required}"
: "${ANDROID_BUILD_TOOLS:?ANDROID_BUILD_TOOLS is required}"

command -v sdkmanager >/dev/null || {
    echo "::error::sdkmanager is unavailable; run setup-android first." >&2
    exit 1
}

packages=(
    "platform-tools"
    "platforms;android-${ANDROID_COMPILE_SDK}.${ANDROID_COMPILE_SDK_MINOR}"
    "build-tools;${ANDROID_BUILD_TOOLS}"
)
if [[ "$mode" == "native" ]]; then
    : "${ANDROID_NDK:?ANDROID_NDK is required for native mode}"
    : "${ANDROID_CMAKE:?ANDROID_CMAKE is required for native mode}"
    packages+=("ndk;${ANDROID_NDK}" "cmake;${ANDROID_CMAKE}")
fi

printf 'y\n%.0s' {1..100} | sdkmanager --licenses >/dev/null 2>&1
sdkmanager --install "${packages[@]}"

test -x "${ANDROID_SDK_ROOT}/build-tools/${ANDROID_BUILD_TOOLS}/aapt2" || {
    echo "::error::Android SDK aapt2 is missing after installation." >&2
    exit 1
}
if [[ "$mode" == "native" ]]; then
    test -d "${ANDROID_SDK_ROOT}/ndk/${ANDROID_NDK}" || {
        echo "::error::Android NDK ${ANDROID_NDK} is missing after installation." >&2
        exit 1
    }
fi

echo "Android SDK ready (mode=$mode, compileSdk=${ANDROID_COMPILE_SDK}.${ANDROID_COMPILE_SDK_MINOR}, buildTools=${ANDROID_BUILD_TOOLS})."
