# How ANONERO selects build inputs

The Android build compiles Kotlin and the JNI adapter. A separate native
build produces the Monero archives that the adapter links into
`libanonero.so`. Follow both paths when reviewing a toolchain change. The
files below hold the version and checksum declarations.

## Find the source of a version

| File | What to check |
| --- | --- |
| [settings.gradle.kts](../../settings.gradle.kts) | Plugin repositories, Google Maven and Maven Central. Module-level dependency repositories are rejected. |
| [gradle/libs.versions.toml](../../gradle/libs.versions.toml) | Android, Kotlin and plugin versions, library aliases and platform declarations |
| [build.gradle.kts](../../build.gradle.kts) | Root plugin configuration and shared tasks |
| [gradle/wrapper/gradle-wrapper.properties](../../gradle/wrapper/gradle-wrapper.properties) | Gradle distribution URL and checksum |
| [app/build.gradle.kts](../../app/build.gradle.kts) | Dependencies by configuration, SDK levels, JVM settings, native toolchain, product flavors and ABI filters |
| [app/CMakeLists.txt](../../app/CMakeLists.txt) | JNI sources, imported archives, link order and native library target |
| [external-libs/Containerfile](../../external-libs/Containerfile) | Base image, package snapshot and native build environment |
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

- **UI and lifecycle.** Compose, Navigation, Lifecycle and Koin affect screen
  state, navigation arguments and object lifetimes. Check lock and unlock,
  activity recreation and both navigation graphs.
- **Stored formats.** Kotlin serialization, DataStore and Bouncy Castle affect
  persisted data or credential handling. Keep fixtures for older backups,
  profile settings and failure cases. Review changes in exception behavior
  as well as serialized bytes.
- **Network access.** Review the kmp-tor runtime alongside the packaged Tor
  executable. Check startup, listener loss, restart and offline behavior
  through the [transport policy](network-transport.md).
- **QR and UR exchange.** CameraX, BoofCV, ZXing and Hummingbird participate
  in capture or decoding. Include physical camera coverage and malformed,
  truncated and multipart inputs. Keep the NERO exchange compatible with
  the signing wallet.

Review the merged manifests for permissions, exported components and
minimum API requirements. A compile SDK change can satisfy a library
requirement while keeping the app's minimum and target levels unchanged.
Changing the target SDK calls for a separate review of Android behavior.

## Native libraries

The Git entry for `external-libs/monero` pins the upstream tree. The
[patch script](../../external-libs/patches/apply.sh) applies the series in
filename order. Review the pin and patches together with the calls in
[the JNI adapter](../../app/src/main/cpp/anonero.cpp). Preserve upstream
attribution and the license for each patch.

- Match the Polyseed, utf8proc and bc-ur revisions in the build script to the
  nested dependencies introduced by the patches. A newer standalone release
  may have a different API or serialization behavior.
- Review Boost, zlib, OpenSSL, libsodium, Expat, Unbound, libzmq and libiconv
  in the context of their native consumers. In particular, check HTTPS
  failure behavior after changing OpenSSL or the Monero daemon patch.
- The [Android OpenSSL patch](../../external-libs/openssl-android-api.patch)
  selects the API-specific NDK compiler. The compiler defines
  `__ANDROID_API__`. Keep the generated configuration check that rejects
  a second definition.
- Compare the standalone toolchain with the Android Gradle plugin's NDK
  and CMake configuration. They have separate entry points. Confirm that
  both `armeabi-v7a` and `arm64-v8a` archives link and that each packaged
  native library loads on its target.

## Review a proposed update

1. Identify the affected configuration, dependency path and reason for the
   change. Check the upstream release notes and any applicable advisory
   against the actual artifact and code path.
2. Verify archive checksums against trusted publisher metadata. The native
   script uses SHA-256 for source downloads and a separate SHA-1 check for
   the NDK archive. Review the base image digest and package snapshot
   together. Pin workflow actions to reviewed commit IDs.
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
[GitHub security](../github-security.md). For the binary interface between
the two builds, see [JNI contracts](jni-boundary.md).
