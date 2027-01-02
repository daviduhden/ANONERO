# How ANONERO selects build inputs

The Android build compiles Kotlin and the JNI adapter. A separate native
build produces the Monero archives that the adapter links into
`libanonero.so`. Follow both paths when reviewing a toolchain change. The
files below hold the version and checksum declarations.

## Build toolchain

These are the repository's declared inputs. A resolved dependency graph,
a build log and a packaged library answer different questions. Check each
against the source revision under review.

| Component | Selected version or target | Authority |
| --- | --- | --- |
| Gradle wrapper | 9.9.4, binary distribution with a SHA-256 pin | [gradle/wrapper/gradle-wrapper.properties](../../gradle/wrapper/gradle-wrapper.properties) |
| Java | Temurin JDK 17 in CI, Java 17 source and target compatibility | [.github/workflows/test.yml](../../.github/workflows/test.yml), [app/build.gradle.kts](../../app/build.gradle.kts) |
| Android Gradle plugin and Kotlin | AGP 9.5.3, Kotlin 2.4.21 | [build.gradle.kts](../../build.gradle.kts), [gradle/libs.versions.toml](../../gradle/libs.versions.toml) |
| Android SDK | Compile 37.2, target 37, minimum 29 (Android 10) | [app/build.gradle.kts](../../app/build.gradle.kts) |
| SDK packages installed by CI | Android Build Tools 37.0.0, CMake 4.1.2 for JNI | [.github/workflows/test.yml](../../.github/workflows/test.yml), [.github/workflows/release.yml](../../.github/workflows/release.yml) |
| Android native toolchain | NDK r30 (30.0.16248370), API 29 for both ARM targets | [app/build.gradle.kts](../../app/build.gradle.kts), [external-libs/build.sh](../../external-libs/build.sh) |
| JNI library | C++17, `arm64-v8a` and `armeabi-v7a` on Android | [app/CMakeLists.txt](../../app/CMakeLists.txt) |
| Standalone archive build | CMake 4.4.5 in the pinned Debian container | [external-libs/build.sh](../../external-libs/build.sh), [external-libs/Containerfile](../../external-libs/Containerfile) |
| Wallet engine and JSON reader | Monero v0.18.5.5 and monero-lws v1.0.6 | [Paired Monero and LWS update](#paired-monero-and-lws-update) |

The standalone build produces archives before Gradle invokes the SDK
copy of CMake. The Linux x86-64 target supports native verification
and desktop JNI. Android ships only the two ARM architectures,
including in the universal APK.

## Find the source of a version

| File | What to check |
| --- | --- |
| [settings.gradle.kts](../../settings.gradle.kts) | Plugin repositories, Google Maven and Maven Central. Module-level dependency repositories are rejected. |
| [gradle/libs.versions.toml](../../gradle/libs.versions.toml) | Android, Kotlin and plugin versions, library aliases and platform declarations |
| [build.gradle.kts](../../build.gradle.kts) | Root plugin configuration and shared tasks |
| [gradle/wrapper/gradle-wrapper.properties](../../gradle/wrapper/gradle-wrapper.properties) | Gradle distribution URL and checksum |
| [gradle.properties](../../gradle.properties) | JVM and configuration cache settings, Android resource behavior and unit-test variant selection |
| [app/build.gradle.kts](../../app/build.gradle.kts) | Dependencies by configuration, SDK levels, JVM settings, native toolchain, product flavors and ABI filters |
| [app/CMakeLists.txt](../../app/CMakeLists.txt) | JNI sources, imported archives, link order and native library target |
| [external-libs/Makefile](../../external-libs/Makefile) | Base image digest, Debian snapshot, build timestamp, container engine and ABI targets |
| [external-libs/Containerfile](../../external-libs/Containerfile) | Native build environment and checks on patched dependency sources |
| [external-libs/build.sh](../../external-libs/build.sh) | Source archive locations, checksums, NDK, standalone CMake, target settings and build steps |
| [external-libs/patches/README.md](../../external-libs/patches/README.md) | Monero base revision, patch origins, licensing and changes to the wallet API |
| [.github/dependabot.yml](../../.github/dependabot.yml) | Ecosystems and directories that receive automated update proposals |

## Android libraries

Start with the configuration in the app module. Follow each `libs` alias to
the catalog. For a library managed by the Compose or Koin bill of materials,
check the platform version and the artifact selected for the relevant
variant. A catalog lists requested dependencies. The resolved graph can
include additional artifacts or select another version through constraints.

Group the compatibility checks by the behavior each dependency controls.

- **UI and lifecycle.** Compose, Navigation, Lifecycle and Koin affect
  screen state, navigation arguments and object lifetimes. Check lock,
  unlock, activity recreation and both [navigation graphs](design-system.md).
  The app declares Material 3 through the Compose BOM. A BOM constrains
  versions but does not add adaptive layouts or opt into experimental
  APIs. Check actual dependencies and imports before documenting a
  component as available. Compare the selected artifact against the
  [Material 3 release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)
  before relying on any new or experimental component.
- **Stored formats.** Kotlin serialization, DataStore and Bouncy Castle affect
  persisted data or credential handling. Keep fixtures for older backups,
  profile settings and failure cases. Review changes in exception behavior
  as well as serialized bytes. The root buildscript declares AGP on its classpath
  and forces Bouncy Castle 1.87 so build-time transitive artifacts match the
  reviewed app dependency. The app module applies `com.android.application` from
  that root classpath with `apply(plugin = ...)` instead of resolving AGP again
  through `pluginManagement`. Recheck this override and AGP declaration when
  updating AGP.
- **Network access.** Review the kmp-tor `runtime` and
  `resource-exec-tor` entries separately. Their catalog keys are
  `kmpTor` and `vKmpTorResource`. A resource artifact version alone
  cannot establish the version of the running executable. Check startup,
  listener loss, restart and offline behavior
  through the [transport policy](network-transport.md).
- **QR and UR exchange.** CameraX, BoofCV, ZXing and Hummingbird participate
  in capture or decoding. Include physical camera coverage and malformed,
  truncated and multipart inputs. Keep the NERO exchange compatible with
  the signing wallet.

Review the merged manifests for permissions, exported components and
minimum API requirements. A compile SDK change can satisfy a library
requirement while keeping the app's minimum and target levels unchanged.
Changing the target SDK calls for a separate review of Android behavior.

### Trace a selected dependency

A contributor with a prepared [development checkout](../build-and-release.md#build-from-source)
can inspect a runtime graph without producing an APK. These commands
run Gradle and may fetch dependencies.

```sh
./gradlew :app:dependencies --configuration anonDebugRuntimeClasspath
./gradlew :app:dependencyInsight --configuration neroReleaseRuntimeClasspath \
  --dependency androidx.compose.material3:material3
```

Choose the variant and library under review. Compare the selected
artifact, constraints and introducing paths with the catalog. Check the
other product before treating the selection as shared. For a build-time
warning, inspect plugin classpaths separately. Neither configuration
inventories the downloaded native sources or establishes which objects
the linker kept.

## Native libraries

The Git entry for `external-libs/monero` pins the upstream tree. The
[patch script](../../external-libs/patches/apply.sh) applies the wallet API
patches in filename order. The [Containerfile](../../external-libs/Containerfile)
applies the three dependency patches to its source copy. Review the pin and
patches together with the calls in
[the JNI adapter](../../app/src/main/cpp/anonero.cpp). Preserve upstream
attribution and the license for each patch.

- Match the Polyseed and utf8proc revisions in the build script to the
  nested dependencies introduced by the patches. Check bc-ur against its
  nested gitlink in patch 0002. A newer standalone release
  may have a different API or serialization behavior.
- Review Boost, zlib, OpenSSL, libsodium, Expat, Unbound, libzmq and libiconv
  in the context of their native consumers. In particular, check HTTPS
  failure behavior after changing [OpenSSL](https://openssl-library.org/news/openssl-3.5-notes/)
  or the Monero daemon patch.
- The [Android OpenSSL patch](../../external-libs/openssl-android-api.patch)
  selects the API-specific NDK compiler. The compiler defines
  `__ANDROID_API__`. Keep the generated configuration check that rejects
  a second definition.
- Compare the standalone toolchain with the Android Gradle plugin's NDK
  and CMake configuration. They have separate entry points. Confirm that
  both `armeabi-v7a` and `arm64-v8a` archives link and that each packaged
  native library loads on its target.

### What reaches the linker

The native build limits Android pkg-config metadata to the target
sysroot and selects the NDK symbol and object inspection tools. Linux
uses the container's host toolchain. Check libzmq's resolved configuration
and the generated Monero platform files when diagnosing tool selection.

The collector checks 41 required static archives per Android ABI.
Linux also needs `libz.a` and `monero/libwallet-crypto.a`. Other
archives can be present in the build output. Copy failures, empty
required files and symbolic links in place of required archives stop
collection. The [inventory fixture](../../scripts/tests/test_native_inventory.py)
compares those requirements with CMake imports using synthetic files.
It cannot verify machine code, symbol resolution or runtime behavior.

CI checks the native manifest before installing the Android archives.
The [ELF inspection](../../scripts/check-wallet-elf.py) examines exported
JNI functions and runtime dependencies in packaged APKs. Static archive
names alone cannot identify every object the linker retained.

## Native dependency patch review

A malformed or unexpected build input could change the bytes exchanged
between wallets or cause a logging failure. The three dependency patches act
on the container's copy after nested checkout. Verify all three source files
against the pinned inputs and expected results. Keep earlier dependency
layers independent of this step. Review added diagnostics and any
change to data exchanged between the two wallets separately.

- In bc-ur, the 32-bit unsigned specialization of `encodeTagAndValue`
  compiles shifts by 32–56 bits even though `length` can only select zero,
  one, two or four bytes for this type. Widen only the four high-byte
  operands. Preserve low bytes, ordering, fallthrough and CBOR length.
- An invalid Bytewords style must fail with a fixed exception in release
  builds. Check the standard, URI and minimal forms and invalid-style handling
  with assertions disabled. Rejected QR content must never enter a wallet.
- In easylogging++, omitting the prefix would construct a string from
  a null pointer. Use an empty string, which the implementation treats
  as no prefix. Explicit prefix arguments and log filtering stay unchanged.

Require a fresh native build on both Android ABIs and verify the compiler,
target, patch hashes, diagnostics and app linkage. Compare CBOR bytes on
both sides of 24, 256, 65536 and 2³², then exercise UR exchange in both
directions. Check filename formatting with omitted and explicit prefixes.
These changes do not authenticate UR data or establish log confidentiality.
If either behavior regresses, hold the release, revert the affected patch
and its build wiring together, and rebuild from the original pins.

## Review a proposed update

1. Identify the affected configuration, dependency path and reason for the
   change. Check the upstream release notes and any applicable advisory
   against the actual artifact and code path.
2. Compare downloads with trusted publisher metadata. The
   [native build](../../external-libs/build.sh) checks SHA-256 for source
   tarballs and CMake. It checks exact Git commits for libzmq, Polyseed
   and utf8proc. The NDK ZIP still uses a legacy SHA-1 check. Require
   the published SHA-256 digest before replacing that pin and rebuilding.
   Review the base image digest and
   package snapshot together. The Makefile's base, snapshot and epoch pins are
   non-overridable for production targets. Pin workflow actions to reviewed
   commit IDs.
3. Check what the build resolves, including plugins, transitive artifacts
   and both app flavors. The wrapper checksum covers the Gradle distribution
   alone. The project has no checked-in Gradle dependency lockfile or
   verification metadata. A generated checksum needs independent provenance
   before it can establish trust in an artifact.
4. Use the [build and release guide](../build-and-release.md) to identify
   the appropriate manual checks. Review native compilation, JNI contracts,
   Kotlin tests, lint, packaging and instrumented behavior for the same
   revision. Check the application IDs, ABIs and signing identities separately
   when reviewing release artifacts.

For workflow permissions and dependency review, see
[GitHub security](../development/github-security.md). For the binary interface between
the two builds, see [JNI contracts](jni-boundary.md).

### Android UI and QR upgrade review

The requested Core KTX and Activity Compose revisions retain a minimum
Android API below 29. The catalog BOM supplies Compose UI 1.13.1. Review the
resolved graph and merged permissions in CI. No complete third-party
license/notice inventory is checked in yet. Verify resolved Android artifacts
(including Bouncy Castle, BoofCV, Hummingbird, ZXing, and kmp-tor/Tor) and
native dependencies before distribution. The project license is Apache-2.0,
but bundled components retain their own licenses. Compare the
[Core](https://developer.android.com/jetpack/androidx/releases/core) and
[Activity](https://developer.android.com/jetpack/androidx/releases/activity)
changes with the [ZXing changes](https://github.com/zxing/zxing/releases/tag/zxing-3.6.0).

Keep wallet data in memory on the device. A malformed or oversized payload
must never substitute a previous payment QR, crash the screen or expose
contents in a diagnostic. Keep UTF-8 and the existing error correction level.
Test synthetic matrix round trips, rejected oversize input, camera exchange,
rotation and toast cancellation with lock overlays. A matrix round trip
cannot verify display contrast or a camera. Revert the affected pin and
repeat CI if interoperability or lifecycle checks fail.

### Boost.Histogram install selection

The pinned Boost distribution builds static Android libraries. B2 also
evaluates shared install aliases for the header-only Histogram project.
A local visibility requirement for examples makes every Android alternative
ineligible. See [upstream fix 433](https://github.com/boostorg/histogram/pull/433).
In the checksum-verified Linux and Android source copies, remove only that redundant
project requirement. Keep the parent hidden visibility and all warning flags.
Reject missing or ambiguous markers. No Monero, network or wallet code changes.
Confirm the selected toolchain, static libraries, hidden visibility, absence
of the selection diagnostic and JNI linkage for each ABI. Revert this local
adjustment on regression and retire it when updating to a fixed release.

## Evaluating C++20 and C++23

The project-owned JNI target pins C++17 (`CMAKE_CXX_STANDARD 17`,
`CMAKE_CXX_STANDARD_REQUIRED ON`, no GNU extensions). Monero's prebuilt archives
keep their own build settings. Inspect the actual compile commands and
prebuilt flags for both ABIs before raising the adapter standard. The [NDK C++ guide](https://developer.android.com/ndk/guides/cpp-support)
distinguishes compiler defaults from runtime support. Compare the selected
headers with the libc++ [C++20](https://libcxx.llvm.org/Status/Cxx20.html)
and [C++23](https://libcxx.llvm.org/Status/Cxx23.html) feature lists.
An upstream status entry alone cannot establish availability in the pinned NDK.

Evaluate C++20 spans only for bounded views whose backing storage outlives
conversion. A view cannot retain borrowed wallet2 rows across refresh.
Consider C++23 expected for internal conversion errors only after checking
the library feature macro. Keep exceptions contained, preserve pending JNI
exceptions and avoid changing Monero's ABI. Require clean builds and linkage
for both ARM targets, then exercise API 29 with CheckJNI before adopting either.

## Paired Monero and LWS update

The [Monero v0.18.5.5](https://github.com/monero-project/monero/releases/tag/v0.18.5.5)
gitlink is `618450bc6b3c9fc87f82156c9b6153f6af00b814`.
The [release delta](https://github.com/monero-project/monero/compare/v0.18.5.4...v0.18.5.5)
includes offline-signed transaction handling, incoming key scanning, HTTP header
parsing, TLS write synchronization, daemon fixes and a supercop gitlink change.
The Wallet API signatures and light RPC header did not change in that delta.
The existing API, Polyseed, UR, coin control, build and TLS patches remain necessary.
Keep returned signed-file relay disabled.

The native build pins [monero-lws v1.0.6](https://github.com/vtnerd/monero-lws/releases/tag/v1.0.6) at
`59bd4984b768eb349953bae7269c8b216f301c11`. The codeload archive SHA-256 is
`6f0881c4b4bf49a1e6ebf6a5576418678aad4485bd214003983b75da94c51430`.
Only the generic reader and error translation units enter the wallet archive.
The local [diagnostic patch](../../external-libs/lws/redact.patch) removes
JSON excerpts. The existing Monero dependency graph supplies Boost, RapidJSON,
epee and common headers. No second LMDB, Boost, OpenSSL, libc++ or Monero
runtime is required. The server, scanner, administration tools and database
implementations are excluded.

For each upgrade, check the exact upstream tags. These read-only queries
show the current pins. Substitute both tag names in each query when reviewing
a different release.

```sh
git ls-remote --exit-code https://github.com/monero-project/monero.git \
  'refs/tags/v0.18.5.5' 'refs/tags/v0.18.5.5^{}'
git ls-remote --exit-code https://github.com/vtnerd/monero-lws.git \
  'refs/tags/v1.0.6' 'refs/tags/v1.0.6^{}'
git ls-tree HEAD external-libs/monero
```

For an annotated tag compare the peeled `^{}` commit with the pin. For a
lightweight tag check the direct target is the expected commit. Stop if a
tag is missing or the release identity differs. Review signatures separately
where available. Check the upstream comparison, submodule trees, RPC writers,
server dispatch limits, tests and source notices. Compare the LWS Monero
gitlink with the app pin. Verify the archive digest independently. Change
the gitlink, native pins, version catalog, CI checks and patch bases together.
Reapply from clean sources, verify all three dependency file hashes, update the
[wire contract](light-wallet-server.md) and [regenerate the embedded Release jobs](../build-and-release.md#maintain-the-embedded-release-suite).
Review the [isolated fixture and device scenarios](../build-and-release.md#native-lws-verification)
before approving the pair.

## Check the notice inventory

The [reader notice](../../app/src/main/assets/licenses/monero-lws.txt)
carries the Monero Project BSD-3-Clause terms. The
[packaged notice](../../app/src/main/assets/licenses/NOTICE.txt) points
to the 2.5.2 tag and lists Monero, monero-lws, RapidJSON, Bytewords
and monero_c. The [root attribution record](../../NOTICE) separately
credits Monerujo and Roboto Mono. Neither list inventories every
transitive input.

Before redistribution, compare the actual assets and libraries in
both ABIs with the exact source revision, including dependencies such
as easylogging++ and CBOR-lite. Check attribution, relinking materials
and corresponding sources for the adapted LGPL-3.0 patches. Follow
the [distribution checklist](../development/validation.md#distribution-decision).
Source comparison alone cannot establish compliance of an APK.
