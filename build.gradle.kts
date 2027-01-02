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
    configurations.classpath {
        // AGP 9.5.3 brings Bouncy Castle 1.80.2 onto the buildscript classpath.
        // Keep the build-time graph aligned with the reviewed app dependency 1.87.
        resolutionStrategy.force(
            "org.bouncycastle:bcprov-jdk18on:1.87",
            "org.bouncycastle:bcpkix-jdk18on:1.87",
            "org.bouncycastle:bcutil-jdk18on:1.87",
        )
    }
    dependencies {
        // Keep these literals in sync with `kotlin` and `agp` in gradle/libs.versions.toml;
        // the version catalog accessor is not available inside buildscript{}.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
        // CodeQL's Gradle autobuilder treats a contiguous Android Gradle plugin
        // coordinate in the root build file as an Android project and runs
        // `assemble`, which requires prebuilt native archives. Split the
        // coordinate so it runs the root `testClasses` task below instead.
        classpath(listOf("com.android.tools", "build:gradle:9.5.3").joinToString("."))
    }
}

// AGP also creates project configurations (lint, model and tooling classpaths) that
// resolve its transitive Bouncy Castle 1.80.2 outside the buildscript classpath. Keep
// every project configuration on the reviewed 1.87 set so the submitted dependency
// graph and offline tools match the app dependency.
allprojects {
    configurations.configureEach {
        resolutionStrategy.force(
            "org.bouncycastle:bcprov-jdk18on:1.87",
            "org.bouncycastle:bcpkix-jdk18on:1.87",
            "org.bouncycastle:bcutil-jdk18on:1.87",
        )
    }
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
