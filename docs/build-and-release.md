# Build and release

- **Contributors** can [build a debug APK](#build-from-source),
  [run tests](development/README.md#run-tests-locally) and
  [debug a disposable wallet](development/README.md#debug-a-wallet-session)
  without production keys.
- **Maintainers** can [check all variants](#manual-ci),
  [prepare a release](#prepare-a-release) and
  [verify the exact draft](#verify-and-publish-the-same-draft).
- **Installing a download?** Start with the
  [APK and certificate checks](android-release-signing.md#check-the-signer-before-installing).

## Build from source

Review the [build toolchain](architecture/dependencies.md#build-toolchain)
at the revision you intend to build. Use a fresh checkout for a different
Monero revision. The patch step modifies the submodule working tree.

### Prepare the host

These commands follow the Linux x86_64 build used by CI. Install Git,
Bash, GNU Make, Docker or Podman, JDK 17, Python 3.11 or later and the Android SDK
command-line tools. Use a container engine configured for your account.
Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to the SDK, with `sdkmanager`
and `adb` on your path. Android Studio users can install the same packages
through SDK Manager and select JDK 17 for Gradle.

```sh
git clone --recurse-submodules https://github.com/daviduhden/ANONERO.git
cd ANONERO
sdkmanager --install 'platform-tools' 'platforms;android-37.2' \
  'build-tools;37.0.0' 'ndk;30.0.16248370' 'cmake;4.1.2'
```

Review the SDK licenses when prompted. These package IDs correspond to the
[current app configuration](../app/build.gradle.kts). When building another
revision use the versions in that checkout. The native container downloads
its own compiler tools. Leave its standalone CMake selection intact.

### Build the native inputs

Run the following from the repository root in a fresh checkout. The patch step
updates the Monero submodule's files and index while preserving the pinned
commit. Keep unrelated work out of that submodule. The build downloads source
archives and replaces generated ABI directories. Run one native build at a
time because the containers use fixed names.

```sh
make -C external-libs patches
make -C external-libs android CONTAINER=podman NPROC=4
```

For Docker, use `CONTAINER=docker`. Lower `NPROC` if compiler processes exhaust
memory. Check for `external-libs/include/wallet2_api.h` and the wallet
archives under both `external-libs/arm64-v8a/monero/` and
`external-libs/armeabi-v7a/monero/`. Rebuild these after changing native
sources, dependencies or patches. Kotlin edits can reuse the matching archives.

### Assemble and install a debug build

Use the checked-in wrapper. The property below selects one installable APK
per flavor, each containing both supported ARM ABIs.

```sh
./gradlew -PanonDisableSplits=true :app:assembleAnonDebug :app:assembleNeroDebug
```

Choose one debug APK on a dedicated test device with USB debugging enabled.
Confirm the serial in `adb devices` before installing. For example, with only
one device connected and no existing debug installation, use

```sh
adb devices
adb install app/build/outputs/apk/anon/debug/app-anon-debug.apk
```

For NERO, select `app/build/outputs/apk/nero/debug/app-nero-debug.apk`.
Alternatively, open the repository root in Android Studio and run the
`anonDebug` or `neroDebug` variant. Debug builds use a separate `.debug`
package **on mainnet**. Never restore a real wallet in a debug build. For
stagenet use `anonStageNet` or `neroStageNet`. See [testing](development/README.md#run-tests-locally)
and [debugging](development/README.md#debug-a-wallet-session) for the next steps.

## Android variants

- Module: `:app`, namespace `dev.uhden`.
- Flavors: `anon` (full) and `nero` (view-only). Application IDs are
  `dev.uhden.anon` and `dev.uhden.nero`.
- Build types: `debug`, `release`, `stageNet` (debuggable with a `.stagenet` package suffix).
- ABI splits: `arm64-v8a`, `armeabi-v7a`, plus a universal APK. The separate Linux `x86_64` target supports host checks and desktop JNI. Android APKs contain ARM code.
- Release builds are deliberately unsigned in Gradle. The protected `sign-anon` and `sign-nero` jobs use independent keystores.
- Release minification is disabled (`isMinifyEnabled = false`). Enabling it
  requires reviewing JNI/reflection/kotlinx.serialization keep rules and instrumented
  validation.
- `packaging.jniLibs.useLegacyPackaging = true` is enabled. Changing it affects native
  library extraction/loading and must be validated on device.
- The JNI adapter is compiled by `app/CMakeLists.txt`. Wallet2 archives are prebuilt by
  `external-libs/`.
- `FLAG_SECURE`, backup exclusions, and the non-exported foreground service are app-level
  security settings. Do not change them as part of a build experiment.

## Build inputs

Read the files at the revision you intend to build. Use the
[dependency guide](architecture/dependencies.md) when updating a pin.

- [Gradle wrapper](../gradle/wrapper/gradle-wrapper.properties) and [version catalog](../gradle/libs.versions.toml) define the build tools and libraries.
- [Android configuration](../app/build.gradle.kts) defines SDK levels, flavors, version codes, and splits.
- [Native Makefile](../external-libs/Makefile) and [build script](../external-libs/build.sh) pin the container and native sources.
- [Tests](../.github/workflows/test.yml) and [Release](../.github/workflows/release.yml) select the CI toolchain and verification steps.

## Native build

```mermaid
flowchart LR
    M["Monero gitlink"] --> P["Wallet API and LWS patches"]
    P --> B["Native build container"]
    L["Pinned monero-lws archive"] --> W["Wire reader and redacted errors"]
    W --> B
    D["Pinned libraries and toolchain"] --> B
    B --> F["Linux codec fixture"]
    B --> C["Static archives for each ARM ABI"]
    C --> E["App CMake and JNI adapter"]
    E --> J["libanonero.so per ABI"]
    K["Kotlin and Android resources"] --> G["Gradle APK packaging"]
    J --> G
```

The [native job](../.github/workflows/test.yml) checks the source pins before
building. The `patches` prerequisite applies the Monero patch series and
initializes nested submodules. The container checks the monero-lws archive
digest before extracting the wire subtree and applying the diagnostic patch.

1. `make -C external-libs linux-x86_64 NPROC=4` builds the Linux image with
   the codec fixture. CI runs the fixture in a container without networking.
2. `make -C external-libs android NPROC=4` builds both Android targets. CI
   checks that each `monero/libwallet.a` contains the wire reader.
3. CI stages the ABI directories, `include/`, `VERSION` and an inventory.
   The [installer](../.github/scripts/install-native-archives.sh) verifies
   these inputs before the Android jobs use them.
4. App CMake links the JNI adapter, `libwallet_api.a`, `libwallet.a` and
   their dependencies. Gradle packages the result. The
   [ELF checker](../scripts/check-wallet-elf.py) inspects JNI exports and
   dynamic dependencies in debug, stageNet and unsigned release APKs.

The build is designed to be reproducible: pinned base image digest, Debian snapshot,
dependency versions and hashes, CMake/NDK archives, `SOURCE_DATE_EPOCH`, `ZERO_AR_DATE`,
`TZ=UTC`, and static archives. Do not add an unpinned download or a host toolchain
dependency.

Review [patch provenance and licensing](../external-libs/patches/README.md)
before redistributing native code. Confirm that the complete patch series
applies to the pinned submodule and that both architectures link.

## Native LWS verification

Use the [paired upgrade procedure](architecture/dependencies.md#paired-monero-and-lws-update).
To repeat the [native job](#native-build) codec check locally on Linux x86_64
with Docker, use a fresh checkout with initialized submodules.

```sh
make -C external-libs linux-x86_64 CONTAINER=docker NPROC=4
docker run --rm --network none anonero-linux /src/build/release/bin/anonero_lws_contract
```

The fixture exercises the reader with synthetic inputs. It cannot verify
server compatibility, route selection or behavior on Android.

Before distributing either product, require both ARM builds and an actual
v1.0.6 server with disposable accounts. Exercise pending creation, rescan
approval, empty and multi-account histories, freeze and thaw, NERO unknown
images and reimport, four priority fees, decoy shortages, rejected submission
and interrupted submission. Include malformed, truncated and oversized replies.
Test lock, suspension, server edits, reopen, profile changes and route loss
during each phase. Record redacted evidence separately per flavor and ABI.
A Linux codec result cannot establish Android routing or native lifetime safety.


## Reproducibility and supply chain

- Keep Gradle wrapper distribution URL and SHA-256 together.
- Keep every native dependency version next to its verified hash.
- Keep GitHub Actions pinned to full commit SHAs.
- Keep the release environment isolated and the publishing cache disabled.
- Do not commit keystores, APKs, native archives, logs, or generated caches.
- A Gradle dependency lockfile or verification metadata is not checked in. Adding one
  requires dependency resolution and an independent review of the generated inventory.
- A checksum failure is fatal. Do not replace a hash to make a build pass.

## Manual CI

The repository owner starts each workflow manually with `workflow_dispatch`.
Each downstream job depends on `authorize`, which checks both the original actor and
the user requesting a rerun. Release includes the required Tests jobs in
the same run. GitHub-managed scans have a separate lifecycle.

[Tests](../.github/workflows/test.yml) checks out the dispatched
`github.sha`. It accepts no checkout override. Jobs that run Gradle check
the wrapper JAR first. Java setup verifies signatures. Lint uses a
read-only dependency cache because it can run after a JVM failure.
Combined report names include `anon-nero`. See the
[shared helpers](development/ci.md#workflow-helper-scripts) for the individual
checks and [repository security](development/github-security.md) for permissions.

| Job | Purpose |
| --- | --- |
| `authorize` | Owner gate. Every other job needs it |
| `unit` | Runs JVM tests for both flavors in debug, stageNet and release |
| `lint` | Checks all six variants and uploads HTML/XML reports |
| `assemble` | Verifies the debug API 29 floor and JNI libraries in all six variants |
| `jni-contract` | `scripts/check-jni-contract.py`, `check-native-diagnostics.py`, `check-anonymity-boundaries.py`, `check-kotlin-cancellation.py`, `sync-release-test-jobs.py --check`, and the `scripts/tests` regression suite |
| `i18n` | `python3 scripts/check-i18n.py` (locale parity, plural quantities, placeholders/formats, untranslated values, duplicate keys, raw/edge whitespace, unresolved R/@ references, hardcoded Kotlin/XML text across main and flavor resources) |
| `native-language-policy` | Rejects project-owned Java sources |
| `native` | Verifies the Monero submodule/patch series, then builds the pinned archives |
| `instrumented` | API 35 emulator tests after `native` and `assemble` |

The assembly job keeps the debug APKs unsplit for installation. It also
checks both ARM splits and the universal APK for stageNet and unsigned
release builds on the runner. Only the debug APKs leave this job. The
protected release job builds its own unsigned inputs.

The instrumented job builds both debug flavors before starting an API 35 x86_64
emulator with ARM translation. Physical ARM devices still need separate checks.
It disables ABI splits for installation, checks the API floor and native
library, and uses software emulation when KVM is unavailable. Require
healthy guest services, successful exit codes, and nonempty test reports
for both flavors. See [CI troubleshooting](development/ci.md) for retry criteria.

The repository owner can request Tests from the Actions UI or GitHub CLI.

```sh
gh workflow run test.yml --ref main \
  -f run_instrumented=true
```

For [Dependency Review](../.github/workflows/dependency-review.yml),
compare the base and head that bound the change. Replace the example pull
request number with the one under review or use full commit SHAs.
This workflow checks vulnerabilities. Review licenses separately.

```sh
gh workflow run dependency-review.yml --ref main \
  -f base=main \
  -f head=refs/pull/123/head
```

For [repository guidance validation](../.github/workflows/agent-knowledge-validation.yml),
supply a base revision to assess committed changes since the merge base.
Omitting the base checks only the checked-out worktree. Record the run ID,
attempt and actual SHA for each check. See [CI troubleshooting](development/ci.md)
when a report is missing or a job fails.

## Maintain the embedded release suite

Edit shared jobs in [Tests](../.github/workflows/test.yml) first. Then
regenerate the marked section of [Release](../.github/workflows/release.yml).
Review the changes in both files and check job dependencies, token
permissions, cache policy, signing gates and staging conditions.

```sh
python3 scripts/sync-release-test-jobs.py --write
python3 scripts/sync-release-test-jobs.py --check
actionlint .github/workflows/*.yml
```

Release test checkouts use the immutable dispatched SHA and caches are disabled.
The aggregate job requires all mandatory checks and the native artifact from
the same run. Signing and draft staging also require instrumentation.

The native job writes `NATIVE-MANIFEST.txt` outside the artifact tree while
hashing the outputs, then moves it into the upload. Consumers compare
`source_sha` and `monero_sha` with the checkout and check the file inventory,
including the native build script, LWS adapter, fixture and patches.
`monero_describe` is informational. The manifest checks consistency within
the run. Verify publisher identity through the APK signing certificate.

## Prepare a release

**Version 2.4.0 was [published on December 26, 2026](https://github.com/daviduhden/ANONERO/releases/tag/v2.4.0).**
The release workflow still expects `v2.4.0` and code 12. That tag belongs
to the published commit. Keep it immutable. Use [Tests](#manual-ci) to
check later commits while the release settings still point to 2.4.0.

```mermaid
flowchart TD
    T["Annotated tag on reviewed main commit"] --> R["Release checks and unsigned build"]
    R --> I{"Instrumentation passed?"}
    I -->|No| X["No signing"]
    I -->|Yes| A["Sign ANON"]
    I -->|Yes| N["Sign NERO"]
    A --> P["Verify both identities and prepare inventory"]
    N --> P
    P --> D{"publish input"}
    D -->|false| S["Signed workflow artifacts"]
    D -->|true| V["Private draft"]
    V --> Q["Review digests, signatures and device evidence"]
    Q --> O["Owner-authorized publication outside Actions"]
```

For the next version, the release owner should complete these steps.

1. Choose a new semantic version and a version code greater than every
   distributed build. Update [Gradle](../app/build.gradle.kts), the
   [Release workflow](../.github/workflows/release.yml), version checks,
   [release notes](../.github/release-notes.md), changelog and upgrade matrix
   together. Use the `v` prefix only for the tag.
2. Review [environment protections](development/github-security.md#review-release-environments)
   and the signing identities. After explicit owner authorization, create
   and publish a protected annotated `v<SemVer>` tag at the reviewed `main`
   commit. Verify the remote tag and branch still identify that commit.
3. Dispatch Release from `main` only. Compare the checkout, tag and run
   SHA with the approved commit. Stop if the branch advanced.

| Stage | What it does |
| --- | --- |
| `authorize` | Owner gate. Every other job needs it |
| `test` | Aggregates the embedded Tests jobs for the dispatched SHA |
| `build` | Verifies version/tag, enforces Kotlin/C++ policy, installs native archives, builds unsigned release APKs, verifies package ID, version, minSdk, ABI splits, non-debuggability, and six artifacts |
| `sign-anon`, `sign-nero` | Require successful instrumentation, use separate protected environments, validate alignment, sign with v2/v3 and verify the package and pinned certificate |
| `prepare` | Checks both identities, verifies the artifact inventory and consolidates the APKs and `SHA256SUMS` |
| `publish` | Requires `publish=true`, successful instrumentation and an eligible release build. Rechecks the tag, commit and checksums before staging a private draft |

For a separately authorized signing run without draft staging, set
`TAG` in your shell to the **new** reviewed tag after updating the workflow.
Skipping instrumentation permits only an unsigned diagnostic build.

```sh
gh workflow run release.yml --ref main \
  -f tag="${TAG:?Set TAG to the reviewed annotated tag}" -f publish=false -f run_instrumented=true
```

For an authorized draft run, set `publish=true`. This still requires the
protected `release` environment and stops at a private draft. Each dispatch
builds a new inventory. Use only the successful run that produced the draft
for final verification.

### Release invariants

- Require the protected tag on the exact dispatched commit.
  Keep the prefix out of Android version fields and APK filenames.
- Six versioned APKs, with arm64-v8a, armeabi-v7a and universal builds per app.
  `ANON-<version>.apk`, `NERO-<version>.apk`, `anon-release.apk` and `nero-release.apk`
  are byte-identical copies of the corresponding universal APKs.
- Application IDs must be `dev.uhden.anon` / `dev.uhden.nero`.
- `minSdk` must be 29. Release APKs must not be debuggable.
- Only arm64-v8a and armeabi-v7a are accepted. Every APK contains
  `lib/<abi>/libanonero.so`.
- Use the [separate signing environments](android-release-signing.md#key-custody).
  Keep keys out of builds, draft staging and the other app's signing job.
- The build checks 16 KiB ELF LOAD alignment of packaged arm64-v8a libraries,
  and signing checks ZIP alignment before and after signing.
- The publish job refuses to overwrite an existing release’s assets.
- Gradle caches are disabled in the publishing workflow to avoid cache poisoning before
  signing.

### Candidate verification

Compare the [tag and package checks](#release-invariants) with the
[signing identities](android-release-signing.md) and the approved checkout.
Each download uses the producing job's attempt within the same run and
rejects digest mismatches. Inspect both signing summaries and compare
SHA-256 inventories. Check shared library ELF type before and after signing.
See [partial reruns](development/ci.md#missing-apks-after-a-partial-rerun).

### Verify and publish the same draft

1. Confirm the [release checklist](development/validation.md#distribution-decision), including physical device
   tests and updates from previous versions. Require successful CI for
   both apps and review all warnings. Confirm the version code exceeds
   every distributed build.
2. Record the repository, draft ID, workflow run, producer attempts,
   commit and protected tag. Check the draft title `ANONERO <version>`,
   false pre-release flag, and [notes](../.github/release-notes.md) against the
   approved revision. Download all eleven draft assets for independent
   inspection. Verify every APK manifest and [signature](android-release-signing.md),
   compare digests with the job summary, and check `SHA256SUMS` and all
   universal aliases. Reject missing, extra or changed files.
   When the owner has configured GnuPG signing, sign the verified
   `SHA256SUMS` outside Actions. Verify and attach `SHA256SUMS.asc`
   to the same draft and record its digest alongside the eleven originals. It is
   a manual twelfth asset added after the workflow verifies the staged inventory.
3. Require explicit owner authorization for public distribution. Advance
   authorization may cover promotion of this exact release once every
   check succeeds. Permission to run the workflow or stage a draft alone
   does not authorize distribution.
4. Immediately before publication, recheck the remote tag, draft ID,
   private status, notes and inventory. Use a separate GitHub CLI operation
   outside Actions to publish the verified draft by ID. Set pre-release to
   false and mark the stable release as Latest. Never rebuild to promote
   the draft, overwrite an asset or modify a previous release.
5. Read back the published release. Confirm the same ID, tag, SHA, title,
   notes, public status, Latest designation and all recorded file digests. If any
   check fails or the result is uncertain, halt and preserve the evidence.
   Inspect the remote state before considering a retry.
