# Build and release

## 1. Find the build inputs

Read the files at the revision you intend to build. Use the
[dependency guide](architecture/dependencies.md) when updating a pin.

- [Gradle wrapper](../gradle/wrapper/gradle-wrapper.properties) and [version catalog](../gradle/libs.versions.toml) define the build tools and libraries.
- [Android configuration](../app/build.gradle.kts) defines SDK levels, flavors, version codes, and splits.
- [Native Makefile](../external-libs/Makefile) and [build script](../external-libs/build.sh) pin the container and native sources.
- [Tests](../.github/workflows/test.yml) and [Release](../.github/workflows/release.yml) select the CI toolchain and verification steps.

## 2. Android build shape

- Module: `:app`, namespace `io.anonero`.
- Flavors: `anon` (full) and `nero` (view-only). Application IDs are
  `dev.uhden.anon` and `dev.uhden.nero`.
- Build types: `debug`, `release`, `stageNet` (debuggable, stagenet suffix).
- ABI splits: `arm64-v8a`, `armeabi-v7a`, plus a universal APK. `x86_64` is absent because
  there is no native build target for it.
- Release builds are deliberately unsigned in Gradle. The protected `sign-anon` and `sign-nero` jobs use independent keystores.
- Release minification is currently disabled (`isMinifyEnabled = false`). Enabling it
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
    A["Monero submodule\nofficial commit"] --> P["apply.sh +\npatch series"]
    P --> B["external-libs container"]
    D["Pinned dependency\nsources + hashes"] --> B
    B --> C["external-libs/<abi>/\nlibwallet_api.a and deps"]
    C --> E["app CMake / JNI adapter"]
    E --> F["libanonero.so"]
    F --> G["APK splits"]
```

Intended CI flow (see `external-libs/AGENTS.md`):

1. `make -C external-libs patches` applies the pinned patch series and initializes nested
   submodules.
2. `make -C external-libs android NPROC=4` builds arm64-v8a and armeabi-v7a in the pinned
   container.
3. The `native` job stages `external-libs/<abi>/`, `include/`, and `VERSION` as an artifact.
4. The Android jobs copy that artifact into `external-libs/` and build the APKs.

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
revision. The separate Dependency Review workflow is also owner-gated and manual-only;
it compares dependency snapshots between owner-supplied base and head refs with
vulnerability checks enabled, no license policy, and no pull-request write permission.
See [`docs/github-security.md`](github-security.md) for the GitHub security configuration
and administrative procedures.

| Job | Purpose |
| --- | --- |
| `authorize` | Owner gate; every other job needs it |
| `unit` | `:app:testAnonDebugUnitTest` and `:app:testNeroDebugUnitTest` |
| `lint` | Android Lint for both flavors; uploads HTML/XML reports |
| `assemble` | Links `libanonero.so` and checks the API 29 floor without an emulator |
| `jni-contract` | `python3 scripts/check-jni-contract.py` (source symbols, JNI types, constructors and callbacks) |
| `i18n` | `python3 scripts/check-i18n.py` (parity, placeholders, unresolved resources, hardcoded text) |
| `native-language-policy` | Rejects project-owned Java sources |
| `native` | Verifies the Monero submodule/patch series, then builds the pinned archives |
| `instrumented` | API 35 emulator tests after `native` |

The instrumented job builds both flavors before starting the emulator.
It disables ABI splits for installation, checks the API floor and native
library, and uses software emulation when KVM is unavailable. Require
healthy guest services, successful exit codes, and nonempty test reports
for both flavors. See [CI troubleshooting](ci/README.md) for retry criteria.

Manual test run, from the GitHub Actions UI or CLI:

```sh
gh workflow run test.yml --ref main \
  -f run_instrumented=true
```

Select the branch or tag to test with `--ref`; the workflow executes that dispatched
commit and accepts no separate checkout ref input. Every job that invokes Gradle verifies
that `gradle/wrapper/gradle-wrapper.jar` is present before invoking Gradle.

Manual dependency review for proposed changes:

```sh
gh workflow run dependency-review.yml --ref main \
  -f base=main \
  -f head=refs/pull/123/head
```

## 5. GitHub Actions: release pipeline

`.github/workflows/release.yml` is manual-dispatch only. Check the workflow's
allowed branch and tag before dispatch. The protected tag, reviewed commit,
and dispatched SHA must match. Draft creation requires `publish=true` and
approval of the publication environment.

| Stage | What it does |
| --- | --- |
| `authorize` | Owner gate; every other job needs it |
| `test` | Aggregates the embedded Tests jobs for the dispatched SHA |
| `build` | Verifies version/tag, enforces Kotlin/C++ policy, installs native archives, builds unsigned release APKs, verifies package ID, version, minSdk, ABI splits, non-debuggability, and six artifacts |
| `sign-anon`, `sign-nero` | Use separate protected environments, validate alignment, sign with v2/v3 and verify the package and pinned certificate |
| `prepare` | Checks both identities, verifies the artifact inventory and consolidates the APKs and `SHA256SUMS` |
| `publish` | Runs only when `publish == true`; re-checks the tag/commit, verifies checksums, and stages a new draft for review |

After authorization, use the reviewed branch and existing tag for a
signing run. Set `branch` and `tag` to their exact names first.

```sh
gh workflow run release.yml --ref "${branch:?}" \
  -f tag="${tag:?}" -f publish=false -f run_instrumented=true
```

For an approved draft, use `publish=true` instead. This starts a full
build. The legacy input name is retained for dispatch compatibility.
Every dispatch produces a new inventory. Use only the successful run that
created the draft for the final review.

Release invariants:

- The `tag` input is required; removing only the leading v must yield `versionName`, and it must point at the
  checked-out commit.
- Six versioned APKs, with arm64-v8a, armeabi-v7a and universal builds per app.
  `anon-release.apk` and `nero-release.apk` are byte-identical copies of the universal APKs.
- Application IDs must be `dev.uhden.anon` / `dev.uhden.nero`.
- `minSdk` must be 29; release APKs must not be debuggable.
- Only arm64-v8a and armeabi-v7a are accepted; every APK contains
  `lib/<abi>/libanonero.so`.
- `android-anon-release` holds `ANON_KEYSTORE_BASE64`, `ANON_KEYSTORE_PASSWORD`
  and public variable `ANON_CERT_SHA256`. `android-nero-release` holds the
  corresponding `NERO_*` values. The aliases default to `anon` and `nero`.
- The build checks 16 KiB ELF LOAD alignment of packaged arm64-v8a libraries,
  and signing checks ZIP alignment before and after signing.
- The publish job refuses to overwrite an existing release’s assets.
- Gradle caches are disabled in the publishing workflow to avoid cache poisoning before
  signing.

Follow the [environment review procedure](github-security.md) for a
dedicated release branch. Review the [release notes](../.github/release-notes.md)
against the tagged source. The publish job checks all nine draft assets,
including the checksum file, and stops. Record the draft ID, run, producer
attempts and commit. Download the private draft for independent review.
Compare each digest with the job summary, verify every signature and manifest,
and confirm the notes and protected tag still match the approved source.
Request explicit authorization for that draft ID before making it public
through GitHub Releases. Recheck all assets and the tag immediately afterward.
Never repeat the build to promote an approved draft.

For stable 2.0.0, require a separately reviewed change to the beta-only
branch, version, tag, title and pre-release guards after candidate validation.
Use branch `2.0.0`, tag `v2.0.0`, title `ANONERO 2.0.0` and the
[stable notes draft](../.github/release-notes-2.0.0.md). Confirm the next
version code exceeds every distributed build. Clear pre-release and set
Latest on final approval. Preserve every previous release.
See [Android signing](android-release-signing.md) for custody and recovery.

## 6. Build from source as a contributor

In a fresh checkout with recursive submodules, use a container engine
configured for your account. From the repository root, for example with Podman, run

```sh
make -C external-libs patches
make -C external-libs android CONTAINER=podman
```

Open the root project in Android Studio and choose the `anonDebug` or
`neroDebug` variant. Use disposable wallet data. The `linux` target builds
a desktop library and is separate from Android packaging. Automated agents
must leave builds to authorized CI runs.

## 7. Reproducibility and supply chain

- Keep Gradle wrapper distribution URL and SHA-256 together.
- Keep every native dependency version next to its verified hash.
- Keep GitHub Actions pinned to full commit SHAs.
- Keep the release environment isolated and the publishing cache disabled.
- Do not commit keystores, APKs, native archives, logs, or generated caches.
- A Gradle dependency lockfile or verification metadata is not checked in; adding one
  requires a Gradle resolution step in CI, not a local build.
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
| Localization check fails | Missing locale key or hardcoded text | `python3 scripts/check-i18n.py` |
| Workflow YAML invalid | Syntax/permissions/action pin error | Parse the YAML statically; do not run `act` |

## 9. Maintain the embedded release suite

After editing shared Tests jobs, regenerate only the marked block with
`python3 scripts/sync-release-test-jobs.py --write` and verify with `--check` plus actionlint.
Release test checkouts use the immutable dispatched SHA and caches are disabled.
Its aggregate requires all mandatory checks and the native artifact from that run; the
existing publication condition still requires instrumentation. No workflow run is
implicitly authorized by preparing these files.

The native job generates NATIVE-MANIFEST.txt outside the artifact tree. The first three lines identify the application and Monero inputs. The remaining records cover the patches and staged files. CI checks these against the workspace before including the manifest in the artifact. This checks consistency, not publisher identity.

## Candidate verification

The current release gate targets `v2.0.0-beta.3` on `2.0.0-beta` with code 7.
A matching tag requires separate owner approval. Do not reuse the published
beta.2 tag. Artifact names carry the full version, for example
`ANON-2.0.0-beta.3-universal.apk` and `NERO-2.0.0-beta.3-arm64-v8a.apk`.
For a future approved stable version the same pattern yields
`ANON-2.0.0-universal.apk` and `NERO-2.0.0-universal.apk`.

Each download uses the producing job's attempt within the same run and
rejects digest mismatches. Inspect both signing summaries and compare
SHA-256 inventories. Check shared library ELF type before and after signing.
See [partial reruns](ci/README.md#missing-apks-after-a-partial-rerun).
