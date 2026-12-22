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

# Check that the checked-in wrapper JAR and properties exist and that
# distributionSha256Sum is pinned before setup-gradle or any Gradle run.
# setup-gradle with validate-wrappers: true validates the wrapper JAR itself.
set -euo pipefail

wrapper="gradle/wrapper/gradle-wrapper.jar"
properties="gradle/wrapper/gradle-wrapper.properties"

if [[ ! -s "$wrapper" ]]; then
    echo "::error::gradle/wrapper/gradle-wrapper.jar is missing; commit the pinned wrapper." >&2
    exit 1
fi
if [[ ! -s "$properties" ]]; then
    echo "::error::$properties is missing; commit the pinned wrapper properties." >&2
    exit 1
fi
if ! grep -Eq '^distributionSha256Sum=[0-9a-f]{64}$' "$properties"; then
    echo "::error::$properties must pin distributionSha256Sum with 64 lowercase hex digits." >&2
    exit 1
fi

echo "Gradle wrapper JAR and pinned distribution checksum are present."
