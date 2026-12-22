/*
 * Copyright (c) 2026, David Uhden Collado
 * Copyright (c) 2022-2026, r4v3r23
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

buildscript {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    configurations.all {
        // AGP 9.5.3 brings Bouncy Castle 1.80.2 onto the buildscript classpath.
        // Keep the build-time graph aligned with the reviewed app dependency 1.87.
        resolutionStrategy.force(
            "org.bouncycastle:bcprov-jdk18on:1.87",
            "org.bouncycastle:bcpkix-jdk18on:1.87",
            "org.bouncycastle:bcutil-jdk18on:1.87",
        )
    }
    dependencies {
        // Keep this literal in sync with `kotlin` in gradle/libs.versions.toml;
        // the version catalog accessor is not available inside buildscript{}.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

// Declare the Android plugin version here so the app module can apply the catalog alias.
plugins {
    alias(libs.plugins.androidApplication) apply false
}

// CodeQL's Gradle autobuilder requests this JVM lifecycle task after clean.
// Android exposes variant-specific compilation tasks instead.
tasks.register("testClasses") {
    group = "build"
    description = "Compile both debug flavors and their Kotlin unit tests."
    dependsOn(
        ":app:compileAnonDebugKotlin",
        ":app:compileNeroDebugKotlin",
        ":app:compileAnonDebugUnitTestKotlin",
        ":app:compileNeroDebugUnitTestKotlin",
    )
}
