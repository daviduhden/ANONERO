---
name: github-actions
description: "Use when creating, auditing, or modifying ANONERO GitHub Actions workflows, test and build gates, native artifact handling, APK signing, checksum verification, release publishing, Dependabot, CodeQL, secret scanning, issue templates, or repository security settings. Covers least privilege, pinned actions, and fail-closed release checks."
---

# GitHub Actions and release pipeline

## When to use

- Editing `.github/workflows/test.yml`, `release.yml`, `dependency-review.yml`, or
  `agent-knowledge-validation.yml`.
- Adding/removing a job, cache, artifact, permission, trigger, secret, or action.
- Editing `.github/SECURITY.md`, `.github/dependabot.yml`, `.github/ISSUE_TEMPLATE/`, or
  `docs/development/github-security.md`.
- Reviewing or recommending GitHub security settings (Private Vulnerability Reporting,
  Dependabot, dependency graph, CodeQL, secret scanning, Actions permissions, rulesets,
  branch protection, SBOM, attestations).
- Auditing build/test/signing/release behavior.
- Diagnosing a CI gate without running it locally.

## Read first

- `AGENTS.md`
- `.github/workflows/AGENTS.md`
- `docs/architecture/dependencies.md`
- `docs/development/github-security.md`
- `.github/SECURITY.md`
- `.github/dependabot.yml`
- `.github/ISSUE_TEMPLATE/config.yml`
- `.github/workflows/test.yml`
- `.github/workflows/release.yml`
- `.github/workflows/dependency-review.yml`
- `scripts/check-jni-contract.py`
- `scripts/check-i18n.py`
- `external-libs/Makefile`
- `app/build.gradle.kts`

## Dependency graph hygiene

- Root `buildscript` force rules only cover the root buildscript classpath;
  `plugins {}`/pluginManagement resolution can report AGP's older transitive Bouncy
  Castle version in the GitHub dependency graph even when the app runtime resolves the
  newer JAR. Declare AGP on the forced root `buildscript` classpath (with no root
  `plugins {}` AGP alias), apply it in the app with `apply(plugin = "com.android.application")`,
  and configure the extension via `configure<ApplicationExtension>`. Keep the
  settings buildscript and `beforeProject` forces as defense in depth. Configure the force
  on `buildscript { configurations.classpath { resolutionStrategy.force(...) } }`, and
  apply the same force across `allprojects { configurations.configureEach { ... } }` so AGP
  internal lint/model/tooling configurations cannot keep 1.80.2 in the graph. Declare
  dependency configurations with `add("implementation", ...)` when AGP is applied outside
  the `plugins {}` block.
  Verify the submitted snapshot has one reviewed Bouncy Castle set and no open
  high-severity alert before release.

## Invariants

- All workflows use only `workflow_dispatch`; callable and automatic triggers are
  forbidden. Release embeds the required Tests jobs at the immutable dispatched SHA and
  disabled Gradle caches, then aggregates all results and its same-run native artifact.
- Every repository workflow has an owner `authorize` job. Every other job needs it,
  including `dependency-review.yml`. Never add `pull_request`, `push`, `schedule`, or an
  automatic security workflow to bypass the manual-only policy.
- Tests checks out only `${{ github.sha }}`. Do not restore a dispatch ref input or a
  needs-output commit redirect into cache-capable jobs; that source caused the CodeQL
  actions cache-poisoning alerts. Cache writes remain limited to the default branch
  testing its dispatched commit via `cache-read-only`.
- Verify CodeQL default setup and its active languages using
  `docs/development/github-security.md`. Before retrying Java/Kotlin, compare the
  hosted extractor's supported range with the Kotlin compiler pin.
  Do not add `.github/workflows/codeql.yml` while default setup is configured
  or claim Java/Kotlin coverage without a successful analysis and readback.
- When changing Android variants, keep the root `testClasses` lifecycle task
  aligned with the Kotlin app and unit test compilers for both flavors.
  CodeQL autobuild invokes it after `clean`. Check the setup logs for Kotlin
  extraction separately from JVM test success.
- Dependency Review is manual-only: owner-supplied `base`/`head`, vulnerability check on,
  license check off (no project license policy), no `pull-requests: write`, no cache.
- Secret scanning and push protection are remote settings; keep credential paths in
  `.gitignore`/`external-libs/.dockerignore` and never add scanning exclusions that hide files. Do not
  add fake secret examples or commit real credentials.
- Remote repository settings (PVR, Dependabot, CodeQL languages, secret-scanning options,
  Actions permissions, rulesets, branch protection) are changed only with explicit owner
  authorization and documented in `docs/development/github-security.md`. Do not dismiss alerts to make
  checks pass.
- Dependabot version updates cover Gradle (`/`) and GitHub Actions (`/`); the Monero
  submodule, hash-pinned native downloads, and ARG-based Containerfile digest are manual
  pins that require native validation and are intentionally not automated.
- Every job depends on the `authorize` job, which requires
  `github.actor == github.repository_owner` and
  `github.triggering_actor == github.repository_owner`. A non-owner dispatch must have no
  runnable jobs. A repository transfer to an organization changes the owner value; revisit
  the gate before transferring, because it fails closed.
- Default `permissions: contents: read`. Only `publish` gets `contents: write`.
- Accept the `V3.0 Signer:` and `Signer #1` labels in apksigner output.
  Require one signer, v2 and v3 enabled, v1 and v4 disabled, one pinned
  certificate digest, and one consistent public key digest per APK. Reject
  missing, duplicate or ambiguous values and duplicate ZIP entries.
- Preserve `/usr/local/lib/android` when freeing disk space in Android jobs.
  Removing it prevents the runner from setting up the SDK under `/usr/local/lib`.
- The owner dispatches from `main` for 2.4.0. The tag must resolve to the dispatched SHA.
- Require the instrumented job before using either production signing key. An unsigned
  diagnostic run may omit instrumentation.
- Sign ANON in `android-anon-release` and NERO in `android-nero-release`. Each job
  downloads just its unsigned APKs, without checking out or executing project code.
  The separate `release` environment approves publication and carries no signing keys.
- Pin every `uses:` action to a full commit SHA with a version comment.
- No Gradle cache in the publishing workflow. Cache poisoning before signing is a
  release risk.
- `native-language-policy` must continue to enforce the Kotlin/C++ source layout.
- Required gates stay required: `authorize`, `unit`, `lint`, `jni-contract`, `i18n`,
  `native-language-policy`, `native`, `assemble`, `instrumented` (via `test.yml`), then
  build, app-specific signing, prepare, and optional publish.
- Release APKs must be unsigned when uploaded by `build`. No debug signing fallback.
- Verify before publish: six versioned APKs and four byte-identical release/version aliases, package IDs, versionName/versionCode, minSdk 29,
  non-debuggable, native ABI inventory, 16 KiB arm64 ELF and ZIP alignment, v2/v3
  signatures pinned to one distinct certificate and public key per app, and `SHA256SUMS`.
- The manual `tag` input must equal v followed by `versionName` and point at the built commit. Re-check
  in `publish`.
- Staging requires `publish == true` and successful preparation. With
  `publish=false`, signed artifacts are available only after successful
  instrumentation, signing and upload. Skipping instrumentation skips both
  signers.
- Do not overwrite existing release assets.
- Keep `persist-credentials: false`, timeouts, and concurrency groups unless a change
  is explicitly justified.
- Do not run workflows locally with `act` or build locally. Only the main
  agent may dispatch a remote workflow or modify remote configuration,
  with explicit permission for that operation in this task.

## Procedure

1. **Read the whole job.** Identify inputs, outputs, artifacts, secrets, environment,
   and downstream needs.
2. **Classify the trust boundary.** PR code, third-party action, downloaded artifact,
   cache, secret, or published asset.
3. **Check permissions, triggers, and the owner gate.** Only `workflow_dispatch` may remain; no callable entry point is allowed. Every job must need `authorize`; keep
   `contents: read` as the default. Never expose signing or publishing environments to an untrusted ref.
4. **Pin actions.** Use a full SHA and update the comment to the release version.
   For a setup action shared by Tests and Release, update both workflows and
   run `python3 scripts/sync-release-test-jobs.py --check`. Use `ubuntu-latest`
   for hosted Linux jobs, including the generated aggregate. Preserve the Java
   versions selected by each job and the cache policy of each workflow.
5. **Preserve fail-closed checks.** New steps should `exit 1` on a failed invariant,
   not warn.
6. **Check GitHub security integration.** Confirm `.github/SECURITY.md` is recognized
   by path, issue config points to Private Vulnerability Reporting without exposing
   public reporting, Dependabot manifests match real supported ecosystems, CodeQL default
   setup is not duplicated by an advanced workflow, and no workflow adds automatic
   triggers. Remote state verification is read-only unless the owner authorizes a change.
7. **Check artifact paths.** Native layout is `external-libs/<abi>/` plus the
   generated `include/` and `VERSION` entries under `external-libs/`; the workflow
   accepts either a `native-out/` wrapper or the flat layout.
8. **Check the release matrix.** Each flavor has three versioned APKs covering
   both ARM targets and the universal build. Only the release alias
   (`anon-release.apk`/`nero-release.apk`) and version alias
   (`ANON-<version>.apk`/`NERO-<version>.apk`) must match that flavor's
   universal APK byte for byte. Do not add an ABI without a native target.
9. **Update documentation.** If the contract changes, update
   `.github/workflows/AGENTS.md`, `docs/development/github-security.md`, and this skill.
10. **State evidence.** Only a real CI run can validate YAML, action behavior, and
    artifact contents. A local static parse is not a workflow run.

## Release procedure

Use this checklist to review the owner’s actions. Before any remote write,
dispatch, approval or publication, verify explicit authorization for that
specific operation. Delegated agents remain read-only for Git and CI.

1. Bump `versionName`/`versionCode` in `app/build.gradle.kts` as a coherent change.
2. Verify ruleset coverage before creating the exact `v2.4.0` tag at the approved commit.
3. Authorize the tag push separately; the tag is an input to the manual release workflow,
   not an automatic trigger.
4. Dispatch from `main` at the exact `2.4.0` commit. Leave `publish=false`
   for verification and set `publish=true` only when authorizing a private draft.
5. Confirm each signing environment has its own secrets and public pin. Verify the
   source before approving each deployment. A publish run also requires approval
   of the separate `release` environment and successful instrumentation.
6. Confirm all ten APK files and `SHA256SUMS` are present. Verify that
   each draft asset digest matches the local inventory on the publishing
   runner. A missing digest or an existing draft requires manual review.
   Keep all deployment policies restricted to main.
7. Confirm signatures against independently held pins. Verify the draft ID,
   tag SHA and asset inventory before a separately authorized publication. Do not rebuild, re-sign or upload.
8. If a release fails, fix forward with a new commit/tag. Do not mutate an existing
   release’s assets.

## Static checks

```sh
python3 - <<'PY'
import pathlib
try:
    import yaml
except ImportError:
    raise SystemExit("PyYAML unavailable; inspect manually")
for p in pathlib.Path('.github/workflows').glob('*.yml'):
    yaml.safe_load(p.read_text())
    print("ok", p)
PY
grep -n "uses:\|permissions:\|environment:\|secrets\.\|pull_request_target" .github/workflows/*.yml
grep -nE '^  (push|pull_request|pull_request_target|schedule|release|workflow_run|repository_dispatch):' .github/workflows/*.yml
grep -n "authorize\|github.repository_owner\|triggering_actor" .github/workflows/*.yml
actionlint .github/workflows/*.yml
yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml
zizmor --offline --format plain .github/workflows
python3 scripts/sync-release-test-jobs.py --check
python3 scripts/validate-agent-knowledge.py --scope worktree
for script in .github/scripts/*.sh; do bash -n "$script" || exit 1; done
git diff --check
```

Read-only remote inspection is allowed to verify state (never mutate settings without
explicit authorization):

```sh
gh api repos/daviduhden/ANONERO/code-scanning/default-setup
gh api repos/daviduhden/ANONERO/code-scanning/alerts?state=open
gh api repos/daviduhden/ANONERO/dependabot/alerts?state=open
gh api repos/daviduhden/ANONERO/secret-scanning/alerts?state=open
gh api repos/daviduhden/ANONERO/rulesets
gh api repos/daviduhden/ANONERO/actions/permissions
gh api repos/daviduhden/ANONERO/private-vulnerability-reporting
```

If PyYAML is unavailable, do not install it; inspect the YAML manually and say so.

### Instrumented packaging constraints

Build Tools 37 `aapt2 dump badging` no longer emits the `instrumentation` line.
Read the test APK's `targetPackage` from `dump xmltree --file AndroidManifest.xml`
and keep the shared `verify-debug-apks.sh` regression in `scripts/tests`.
D8 rejects spaces in method names before DEX version 040, so keep
`app/src/androidTest` test method names as camelCase identifiers rather than
backticked phrases. JVM unit tests are not dexed and may keep backticked names.

### Instrumented orchestration

`ReactiveCircus/android-emulator-runner` executes the `script` input line by line. Do not
put loops or backslash continuations there. Keep the logic in
`.github/scripts/run-instrumented.sh` and call it with `bash` on one line. The script must:

- wait for `sys.boot_completed` and for the `package` and `activity` services;
- rely on the workflow steps that build the app and AndroidTest APKs before the
  emulator starts, and keep the connected Gradle invocation at `--max-workers=2`
  so host-side dexing cannot starve the guest;
- capture crash/system/main/events logcat, guest memory, and disk on failure;
- retry only an explicitly reported attachment failure while the guest is healthy,
  preserving each flavor's Gradle exit status;
- leave the XML and `test-result-exit-code.txt` validation as the final authority.

The emulator action needs `ANDROID_I_WANT_MY_TCG=yes` when it selects
`-accel off`. Keep that opt-in on the runner step in Tests and synchronize Release.
Inspect device availability and current-user permissions separately on hosted Linux.
Prepare KVM access only for the job user when the device exists. If absent, the action
uses bounded software emulation. Its launch success does not prove boot or test success.
Use the per-flavor XML and exit-code records to check both outcomes.

Audit successful runs as well as failed runs. Record project diagnostics separately
from dependency and hosted-runner advisories, and use reported artifact counts with
their exact run and commit. A cancelled boot before the deadline cannot establish a
timeout.

When changing a compiler or API selector to resolve a warning, validate the
effective compiler and platform in the build before accepting artifacts. For
OpenSSL use its generated config and keep both API 29 Android targets.

## Completion criteria

- [ ] Least privilege, pinned actions, no PR secret exposure.
- [ ] `workflow_dispatch` only; no callable or automatic triggers.
- [ ] Every job depends on the owner `authorize` gate.
- [ ] Tests checks out only the dispatched `github.sha`; dependency review stays
      vulnerability-only and read-only.
- [ ] No cache in publishing.
- [ ] Security policy, issue config, Dependabot configuration, and
      `docs/development/github-security.md` are consistent; no active alert is dismissed.
- [ ] All required gates intact.
- [ ] All ten APK files and invariants verified before publish.
- [ ] No debug signing, no asset overwrite.
- [ ] Documentation updated with manual run commands.
- [ ] Success is not claimed without a manual owner run.

The `jni-contract` job also runs `scripts/check-native-diagnostics.py` to reject
project-owned native diagnostic payloads and unsafe exception disclosure. Keep this
static gate fail-closed; it does not establish native runtime logging behavior.

The same job runs `scripts/check-anonymity-boundaries.py` for selected Android logging,
LWS consumer, manifest and notification policies. This textual guard supplements tests.

Shared test jobs are owned by test.yml. After changing them, run the allowed static
`python3 scripts/sync-release-test-jobs.py --write`, then `--check` and actionlint.
Never hand-edit the generated release block independently. The generator and static
checker regression tests run in the JNI job; execute tests only in authorized CI.

## Workflow and artifact pitfalls

The manual agent-knowledge workflow runs Python regressions and worktree validation,
then validates committed changes when its optional `base` input is supplied. Keep
user inputs in quoted environment variables, full-history checkout at the dispatched
SHA, and the owner dependency. A clean checkout alone does not enforce AK001 against
previously committed changes; use `base` for that review.

Both signing jobs must depend directly on the instrumented job and require
its success, in addition to the owner and build jobs. The release suite source
validator checks those dependencies, the condition and the distinct environments.
Keep the corresponding regression cases in the manual workflow's Python suite.

Keep reusable shell logic in `.github/scripts/` rather than duplicating inline
workflow blocks: wrapper validation (`check-gradle-wrapper.sh`), pinned SDK
installation (`install-android-sdk.sh`), disk cleanup
(`free-runner-disk.sh --keep-android` for Android jobs), debug APK verification
(`verify-debug-apks.sh`), lint XML verification/summary (`lint-summary.py`),
Kotlin/C++ policy (`check-kotlin-cpp-policy.sh`), native archive verification
(`install-native-archives.sh`), bounded Gradle 429 retry (`run-gradle-ci.sh`),
and emulator orchestration (`run-instrumented.sh`). Workflow steps must check out
the repository before invoking any `.github/scripts/*` helper; signing jobs
intentionally skip checkout and install pinned tools directly. Every
`actions/setup-java` step must set `verify-signature: true`. Mixed-flavor artifacts include `anon-nero`
in their name; debug APK uploads require successful verification.
Lint may run after a failed JVM job, so keep its setup-java cache read-only.

CI Gradle steps before emulator startup may use `.github/scripts/run-gradle-ci.sh`
to retry once after Maven Central returns HTTP 429 during pre-task configuration
resolution (the root classpath or a project compile/lint classpath). Reject
compilation, script, task, multiple-failure, and mixed-error logs. Keep the
original output and return the final invocation's failure status. Never retry
through this wrapper once Gradle has started tasks. Connected instrumentation uses
the same bounded wrapper plus its own device-health and attach retry rules. The
wrapper regression uses a stub and runs in the shared CI Python suite.

Compare the cache key restored by each affected job with the job that first
saved it. An exact hit on an immutable cache created after a failed dependency
resolution can keep every later job dependent on the same remote download.
Tests uses the pinned setup-java success-only save for Gradle modules with
`cache-path: ~/.gradle/caches/modules-2` and disables the setup-gradle cache.
Only the default branch testing its dispatched commit may write. Release keeps
both setup actions free of Gradle dependency caches.

Use the same result checker inside and after the emulator. Inspect per-case logcat and suite output for sanitizer findings even on a zero exit. Preserve the first attempt before retry overwrites the report tree.

Match each JVM and lint verdict to its flavor and build type. Check debug,
stageNet and release independently. Keep the split override limited to
debug assembly and instrumentation. A pair of identical single-ABI APKs
cannot substitute for the universal output. Check ELF headers and exports
on the runner before accepting the split set.

Inspect the Gradle step that assembles androidTest APKs for Kotlin warnings too:
a deprecated test API only used by that source set can be absent from the lint,
main assembly, and JVM logs. Confirm each flavor's lint XML and instrumentation
results against the exact revision when updating the Compose BOM or test rule.

On a module-cache miss, compare the lint restore timestamp with the JVM job's
post-job save and distinguish wrapper hits from dependency hits. Keep the lint
verdict independent of JVM test success when ordering those jobs.

When an artifact includes multiple Gradle result trees, check XML and device exit status within each flavor output before aggregating totals.

Recheck the remote GitHub security baseline before making claims about enabled features.
Base CodeQL coverage statements on the languages returned by
`repos/<owner>/<repo>/code-scanning/default-setup`; do not claim Java/Kotlin coverage
while it is absent from the selected language list. Keep `SECURITY.md` remediation
language process-oriented rather than promising unverified service levels or rewards.
The shared test-suite synchronizer requires every shared checkout to use
`${{ github.sha }}`; release differs only by disabled Gradle caches and the aggregate
job, not by checkout refs.
Verify remote settings using `docs/development/github-security.md` before reporting coverage.
Preserve the initial lint failure evidence before a permitted failed-job
rerun; do not retry through `run-gradle-ci.sh` after Gradle tasks start or relax lint.
Do not claim remote activation of future files or administrative changes before
merge/owner action. Do not run `gh api` mutating commands or workflow dispatches without
explicit authorization.

When changing native provenance, keep the metadata-line count synchronized with the sha256sum input and preserve the negative self-inclusion regression.

## Partial release reruns and package validation

Trace each download to its direct producer through `needs`. Check the run ID,
producer attempt and digest policy separately for each flavor and for the
prepared release. A signing-only rerun can legitimately have an attempt number
different from the unsigned build. Keep the two signing environments isolated.
Run the CI-only packaging regressions through the existing manual Tests workflow
when authorized. They exercise the embedded unsigned and signed ELF checks
without signing keys. Review both YAML anchor consumers manually because
zizmor reports limited anchor support. A success summary covers only the
checks completed in that step. Verify the uploads and final inventory separately.

Verify the downloaded native inventory in every consumer before installation.
Compare the dispatched commit and gitlink, recompute the full file list and
patch hashes from disk, and reject extra or missing entries. For Gradle HTTP
429 failures preserve the first failure and allow only the bounded initial
configuration-resolution retry documented in the CI guide.

Review check-run annotations even when every job passes. Capture workflow
commands emitted by negative test fixtures and assert their exact cause.
Keep production checks and unexpected subprocess errors visible.

When lint reports newer Android UI artifacts, compare the AAR compile
SDK minor version, manifest floor and transitive Compose requirements
against the catalog and BOM before proposing pin updates.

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

For each version bump, update the owner gate, version and code checks,
draft metadata and release regressions together. Keep each release note
paragraph or list item on a single source line for GitHub rendering.

### Monero and LWS native checks

When updating the pins in the native build, update the exact commit and
checksum checks in Tests, then regenerate the Release suite. On each ARM ABI
use defined symbols from libwallet.a to confirm that the upstream wire reader
was compiled. An undefined reference alone cannot establish inclusion.
Run scripts/check-wallet-elf.py in the Android build jobs with the pinned
NDK to compare every packaged wallet JNI export and inspect DT_NEEDED.
Review any additional system library or change to static libc++ linkage
before changing the allowlist. Archive and ELF checks cannot establish that
a response reached the decoder or that traffic stayed on the approved route.
Require separate integration evidence for both.

In CI, run the Linux codec fixture with networking disabled. Include every LWS
input and build.sh in the native manifest and the consumer's independently
computed inventory. Keep Linux executables out of Android artifacts.

Compare native diagnostics separately for Linux and each Android ABI.
Check the resolved CMake compiler, target, NDK symbol tool and target
pkg-config metadata. Include the Bytewords container patch in provenance
and verify all three dependency hashes before and after application.

## Maintenance & Continuous Learning

Reconcile job dependencies, token permissions, release gates and evidence paths
with the actual workflows. Preserve a redacted diagnostic in the private
incident record and keep reusable guidance in the CI guide.

Follow the [validation guide](../../validation.md) and review the
[skills index](../../SKILLS.md) when the procedure changes.
