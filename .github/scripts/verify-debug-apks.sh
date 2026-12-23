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

# Verify the debug APK generated for each flavor: identity, API floor, JNI
# library layout and optional AndroidTest pairing. Writes a Markdown summary.
# Fails closed on missing/symlink APKs, wrong debug package IDs, SDK mismatches,
# invalid JNI ELF headers, or missing/duplicate AndroidTest APK pairing. Run
# from the repository root; JNI checks delegate to scripts/check-debug-apk.py.
set -euo pipefail

require_test_apks=false
case "${1:-}" in
    "")
        ;;
    --require-test-apks)
        require_test_apks=true
        ;;
    *)
        echo "::error::Usage: $0 [--require-test-apks]" >&2
        exit 2
        ;;
esac

: "${ANDROID_SDK_ROOT:?ANDROID_SDK_ROOT is required}"
: "${ANDROID_BUILD_TOOLS:?ANDROID_BUILD_TOOLS is required}"
: "${ANDROID_MIN_SDK:?ANDROID_MIN_SDK is required}"
: "${ANDROID_TARGET_SDK:?ANDROID_TARGET_SDK is required}"

AAPT2="${ANDROID_SDK_ROOT}/build-tools/${ANDROID_BUILD_TOOLS}/aapt2"
test -x "$AAPT2" || {
    echo "::error::aapt2 is unavailable at $AAPT2" >&2
    exit 1
}

summary="$(mktemp)"
trap 'rm -f -- "$summary"' EXIT
{
    echo "| Flavor | Package | Version | minSdk | targetSdk | Size (bytes) |"
    echo "| --- | --- | --- | ---: | ---: | ---: |"
} >"$summary"

for flavor in anon nero; do
    case "$flavor" in
        anon) expected_id="dev.uhden.anon.debug" ;;
        nero) expected_id="dev.uhden.nero.debug" ;;
    esac

    apk="app/build/outputs/apk/${flavor}/debug/app-${flavor}-debug.apk"
    [[ -s "$apk" && ! -L "$apk" ]] || {
        echo "::error::missing or unsafe $apk" >&2
        exit 1
    }
    badging="$("$AAPT2" dump badging "$apk")"
    package_id="$(printf '%s\n' "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
    version_name="$(printf '%s\n' "$badging" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -n 1)"
    min_sdk="$(printf '%s\n' "$badging" | sed -n -E "s/^[[:space:]]*(minSdkVersion|sdkVersion):'([^']*)'.*/\2/p" | head -n 1)"
    target_sdk="$(printf '%s\n' "$badging" | sed -n -E "s/^[[:space:]]*targetSdkVersion:'([^']*)'.*/\1/p" | head -n 1)"
    if [[ -z "$min_sdk" || -z "$target_sdk" ]]; then
        echo "::error::could not read minSdk/targetSdk from $apk" >&2
        printf '%s\n' "$badging" | sed -n '1,20p' >&2
        exit 1
    fi
    [[ "$package_id" == "$expected_id" ]] || {
        echo "::error::$apk applicationId is '$package_id', expected '$expected_id'" >&2
        exit 1
    }
    [[ "$min_sdk" == "$ANDROID_MIN_SDK" ]] || {
        echo "::error::$apk reports minSdk '$min_sdk', expected '$ANDROID_MIN_SDK'" >&2
        exit 1
    }
    [[ "$target_sdk" == "$ANDROID_TARGET_SDK" ]] || {
        echo "::error::$apk reports targetSdk '$target_sdk', expected '$ANDROID_TARGET_SDK'" >&2
        exit 1
    }
    python3 scripts/check-debug-apk.py "$apk"

    if [[ "$require_test_apks" == true ]]; then
        mapfile -t test_apks < <(
            find app/build/outputs/apk -type f -path "*${flavor}*" \
                -name "*androidTest*.apk" | sort
        )
        ((${#test_apks[@]} == 1)) || {
            echo "::error::expected exactly one AndroidTest APK for $flavor, found ${#test_apks[@]}" >&2
            exit 1
        }
        test_apk="${test_apks[0]}"
        [[ -s "$test_apk" && ! -L "$test_apk" ]] || {
            echo "::error::missing or unsafe AndroidTest APK for $flavor" >&2
            exit 1
        }
        test_badging="$("$AAPT2" dump badging "$test_apk")"
        test_package_id="$(printf '%s\n' "$test_badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
        # Build-tools 37 aapt2 omits the instrumentation line from badging output.
        test_manifest="$("$AAPT2" dump xmltree --file AndroidManifest.xml "$test_apk")"
        instrumentation_target="$(
            printf '%s\n' "$test_manifest" | awk '
                /^[[:space:]]*E: instrumentation([[:space:]]|$)/ {
                    in_instrumentation = 1
                    next
                }
                in_instrumentation && /^[[:space:]]*E: / {
                    in_instrumentation = 0
                }
                in_instrumentation && /A: .*:targetPackage\(/ {
                    if (match($0, /="[^"]*"/)) {
                        print substr($0, RSTART + 2, RLENGTH - 3)
                        exit
                    }
                }
            '
        )"
        [[ "$test_package_id" == "${expected_id}.test" ]] || {
            echo "::error::$test_apk test applicationId is '$test_package_id', expected '${expected_id}.test'" >&2
            exit 1
        }
        [[ "$instrumentation_target" == "$expected_id" ]] || {
            echo "::error::$test_apk targetPackage is '$instrumentation_target', expected '$expected_id'" >&2
            exit 1
        }
    fi

    size="$(stat -c%s "$apk")"
    printf '| %s | %s | %s | %s | %s | %s |\n' \
        "${flavor^^}" "$package_id" "$version_name" "$min_sdk" "$target_sdk" "$size" >>"$summary"
done

cat "$summary"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    {
        echo "## Debug APK verification"
        echo
        cat "$summary"
    } >>"$GITHUB_STEP_SUMMARY"
fi
