# Build and release

**Contributors** can [build from source](#6-build-from-source-as-a-contributor),
[run local tests](development/README.md#run-tests-locally) and
[debug a session](development/README.md#debug-a-wallet-session) without any production keys.

**Maintainers** can [review CI](#4-github-actions-test-pipeline),
[prepare a signed release](#5-github-actions-release-pipeline) and
[verify a draft before publication](#verify-and-publish-the-same-draft).
For a downloaded APK, use the [installation checks](android-release-signing.md#check-the-signer-before-installing).

## 1. Find the build inputs

Read the files at the revision you intend to build. Use the
[dependency guide](architecture/dependencies.md) when updating a pin.

- [Gradle wrapper](../gradle/wrapper/gradle-wrapper.properties) and [version catalog](../gradle/libs.versions.toml) define the build tools and libraries.
- [Android configuration](../app/build.gradle.kts) defines SDK levels, flavors, version codes, and splits.
- [Native Makefile](../external-libs/Makefile) and [build script](../external-libs/build.sh) pin the container and native sources.
- [Tests](../.github/workflows/test.yml) and [Release](../.github/workflows/release.yml) select the CI toolchain and verification steps.

## 2. Android build shape

- Module: `:app`, namespace `dev.uhden`.
- Flavors: `anon` (full) and `nero` (view-only). Application IDs are
  `dev.uhden.anon` and `dev.uhden.nero`.
- Build types: `debug`, `release`, `stageNet` (debuggable, stagenet suffix).
- ABI splits: `arm64-v8a`, `armeabi-v7a`, plus a universal APK. `x86_64` is absent because
  there is no native build target for it.
- Release builds are deliberately unsigned in Gradle. The protected `sign-anon` and `sign-nero` jobs use independent keystores.
- Release minification is disabled (`isMinifyEnabled = false`). Enabling it
  requires reviewing JNI/reflection/kotlinx.serialization keep rules and instrumented
  validation.
- `packaging.jniLibs.useLegacyPackaging = true` is enabled; changing it affects native
  library extraction/loading and must be validated on device.
- The JNI adapter is compiled by `app/CMakeLists.txt`; wallet2 archives are prebuilt by
  `external-libs/`.
- `FLAG_SECURE`, backup exclusions, and the non-exported foreground service are app-level
  security settings; do not change them as part of a build experiment.

## 3. Native build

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
   dynamic dependencies in debug and unsigned release APKs.

The build is designed to be reproducible: pinned base image digest, Debian snapshot,
dependency versions and hashes, CMake/NDK archives, `SOURCE_DATE_EPOCH`, `ZERO_AR_DATE`,
`TZ=UTC`, and static archives. Do not add an unpinned download or a host toolchain
dependency.

Review [patch provenance and licensing](../external-libs/patches/README.md)
before redistributing native code. Confirm that the complete patch series
applies to the pinned submodule and that both architectures link.

## 4. GitHub Actions: test pipeline

All repository workflows accept only `workflow_dispatch`. The release workflow embeds the same
required test jobs in its own execution; it does not call or dispatch another workflow. There are no `push`, `pull_request`, or tag triggers. Every other job depends on
an `authorize` job that requires the repository owner as both `github.actor` and
`github.triggering_actor`.

The Tests workflow checks out only the dispatched commit (`github.sha`). It has no
revision-redirect input, so a dispatch cannot run cache-capable jobs against another
revision. Shared shell logic lives in `.github/scripts/`: Gradle wrapper and
Kotlin/C++ policy checks, Android SDK/NDK installation, runner disk cleanup,
debug APK verification, lint XML summaries, native archive verification, and the
bounded Gradle/emulator wrappers. Java setup enforces `verify-signature: true`;
lint keeps its dependency cache read-only because it can run after a failed JVM job.
Mixed-flavor artifacts include `anon-nero` in their upload names. The separate
Dependency Review workflow is also owner-gated and manual-only; it compares
dependency snapshots between owner-supplied base and head refs with vulnerability
checks enabled, no license policy, and no pull-request write permission.
See [`docs/development/github-security.md`](development/github-security.md) for the GitHub security
configuration and administrative procedures.

| Job | Purpose |
| --- | --- |
| `authorize` | Owner gate; every other job needs it |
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

Use `main` for development, validation and releases. Dispatch Tests from
that branch and record the actual commit. The workflow accepts no separate
checkout ref input. Every job that invokes Gradle verifies that
`gradle/wrapper/gradle-wrapper.jar` is present before invoking Gradle.

For Dependency Review, substitute the actual pull request number and confirm
the base and head refer to the changes under review.

```sh
gh workflow run dependency-review.yml --ref main \
  -f base=main \
  -f head=refs/pull/123/head
```

## 5. GitHub Actions: release pipeline

The following steps require the release owner. Debug builds and local tests
do not need these permissions.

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

Dispatch [Release](../.github/workflows/release.yml) manually from `main`,
the only development and release branch. Use an immutable, protected, annotated
tag in the form `v<SemVer>`. For version 2.4.0 the existing tag must be `v2.4.0`, with
Android `versionName` set to `2.4.0` and `versionCode` set to 12. Tag creation
and publication require explicit owner authorization. The reviewed commit,
dispatched SHA, checkout and tag must agree. Check the [environment
policies](development/github-security.md) before dispatch.

| Stage | What it does |
| --- | --- |
| `authorize` | Owner gate; every other job needs it |
| `test` | Aggregates the embedded Tests jobs for the dispatched SHA |
| `build` | Verifies version/tag, enforces Kotlin/C++ policy, installs native archives, builds unsigned release APKs, verifies package ID, version, minSdk, ABI splits, non-debuggability, and six artifacts |
| `sign-anon`, `sign-nero` | Require successful instrumentation, use separate protected environments, validate alignment, sign with v2/v3 and verify the package and pinned certificate |
| `prepare` | Checks both identities, verifies the artifact inventory and consolidates the APKs and `SHA256SUMS` |
| `publish` | Requires `publish=true`, successful instrumentation and an eligible release build. Rechecks the tag, commit and checksums before staging a private draft |

After authorization, request a signing run without creating a draft.

```sh
gh workflow run release.yml --ref main \
  -f tag=v2.4.0 -f publish=false -f run_instrumented=true
```

For an authorized draft run, set `publish=true`. This still requires the
protected `release` environment and stops at a private draft. Each dispatch
builds a new inventory. Use only the successful run that produced the draft
for final verification.

### Release invariants

- Require the protected tag `v2.4.0` on the exact dispatched commit.
  Keep the prefix out of Android version fields and APK filenames.
- Six versioned APKs, with arm64-v8a, armeabi-v7a and universal builds per app.
  `ANON-2.4.0.apk`/`NERO-2.4.0.apk` and `anon-release.apk`/`nero-release.apk`
  are byte-identical copies of the corresponding universal APKs.
- Application IDs must be `dev.uhden.anon` / `dev.uhden.nero`.
- `minSdk` must be 29; release APKs must not be debuggable.
- Only arm64-v8a and armeabi-v7a are accepted; every APK contains
  `lib/<abi>/libanonero.so`.
- `android-anon-release` holds `ANON_KEYSTORE_BASE64`, `ANON_KEYSTORE_PASSWORD`
  and public variable `ANON_CERT_SHA256`. `android-nero-release` holds the
  corresponding `NERO_*` values. The signing jobs additionally accept optional
  `ANON_KEY_PASSWORD`/`NERO_KEY_PASSWORD` secrets and `ANON_KEY_ALIAS`/`NERO_KEY_ALIAS`
  variables; provisioning does not create them. Their absence falls back to the
  keystore password and the flavor name. Provisioned PKCS#12 stores use the store
  password as the key password; set a distinct `*_KEY_PASSWORD` only for an
  externally created keystore.
- The build checks 16 KiB ELF LOAD alignment of packaged arm64-v8a libraries,
  and signing checks ZIP alignment before and after signing.
- The publish job refuses to overwrite an existing release’s assets.
- Gradle caches are disabled in the publishing workflow to avoid cache poisoning before
  signing.

### Verify and publish the same draft

1. Confirm the [release checklist](development/validation.md), including physical device
   tests and updates from previous versions. Require successful CI for
   both apps and review all warnings. Confirm the version code exceeds
   every distributed build.
2. Record the repository, draft ID, workflow run, producer attempts,
   commit and protected tag. Check the draft title `ANONERO 2.4.0`,
   pre-release flag, and [notes](../.github/release-notes.md) against the
   approved revision. Download all eleven draft assets for independent
   inspection. Verify every APK manifest and [signature](android-release-signing.md),
   compare digests with the job summary, and check `SHA256SUMS` and all
   universal aliases. Reject missing, extra or changed files.
   When the owner has configured GnuPG signing, sign the verified
   `SHA256SUMS` outside Actions. Verify and attach `SHA256SUMS.asc`
   to the same draft and record its digest alongside the eleven originals; it is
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

## 6. Build from source as a contributor

### Prepare the host

These commands follow the Linux x86_64 build used by CI. Install Git,
Bash, GNU Make, Docker or Podman, JDK 17, Python 3 and the Android SDK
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

## 7. Reproducibility and supply chain

- Keep Gradle wrapper distribution URL and SHA-256 together.
- Keep every native dependency version next to its verified hash.
- Keep GitHub Actions pinned to full commit SHAs.
- Keep the release environment isolated and the publishing cache disabled.
- Do not commit keystores, APKs, native archives, logs, or generated caches.
- A Gradle dependency lockfile or verification metadata is not checked in; adding one
  requires dependency resolution and an independent review of the generated inventory.
- A checksum failure is fatal; do not replace a hash to make a build pass.

## 8. Troubleshooting matrix

| Symptom | Likely cause | Check |
| --- | --- | --- |
| `native` job fails before compiling | Monero submodule uninitialized or a patch does not apply | `git ls-tree HEAD external-libs/monero`, `ls external-libs/patches`, `make -C external-libs patches` |
| JNI symbol mismatch | Kotlin `external` name and export diverged | `python3 scripts/check-jni-contract.py` |
| Link failure in app CMake | NDK/CMake or archive set mismatch | `app/CMakeLists.txt`, `external-libs/<abi>/monero/` |
| Release APK count wrong | ABI split or flavor output missing | Build log and `app/build/outputs/apk/` |
| minSdk verification fails | Manifest/AGP change | `app/build.gradle.kts` and `aapt2 dump badging` |
| Signing fails | Missing/invalid release environment secrets | app-specific signing environment |
| Localization check fails | Missing locale key/plural, placeholder/format mismatch, untranslated copy, unresolved resource or hardcoded UI text | `python3 scripts/check-i18n.py` |
| Workflow YAML invalid | Syntax/permissions/action pin error | Parse the YAML and run actionlint against the affected workflow |

## 9. Maintain the embedded release suite

After editing shared Tests jobs, regenerate only the marked block with
`python3 scripts/sync-release-test-jobs.py --write` and verify with `--check` plus actionlint.
Release test checkouts use the immutable dispatched SHA and caches are disabled.
The aggregate job requires all mandatory checks and the native artifact from
the same run. Signing and draft staging also require instrumentation.

The native job writes `NATIVE-MANIFEST.txt` outside the artifact tree while
hashing the outputs, then moves it into the upload. Consumers compare
`source_sha` and `monero_sha` with the checkout and check the file inventory,
including the native build script, LWS adapter, fixture and patches.
`monero_describe` is informational. The manifest checks consistency within
the run. Verify publisher identity through the APK signing certificate.

## Candidate verification

Compare the [tag and package checks](#release-invariants) with the
[signing identities](android-release-signing.md) and the approved checkout.
Each download uses the producing job's attempt within the same run and
rejects digest mismatches. Inspect both signing summaries and compare
SHA-256 inventories. Check shared library ELF type before and after signing.
See [partial reruns](development/ci.md#missing-apks-after-a-partial-rerun).

## Native LWS verification

Use the [paired upgrade procedure](architecture/dependencies.md#paired-monero-and-lws-update).
To repeat the [native job](#3-native-build) codec check locally on Linux x86_64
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
