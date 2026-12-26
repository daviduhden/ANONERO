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

plugins {
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.compose.compiler)
}

// Apply AGP from the root forced buildscript classpath instead of resolving it again
// through pluginManagement with AGP's older transitive Bouncy Castle artifacts.
apply(plugin = "com.android.application")

// Connected Android tests install the debug APK directly; ABI splits produce
// several APKs and make that installation ambiguous. The test workflow sets this
// property, while production releases keep the normal per-ABI splits.
val disableAbiSplitsForTests =
    providers
        .gradleProperty("anonDisableSplits")
        .map { value -> value.toBooleanStrict() }
        .orElse(false)
        .get()

configure<com.android.build.api.dsl.ApplicationExtension> {
    namespace = "dev.uhden"
    // compile/target are independent of the minimum. Android 10 (API 29) is the
    // supported floor; raising targetSdk changes runtime behavior and needs tests.
    // Compile against the pinned API 37 minor revision while targeting API 37.
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "dev.uhden"
        minSdk = 29
        targetSdk = 37
        // Keep versionName/versionCode in sync with the release tag and the version
        // checks in .github/workflows/release.yml and docs/build-and-release.md.
        versionCode = 12
        versionName = "2.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            // Only ABIs for which external-libs builds Monero archives. x86_64 is
            // intentionally absent; do not add it without a native build target.
            //noinspection ChromeOsAbiSupport
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Production APKs are intentionally unsigned here. GitHub Actions signs
            // them with the protected release Keystore after verifying every artifact.
            // Never fall back to the debug key for a release build.
            signingConfig = null
        }
        // Debug-signed stagenet build for testing; it is debuggable, uses its own
        // package suffix, and is not a production release artifact.
        create("stageNet") {
            isMinifyEnabled = false
            isDebuggable = true
            applicationIdSuffix = ".stagenet"
            versionNameSuffix = "-stagenet"
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The JNI adapter is compiled here; Monero itself is prebuilt by external-libs.
    // Pin the Android SDK CMake package; app/CMakeLists.txt requires >= 3.22.
    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = "4.1.2"
        }
    }

    splits {
        abi {
            isEnable = !disableAbiSplitsForTests
            reset()
            // These are the only ABIs for which external-libs/Makefile builds the
            // Monero static archives. Do not advertise x86_64 without native support.
            include("armeabi-v7a", "arm64-v8a")
            // The universal APK only makes sense when ABI splits are enabled.
            isUniversalApk = !disableAbiSplitsForTests
        }
    }

    // The app changes locale at runtime. Play language splits would remove the
    // resources the user switches to, so keep every locale in the bundle.
    bundle {
        language {
            enableSplit = false
        }
    }

    packaging {
        // Keep legacy native-library packaging; changing it affects extraction and
        // System.loadLibrary behavior and requires device validation.
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }

    flavorDimensions += "anon_mode"

    // Both products share Kotlin and JNI. The package suffix separates installs and
    // VIEW_ONLY selects the NERO application paths at build time.
    productFlavors {
        create("anon") {
            applicationIdSuffix = ".anon"
            dimension = "anon_mode"
            buildConfigField("String", "FLAVOR", "\"anon\"")
            buildConfigField("boolean", "VIEW_ONLY", "false")
        }
        create("nero") {
            applicationIdSuffix = ".nero"
            dimension = "anon_mode"
            buildConfigField("String", "FLAVOR", "\"nero\"")
            buildConfigField("boolean", "VIEW_ONLY", "true")
        }
    }

    // Product resources follow the production IDs. Kotlin and JNI stay shared.
    sourceSets {
        getByName("anon").setRoot("src/dev/uhden/anon")
        getByName("nero").setRoot("src/dev/uhden/nero")
    }

    // Keep these in sync with ANDROID_BUILD_TOOLS / ANDROID_NDK / ANDROID_CMAKE in the
    // workflows and with NDK_REVISION in external-libs/build.sh. The standalone native
    // archives use their own CMake toolchain pin in external-libs/build.sh.
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"
}

dependencies {

    add("implementation", libs.androidx.core.ktx)
    add("implementation", libs.androidx.core.splashscreen)
    add("implementation", libs.androidx.lifecycle.runtime.ktx)
    add("implementation", libs.androidx.lifecycle.compose)
    add("implementation", libs.androidx.runtime.compose)
    add("implementation", libs.androidx.activity.compose)
    add("implementation", libs.androidx.compose.runtime)
    add("implementation", libs.androidx.compose.runtime.livedata)
    add("implementation", libs.androidx.compose.animation)
    add("implementation", libs.androidx.navigation.compose)
    add("implementation", libs.androidx.datastore.preferences)
    add("implementation", platform(libs.androidx.compose.bom))
    add("implementation", libs.androidx.ui)
    add("implementation", libs.androidx.ui.graphics)
    add("implementation", libs.androidx.ui.tooling.preview)
    add("implementation", libs.androidx.material3)
    add("implementation", libs.androidx.compose.material.icons.extended)
    add("implementation", libs.androidx.camera.core)
    add("implementation", libs.androidx.camera.camera2)
    add("implementation", libs.androidx.camera.lifecycle)
    add("implementation", libs.androidx.camera.camera.view)
    add("implementation", platform(libs.koin.bom))
    add("implementation", libs.koin.core)
    add("implementation", libs.koin.android)
    add("implementation", libs.koin.androidx.compose)
    add("implementation", libs.kotlinx.serialization.json)
    add("implementation", libs.kotlinx.coroutines.android)
    add("implementation", libs.org.boofcv.boofcv.core)
    add("implementation", libs.com.google.zxing.core)
    add("implementation", libs.com.google.accompanist.permissions)
    add("implementation", libs.com.jakewharton.timber)
    add("implementation", libs.org.bouncycastle.bcprov)
    add("implementation", libs.com.sparrowwallet.hummingbird)
    add("implementation", libs.io.matthewnelson.kmp.tor.runtime)
    add("implementation", libs.io.matthewnelson.kmp.resource.exec.tor)
    add("implementation", libs.io.github.dokar3.sonner)
    add("implementation", libs.dev.chrisbanes.haze)
    add("implementation", libs.dev.chrisbanes.haze.blur)
    add("testImplementation", libs.junit)
    add("androidTestImplementation", libs.androidx.junit)
    add("androidTestImplementation", libs.androidx.espresso.core)
    add("androidTestImplementation", platform(libs.androidx.compose.bom))
    add("androidTestImplementation", libs.androidx.ui.test.junit4)
    add("debugImplementation", libs.androidx.ui.tooling)
    add("debugImplementation", libs.androidx.ui.test.manifest)
}
