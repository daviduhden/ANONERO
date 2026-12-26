# Build and release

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
revision. Shared shell logic lives in `.github/scripts/`: Gradle wrapper and
Kotlin/C++ policy checks, Android SDK/NDK installation, runner disk cleanup,
debug APK verification, lint XML summaries, native archive verification, and the
bounded Gradle/emulator wrappers. Java setup enforces `verify-signature: true`;
lint keeps its dependency cache read-only because it can run after a failed JVM job.
Mixed-flavor artifacts include `anon-nero` in their upload names. The separate
Dependency Review workflow is also owner-gated and manual-only; it compares
dependency snapshots between owner-supplied base and head refs with vulnerability
checks enabled, no license policy, and no pull-request write permission.
See [`docs/github-security.md`](github-security.md) for the GitHub security
configuration and administrative procedures.

| Job | Purpose |
| --- | --- |
| `authorize` | Owner gate; every other job needs it |
| `unit` | `:app:testAnonDebugUnitTest` and `:app:testNeroDebugUnitTest` |
| `lint` | Android Lint for both flavors; uploads HTML/XML reports |
| `assemble` | Links `libanonero.so` and checks the API 29 floor without an emulator |
| `jni-contract` | `scripts/check-jni-contract.py`, `check-native-diagnostics.py`, `check-anonymity-boundaries.py`, `check-kotlin-cancellation.py`, `sync-release-test-jobs.py --check`, and the `scripts/tests` regression suite |
| `i18n` | `python3 scripts/check-i18n.py` (locale parity, plural quantities, placeholders/formats, untranslated values, duplicate keys, raw/edge whitespace, unresolved R/@ references, hardcoded Kotlin/XML text across main and flavor resources) |
| `native-language-policy` | Rejects project-owned Java sources |
| `native` | Verifies the Monero submodule/patch series, then builds the pinned archives |
| `instrumented` | API 35 emulator tests after `native` and `assemble` |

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

Use `main` for development, validation and releases. Dispatch Tests from
that branch and record the actual commit. The workflow accepts no separate
checkout ref input. Every job that invokes Gradle verifies that
`gradle/wrapper/gradle-wrapper.jar` is present before invoking Gradle.

Manual dependency review for proposed changes:

```sh
gh workflow run dependency-review.yml --ref main \
  -f base=main \
  -f head=refs/pull/123/head
```

## 5. GitHub Actions: release pipeline

Dispatch [Release](../.github/workflows/release.yml) manually from `main`,
the only development and release branch. Use an immutable, protected, annotated
tag in the form `v<SemVer>`. For version 2.4.0 the existing tag must be `v2.4.0`, with
Android `versionName` set to `2.4.0` and `versionCode` set to 12. Tag creation
and publication require explicit owner authorization. The reviewed commit,
dispatched SHA, checkout and tag must agree. Check the [environment
policies](github-security.md) before dispatch.

| Stage | What it does |
| --- | --- |
| `authorize` | Owner gate; every other job needs it |
| `test` | Aggregates the embedded Tests jobs for the dispatched SHA |
| `build` | Verifies version/tag, enforces Kotlin/C++ policy, installs native archives, builds unsigned release APKs, verifies package ID, version, minSdk, ABI splits, non-debuggability, and six artifacts |
| `sign-anon`, `sign-nero` | Use separate protected environments, validate alignment, sign with v2/v3 and verify the package and pinned certificate |
| `prepare` | Checks both identities, verifies the artifact inventory and consolidates the APKs and `SHA256SUMS` |
| `publish` | Runs only when `publish == true`; re-checks the tag/commit, verifies checksums, and stages a new draft for review |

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

1. Confirm the [release checklist](../TODO.md), including physical device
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
   check succeeds. An operator acting under that authorization can proceed
   autonomously. Permission to run the workflow or stage a draft alone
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
| Localization check fails | Missing locale key/plural, placeholder/format mismatch, untranslated copy, unresolved resource or hardcoded UI text | `python3 scripts/check-i18n.py` |
| Workflow YAML invalid | Syntax/permissions/action pin error | Parse the YAML statically; do not run `act` |

## 9. Maintain the embedded release suite

After editing shared Tests jobs, regenerate only the marked block with
`python3 scripts/sync-release-test-jobs.py --write` and verify with `--check` plus actionlint.
Release test checkouts use the immutable dispatched SHA and caches are disabled.
Its aggregate requires all mandatory checks and the native artifact from that run; the
existing publication condition still requires instrumentation. No workflow run is
implicitly authorized by preparing these files.

The native job generates NATIVE-MANIFEST.txt outside the artifact tree. The first three lines identify the application and Monero inputs; consumers verify `source_sha` and `monero_sha` against the checkout and verify the checkable patch/file inventory. `monero_describe` is informational metadata. This checks consistency within the run, not publisher identity.

## Candidate verification

The release gate requires tag `v2.4.0` on the dispatched `main` commit
with version code 12. A matching tag requires owner approval. Examples include
`ANON-2.4.0.apk`, `NERO-2.4.0.apk`, `ANON-2.4.0-universal.apk` and
`NERO-2.4.0-universal.apk`.

Each download uses the producing job's attempt within the same run and
rejects digest mismatches. Inspect both signing summaries and compare
SHA-256 inventories. Check shared library ELF type before and after signing.
See [partial reruns](ci/README.md#missing-apks-after-a-partial-rerun).

## Native LWS verification

Use the [paired upgrade procedure](architecture/dependencies.md#paired-monero-and-lws-update).
The container checks the codeload digest before extracting the wire subtree
and applies the diagnostic patch separately. The Linux native image builds
the isolated codec contract. The manual Tests and Release workflows run it
without networking, then inspect libwallet.a for both Android targets. The
manifest includes the native build script, adapter, fixture and patches.
The NDK inspects the dynamic dependencies and exported JNI symbols of debug
and unsigned release APKs. Keep the existing signing, ABI and 16 KiB checks.

Before distributing either product, require both ARM builds and an actual
v1.0.6 server with disposable accounts. Exercise pending creation, rescan
approval, empty and multi-account histories, freeze and thaw, NERO unknown
images and reimport, four priority fees, decoy shortages, rejected submission
and interrupted submission. Include malformed, truncated and oversized replies.
Test lock, suspension, server edits, reopen, profile changes and route loss
during each phase. Record redacted evidence separately per flavor and ABI.
A Linux codec result cannot establish Android routing or native lifetime safety.
