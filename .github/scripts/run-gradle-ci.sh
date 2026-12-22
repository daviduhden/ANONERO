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

# Run Gradle and retry once only after an exit-code-1 pre-task configuration failure
# caused by Maven Central GET/HEAD HTTP 429. Reject task/test, compilation, script,
# multiple-failure, and mixed-error logs; keep the first log and return the final
# failure status. Wait 120-180 seconds to stagger retries.
set -euo pipefail

log=$(mktemp)
trap 'rm -f -- "$log"' EXIT
if ./gradlew --console=plain "$@" 2>&1 | tee "$log"; then
    exit 0
else
    statuses=("${PIPESTATUS[@]}")
fi

# Retry one Maven Central throttle before any task starts. This includes both
# root-classpath configuration and lint/test compile-classpath resolution during
# configuration, but never a failure once a task or test has begun.
if ((statuses[1] != 0)); then
    exit "${statuses[1]}"
fi
if ((statuses[0] != 1)) ||
    grep -Eq '^[[:space:]]*> Task |^FAILURE: Build completed with [0-9]+ failures' "$log" ||
    grep -Eq '^e: |Script compilation error|Execution failed for task |Could not compile ' "$log" ||
    ! grep -Eq 'Could not resolve all (artifacts|files) for configuration ' "$log" ||
    ! awk '
        /Could not (GET|HEAD) / && !/^Caused by:/ {
            if (!/Could not (GET|HEAD) \047https:\/\/repo\.maven\.apache\.org\/maven2\// ||
                (getline) != 1 || !/^[[:space:]]*> Received status code 429 from server:/) {
                mixed = 1
            } else {
                throttled = 1
            }
        }
        END { exit (!throttled || mixed) }
    ' "$log"; then
    exit "${statuses[0]}"
fi

# A minute can still fall within the throttle window. Stagger CI jobs so
# they do not all issue the same classpath requests again at the same time.
delay=$((120 + RANDOM % 61))
echo "::warning::Maven Central throttled Gradle configuration. Retrying once in $delay seconds."
sleep "$delay"
./gradlew --console=plain "$@"
