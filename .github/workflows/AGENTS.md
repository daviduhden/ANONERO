# GitHub Actions — Agent Instructions

These instructions apply to `.github/workflows/`. The root `AGENTS.md` remains
authoritative for anonymity, privacy, security, language, build, and Git policy.

## 1. Workflows

- `test.yml` — manually dispatched test suite; source of the generated release test jobs.
  There is no `push` or `pull_request` trigger. The only dispatch input is
  `run_instrumented`; every job checks out the dispatched `${{ github.sha }}` directly,
  with no revision-redirect input and no authorization-job commit output. Jobs:
  - `authorize`: owner gate; every other job needs it.
  - `unit`: require JVM results for both flavors in debug, stageNet and release.
  - `lint`: verify all six XML reports and upload HTML/XML reports.
  - `jni-contract`: JNI/source contracts, native diagnostic policy, anonymity boundaries,
    Kotlin cancellation imports, shared-job synchronization, and the Python static-checker
    regression suite (`scripts/tests`).
  - `i18n`: `scripts/check-i18n.py`.
  - `native-language-policy`: rejects project-owned Java sources.
  - `native`: builds the pinned native Monero and dependency archives for the JNI
    adapter after verifying the submodule and patch series are present.
  - `assemble`: verify unsplit debug APKs and the API 29 floor even when
    instrumented tests are skipped. Restore ABI splits for stageNet and unsigned
    release. Check both ARM outputs and the universal APK per variant on the
    runner. Keep uploads scoped to debug and protected release inputs separate.
  - `instrumented`: API 35 emulator tests after `native` and `assemble`.
- `release.yml` — manual `workflow_dispatch` only. Inputs:
  - `tag`: existing `v2.4.0` tag to build; required.
  - `publish`: stage a private draft for owner review; default `false`.
  - `run_instrumented`: enable the embedded API 35 emulator tests in this release
    run; default `true`.
  Jobs:
  - `authorize`: owner gate; every other job needs it.
  - required suite: embeds the eight Tests jobs using the immutable dispatched commit;
    `test` aggregates all results and the same-run native artifact before build.
  - `build`: verifies version/tag, enforces the Kotlin/C++ policy, installs native
    archives, builds unsigned release APKs, verifies package ID, version, minSdk,
    ABI splits, debuggability, and artifact count.
  - `sign-anon` and `sign-nero`: require successful instrumentation. Independent
    environments approve and sign only their own three unsigned APKs, then create
    the byte-identical release and version aliases. Each signs with v2/v3 after
    the ZIP and unsigned-input checks, verifies the pinned certificate and package,
    and uploads checksums.
  - `prepare`: verifies distinct signer certificates and public keys, all checksums,
    and both release and version universal alias filenames before staging release assets.
  - `publish`: only when `publish == true`; re-checks the tag, verifies checksums, and
    stops at a verified draft. Final publication requires a separate explicit owner
    authorization, which may be granted in advance only for that verified draft.

- `dependency-review.yml` — manually dispatched, owner-gated dependency review for
  owner-supplied `base` and `head` refs. It uses the pinned
  `actions/dependency-review-action` with vulnerability review enabled, license checks
  disabled, no PR comment permission, `contents: read`, and no cache or secrets. It is
  the manual-only alternative to a `pull_request` workflow; see
  `docs/development/github-security.md`.
- `agent-knowledge-validation.yml` — manually dispatched Python validator and CI-only
  regression module. `authorize` gates the validation job, which has explicit
  `contents: read`. Full history is fetched at the dispatched SHA; optional `base`
  compares its merge base against that SHA. Worktree validation always runs; without
  `base`, synchronization of committed project changes is not assessed. No Android
  build, cache, secrets or artifact upload is used.

## 2. Manual-only and owner authorization

- No workflow may have `push`, `pull_request`, `pull_request_target`, `schedule`,
  `release`, `workflow_run`, `repository_dispatch`, or any other automatic trigger.
- All workflows accept only `workflow_dispatch`; no callable entry point is allowed.
  Release embeds synchronized test jobs and runs the full suite in its own manual run.
  `scripts/sync-release-test-jobs.py --check` rejects drift; `--write` regenerates only
  the marked release job block. Every shared job retains its owner dependency; the
  aggregate rejects missing/failed/cancelled required checks and unapproved skips.
- `workflow_dispatch` is not owner-only by itself: collaborators with write access can
  dispatch workflows. Every workflow therefore has an `authorize` job:
  `github.actor == github.repository_owner && github.triggering_actor == github.repository_owner`.
  Every other job has `needs: authorize` (or includes it), so a non-owner run has no
  runnable jobs.
- Repository settings remain part of the boundary. Recommend:
  - only the owner has write/admin access;
  - rulesets protecting `main` from deletion and force pushes and protecting `v*` tags;
    require review for `.github/workflows/` only when a second reviewer is available,
    because a sole maintainer must not be locked out of maintenance and required status
    checks do not fit the manual-only workflow policy;
  - two app-specific signing environments and the publication-only `release`
    environment, each restricted to `main` with required reviewers;
  - Actions allowed actions restricted to the pinned set, with SHA pinning required.
  See `docs/development/github-security.md` for the inspected state and exact administrative commands.
- Accept the `V3.0 Signer:` and `Signer #1` labels in apksigner output.
  Require one signer, v2 and v3 enabled, v1 and v4 disabled, one pinned
  certificate digest, and one consistent public key digest per APK. Reject
  missing, duplicate or ambiguous values and duplicate ZIP entries.
- Preserve `/usr/local/lib/android` when freeing disk space in Android jobs.
  Removing it prevents the runner from setting up the SDK under `/usr/local/lib`.
  Reject pre-task Maven Central throttles in the shared Gradle wrapper, but
  never retry once a task or test has started.
- Dispatch from `main` with the exact tag `v2.4.0`. Verify explicit
  protection for that tag and keep the three main-only environment policies.
  Stage a draft with pre-release disabled. Require separate explicit publication
  authorization, which may be granted in advance only for the verified draft.
- The gate compares the actor with `github.repository_owner`. A transfer to an
  organization changes that value, so no user actor would match; revisit the gate before
  transferring the repository. Failing closed is intentional.

## 3. Non-negotiable rules

- Default permissions are `contents: read`. Only the `publish` job gets
  `contents: write`; signing jobs have no token permissions and `publish` alone uses the
  publication-only `release` environment.
- Pin every `uses:` action to a full commit SHA with the version in a comment.
  Do not use mutable tags.
- Never use `pull_request_target` with repository secrets or untrusted code.
- Never expose signing secrets to a job that runs PR code. Signing material is read
  only in the matching signing step. Signing jobs never check out or run project
  code, and download only the app-specific unsigned APK artifact.
- Do not add caches to the publishing workflow. Its comment explains the cache
  poisoning risk; keep `cache-disabled: true`.
- Do not weaken or skip the `native-language-policy` job. Kotlin/Compose and C++/JNI
  are the permanent architecture; do not add another native runtime or FFI layer.
- Do not add a revision-redirect input or pass a `workflow_dispatch` ref through a needs
  output into cache-capable jobs. Every shared test checkout uses `${{ github.sha }}`;
  only the default branch testing its dispatched commit may write the shared Gradle
  dependency cache. This removes the CodeQL actions cache-poisoning finding at its source
  instead of dismissing the alert.
- Keep `dependency-review.yml` manual-only and owner-gated. Do not enable license checks
  without an owner-defined license policy and do not grant `pull-requests: write`.
- Keep the GitHub-managed CodeQL default setup as the active CodeQL mechanism unless an
  explicit owner decision replaces it. Do not add a `codeql.yml` advanced workflow while
  default setup is configured, and do not add automatic `push`, `pull_request`, or
  `schedule` triggers to repository workflows.
- Do not change remote GitHub security settings, rulesets, branch protection, Dependabot
  features, CodeQL languages, secret-scanning options, or Actions permissions without
  explicit owner authorization. Record approved changes in `docs/development/github-security.md`.
- Never dismiss Dependabot, code-scanning, or secret-scanning alerts as a workaround.
  Fix the source or document the technical blocker in `docs/development/github-security.md`.
- Do not add a debug signing fallback to release builds.
- Do not remove artifact verification, checksum verification, or signature
  verification.
- Staging requires `publish == true`, instrumentation, a valid `tag` input, and successful preparation.
  With `publish=false`, expect signed artifacts only after successful
  instrumentation, signing and upload. Skipping instrumentation skips signing.
- Do not overwrite an existing release's assets. The current workflow refuses this.
- Do not add a step that uploads source, artifacts, logs, environment data, or build
  metadata to an external service. CI must not introduce telemetry or a new identifier.
- Do not publish artifacts containing wallet data, node addresses, user identifiers, or
  secrets. Review new artifact paths and log output for linkability.
- Keep timeouts and concurrency groups. A release must not be cancelled mid-upload.
- Keep `fetch-depth: 0` where tag/commit verification depends on it.
- Keep `persist-credentials: false` on checkouts unless a job genuinely needs Git
  push credentials, which none currently do.

## 4. Release invariants

- `versionName` and `versionCode` are read from `app/build.gradle.kts`.
- Require the complete version, 2.4.0, code 12, and the
  same SHA for the tag, dispatch, native manifest and publishing checkout.
  Check signed ELF architectures and compare the uploaded draft digests
  before authorized publication. Never reuse an existing release.
- Check every native download against the checkout and Monero gitlink.
  Recompute patch and file digests before copying any library. Require
  artifact digest verification even during partial reruns.
- Expected artifacts: three APKs per flavor (`arm64-v8a`, `armeabi-v7a`, universal)
  for `anon` and `nero`. The release alias (`anon-release.apk`/`nero-release.apk`)
  and version alias (`ANON-2.4.0.apk`/`NERO-2.4.0.apk`) bring the signed file count to ten.
- Expected application IDs: `dev.uhden.anon` and `dev.uhden.nero`.
- `minSdk` must be 29. Release APKs must not be debuggable.
- Only `arm64-v8a` and `armeabi-v7a` native libraries are accepted.
- Every release APK contains `lib/<abi>/libanonero.so`. Packaged arm64-v8a
  shared libraries must have 16 KiB compatible ELF LOAD segments.
- `SHA256SUMS` covers all ten signed APK files and is verified before publishing.
- The signing keystore is decoded to `$RUNNER_TEMP`, has restrictive permissions,
  and is removed by a trap. Do not print or upload it.
- Each `android-<flavor>-release` environment stores its own keystore and password
  secrets and normalized public certificate hash. Missing or mismatched values fail
  signing. See [custody and registration](../../docs/android-release-signing.md).

## 5. Changing a workflow

1. Read the entire affected job and its inputs/outputs.
2. Identify the trust boundary: PR code, third-party action, artifact, cache, secret,
   or release asset.
3. Check permissions, triggers, environment, action pins, and artifact paths.
4. Preserve fail-closed behavior. New steps must fail the job, not warn.
5. Do not introduce a new secret unless it is documented and scoped to the matching protected environment.
6. Do not add a new artifact that contains wallet data, logs, keys, or native debug
   symbols not intended for publication.
7. Update this file and the `github-actions` skill if the workflow contract changes.
8. Expect validation only through a manual dispatch by the repository owner. Do not run
   workflows or project builds locally.

## 6. Static checks

Allowed:

```sh
python3 - <<'PY'
import pathlib, yaml
for p in pathlib.Path('.github/workflows').glob('*.yml'):
    yaml.safe_load(p.read_text())
PY
grep -n "uses:" .github/workflows/*.yml
grep -n "permissions:" .github/workflows/*.yml
grep -n "pull_request_target\|secrets\." .github/workflows/*.yml
grep -nE '^  (push|pull_request|pull_request_target|schedule|release|workflow_run|repository_dispatch):' .github/workflows/*.yml
actionlint .github/workflows/*.yml
zizmor --format plain .github/workflows
yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml
python3 scripts/sync-release-test-jobs.py --check
python3 scripts/validate-agent-knowledge.py --scope worktree
git diff --check
```

If PyYAML is unavailable, parse structurally by reading and use a minimal YAML
sanity check; do not install packages.

The generated release suite disables Gradle caches, binds every test checkout to
`${{ github.sha }}` and preserves the same-run native artifact contract.
Run `zizmor --offline` as a static check. A clean scan is a static result only and
does not establish workflow runtime safety.

Never execute `act`, Gradle, emulators or Docker builds locally.
Only the main agent may dispatch a remote run with `gh workflow run`
after explicit authorization for that operation in the current task.
Inspecting logs or watching a run does not grant permission to retry it.

## 7. Checklist

- [ ] Least-privilege permissions preserved.
- [ ] All actions pinned by SHA.
- [ ] No automatic triggers (`push`, `pull_request`, `schedule`, tags, etc.).
- [ ] `workflow_dispatch` is the only entry point in all workflows; shared jobs and
      aggregate remain synchronized and fail closed.
- [ ] Every job needs the `authorize` owner gate.
- [ ] Test jobs check out only `${{ github.sha }}`; no dispatch input redirects a
      cache-capable job to another revision.
- [ ] Manual dependency review remains vulnerability-only with read-only permissions.
- [ ] No advanced CodeQL workflow duplicates the active default setup.
- [ ] No secret reachable from untrusted PR code.
- [ ] No cache in publishing.
- [ ] Test gates still required before build/sign/publish.
- [ ] Six versioned APKs and four byte-identical release/version aliases, expected IDs/versions/minSdk/ABIs, non-debuggable.
- [ ] Checksums and signatures verified before publication.
- [ ] Kotlin/C++ policy intact.
- [ ] Artifacts do not contain secrets or unintended wallet data.
- [ ] Security policy, issue-template contact link, Dependabot configuration, and
      `docs/development/github-security.md` remain consistent with the workflows.
- [ ] No Dependabot, code-scanning, or secret-scanning alert is dismissed to hide a
      failure; remote changes are authorized and documented.
- [ ] Documentation updated; success is not claimed without a manual run by the owner.

Do not run the `scripts/tests` Python static-checker regression suite locally; it executes
in the JNI job. The synchronizer validates the exact owner `if` condition, the pre-suite job allowlist,
signing secret scoping, signed release jobs, and active non-comment tag gates.
Keep the explicit `ANDROID_I_WANT_MY_TCG=yes` environment opt-in scoped to the
instrumented runner action so its software mode can start when KVM is unavailable.
Regenerate the shared release job and keep boot and test-result gates intact.
On ephemeral GitHub-hosted Linux jobs, check whether `/dev/kvm` is a character
device and grant the job user read/write permission if needed. Preserve bounded
software emulation when the device is absent. Missing reports, a failed flavor,
or a guest service failure still fail instrumentation. Retry only a documented,
explicit attach failure with healthy guest services. Keep both flavor exit results.
Keep the guest's default animation settings (`disable-animations: false`); optional
settings writes fail on this image, so keep guest defaults and retain all readiness,
instrumentation, report and nonzero-test gates.

The optional Docker cache prune in `free-runner-disk.sh` may warn and continue when
Docker is unavailable; disk exhaustion still fails later workload steps.
Reuse the checked-in workflow helpers instead of duplicating shell blocks:
`check-gradle-wrapper.sh`, `install-android-sdk.sh`, `free-runner-disk.sh`,
`verify-debug-apks.sh`, `lint-summary.py`, `check-kotlin-cpp-policy.sh`,
`install-native-archives.sh`, `run-gradle-ci.sh`, and `run-instrumented.sh`.
Every step that invokes `.github/scripts/*` must run after `actions/checkout`;
signing jobs are the deliberate exception because they do not check out source
and install pinned tools directly. Android jobs that invoke disk cleanup must
call `free-runner-disk.sh --keep-android`. Keep `verify-signature: true` on every
`actions/setup-java` step. Lint may run after a failed JVM job, so its setup-java
cache stays read-only. Debug APK uploads require successful verification and
`if-no-files-found: error`; mixed-flavor artifact names include `anon-nero`.

CI Gradle steps before emulator startup may use `.github/scripts/run-gradle-ci.sh`
to retry once after Maven Central returns HTTP 429 during pre-task configuration
resolution. Reject compilation, script, task, multiple-failure, and mixed-error
logs. Keep the original output and return the final invocation's failure status.
Never retry through this wrapper once Gradle has started tasks. Connected
instrumentation has its own device-health and attach retry rules. The wrapper
regression uses a stub and runs in the shared CI Python suite.

Only a successful Tests job on the default branch at the dispatched revision
may save the shared Gradle dependency cache. Preserve wrapper verification and
keep Release independent of Tests caches. Inspect post-job cache creation on
failed runs when an exact cache hit still needs a root classpath download.

For each unsplit Debug APK, verify the packaged adapter for both supported
ABIs. Test its ELF class and machine as well as the entry name. A successful
ARM archive build alone cannot establish what was copied into the APK.

Build Tools 37 `aapt2 dump badging` omits the instrumentation element, so
AndroidTest pairing checks must read `targetPackage` from
`aapt2 dump xmltree --file AndroidManifest.xml`. Keep AndroidTest method names
free of spaces and backticked descriptive names because D8 rejects them before
DEX version 040; use camelCase identifiers in `app/src/androidTest` while JVM
unit tests may retain backticked names.

Run the common instrumentation report check at both verdict points. Archive the original XML and per-case logcat before a permitted attach retry. Report acceptance alone does not establish sanitizer coverage.

Keep lint eligible after an authorized JVM job fails. Waiting for a successful
job's cache save on cold runners must preserve independent diagnostics.

Stage the native manifest outside native-out, verify all checksum records after the three provenance lines, then move it into the upload tree. Never include the manifest in its own checksum inventory; a summary SHA-256 digest of the finalized manifest may be printed to the step summary.

## APK evidence across attempts

Keep upload names unique by run and attempt. On a partial rerun, derive every
APK download from the current run ID and the successful producer's
`producer_attempt` output. Reject digest mismatches. Never search for the
latest artifact or infer the producer from the consumer's attempt number.
Before signing, reject duplicate ZIP names and require little-endian ET_DYN
headers for packaged native libraries. Repeat the ELF type check with the
architecture checks after signing. The job summary may contain public APK
hashes and counts from validated reports only.

Check the environment certificate fingerprint against the reviewed workflow
pin before using any signing secret. Compare both app pins with the signing
guide and previous releases. Never update them solely from a failing run.

## Version selection

Develop and release exclusively from `main`. Use protected annotated
`v<SemVer>` tags. The current release workflow is intentionally pinned to
`v2.4.0` and version code 12 and rejects prerelease publication until the
version gate is updated. Never create a version branch. Fail the owner job for
an incorrect ref or tag instead of silently skipping every job. Verify the tag object type and dereferenced commit
in both checkouts. Require target SDK 37 and the expected ARM ELF class,
machine and JNI library set before and after signing. The workflow stops
at a verified draft. Publication via gh requires explicit authorization
and successful distribution checks, even when authorized in advance.

### Wallet native inputs and exports

Check the Monero gitlink and checkout against the same reviewed commit. Match
the monero-lws commit and archive SHA-256 in the native build script before
building. Require the upstream JSON reader definition in both ARM wallet
archives. Keep the existing three-line native manifest header and bind all
scripts to the dispatched source SHA. Before uploading debug APKs or staging
unsigned release APKs, compare the wallet JNI exports with the adapter and
reject new dynamic dependencies pending review. Keep signing jobs isolated
from source and SDK scripts.

Keep the Linux LWS contract isolated with networking disabled. Match the
version catalog, archive SHA-256, adapter and fixture to the checked-out
source and mirror every inventory change in install-native-archives.sh.

Inspect both Kotlin compilation logs even if every JVM test passes. Check
unused expressions in preflight branches against the corresponding decision
tests. Preserve terminal error and exchange paths ahead of balance checks.
