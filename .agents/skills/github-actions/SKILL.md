---
name: github-actions
description: "Review ANONERO manual workflows, build and test failures, native artifacts, APK checks, repository controls and security alerts."
---

# GitHub Actions and release pipeline

## When to use

Use this procedure when changing or diagnosing CI, a shared helper,
action pin, cache, artifact or release gate. It also covers Dependabot,
CodeQL, secret scanning, security reporting and access controls.
Apply the [release procedure](../releases/SKILL.md) before any
distribution decision.

## Read first

Read the [root rules](../../../AGENTS.md), the
[workflow contract](../../../.github/workflows/AGENTS.md) and each
affected workflow at the exact revision under review. Follow the
[manual job matrix](../../../docs/build-and-release.md#manual-ci)
and [CI guide](../../../docs/development/ci.md) through shared helpers,
build inputs and downstream consumers. For repository controls, read
the [security guide](../../../docs/development/github-security.md),
[reporting policy](../../../.github/SECURITY.md),
[issue contact](../../../.github/ISSUE_TEMPLATE/config.yml) and
[update configuration](../../../.github/dependabot.yml).

## Invariants

- Preserve the manual trigger and direct owner dependency for every
  job after `authorize`. Check the original and triggering actors,
  including reruns and conditions that bypass the default success
  check. A transfer to an organization requires a fresh gate review.
- Preserve the [permission boundaries](../../../.github/workflows/AGENTS.md#3-non-negotiable-rules).
  Only the supervisor can perform a specifically authorized remote
  write. Keep reads within the assigned scope. A request to diagnose a
  failure cannot authorize a rerun, cancellation, setting change,
  signing or distribution. Check [concurrency and reused authorization](../../../docs/development/github-security.md#what-a-manual-workflow-controls)
  before any approved dispatch or retry.
- Keep untrusted inputs in quoted environment variables. Never let a
  ref input or job output redirect a cache-capable checkout. Validate
  third-party action pins, runner and tool selections on both sides
  of the shared suite.
- Keep credential paths out of Git and native container contexts.
  Never add example credentials, hide paths from scanning or dismiss
  alerts to clear a gate. Never print secret-scanning responses.
  Follow the [private inspection steps](../../../docs/development/github-security.md#inspect-controls-without-changing-them).

## Procedure

1. Establish the exact SHA, inputs, attempt, first failure and missing
   results. Compare a successful run, relevant failures and canceled
   runs. Inspect warnings and check annotations even on success.
   Preserve redacted evidence before a retry. A canceled boot before
   its deadline cannot establish a timeout.
2. Trace the job from checkout to each output, including caches,
   permissions, secrets, temporary files, generated reports and
   uploads. Use the [shared helpers](../../../docs/development/ci.md#workflow-helper-scripts)
   after checkout. Preserve `/usr/local/lib/android` when cleaning
   Android runners. Optional Docker cache pruning can warn when Docker
   is unavailable. Disk exhaustion must still fail the workload.
   Keep signer jobs free of repository code.
3. For an authorized workflow edit, change shared jobs in Tests and
   follow the [synchronization procedure](../../../docs/build-and-release.md#maintain-the-embedded-release-suite).
   Preserve `ubuntu-latest`, the job-specific JDK, Java signature
   verification, wrapper validation and pinned SDK components.
   Inspect both workflows after regeneration.
4. Keep required errors fatal. Add focused regression cases for the
   CI-only Python suite. Capture expected workflow commands from
   negative fixtures and assert their exact rejection. Preserve
   unexpected subprocess errors and production diagnostics.
5. For a repository setting, check effective policy separately from
   checked-in configuration. Review private reporting links, access
   restrictions, branch and tag protections, environment policies,
   alerts and actual coverage. Preserve any unknowns.

## Dependency graph hygiene

Compare the [dependency record](../../../docs/architecture/dependencies.md)
with the catalog, settings, root and app builds, and submitted snapshot.
The app runtime can resolve a different Bouncy Castle version from
AGP's buildscript, lint, model and tooling configurations.

- Keep AGP on the forced root buildscript classpath. A root plugin
  alias can resolve before the force applies. Preserve the settings
  buildscript, `beforeProject` and all-project configuration rules.
  Compare all three Bouncy Castle modules across the graph.
- For explicit AGP application, preserve `configure<ApplicationExtension>`
  and `add("implementation", …)` in the app. Check a proposed UI
  dependency against the AAR compile SDK minor, manifest minimum and
  transitive Compose requirements before updating the catalog or BOM.
- Review the CodeQL extractor's Kotlin support and actual language
  results. Keep the root `testClasses` task aligned with both flavors'
  debug app and unit test compilers for autobuild. Confirm extraction
  independently of build success. Do not duplicate default setup.
  Keep Kotlin at 2.4.21 while the hosted extractor supports only versions
  below 2.4.30. Sync the root buildscript pin and keep the Dependabot
  version-update hold until the extractor catches up; do not suppress
  security updates. Keep the root build file free of contiguous
  `com.android.tools.build:gradle`, `com.android.application` or
  `com.android.library` markers so autobuild runs `testClasses` instead of
  `assemble`, which needs prebuilt native archives. After an owner-approved
  default-setup change, wait for the CodeQL Setup validation run and read
  the language list back; a failed validation leaves the previous list in
  place.
- Reconcile Dependabot with the [manual inputs](../../../docs/development/github-security.md#dependabot-scope-decisions).
  Keep Dependency Review read-only and vulnerability-only. Record both
  comparison commits. Before release, verify one reviewed Bouncy Castle
  set and no open high-severity dependency alert.

## Workflow and artifact pitfalls

**Diagnostics.** Read the `jni-contract` job beyond its name. It also
checks native diagnostics, selected anonymity boundaries, cancellation
imports and shared suite synchronization, then runs Python regressions.
Source guards cannot establish runtime behavior. The separate Agent
Knowledge Validation workflow runs only the validator regressions and
worktree scan by default. Keep its full history and supply `base` for
a committed-range review. See the [validation contract](../../validation.md).

**Caches.** Tests uses `setup-java` for the Gradle `modules-2` cache.
Compare the original successful save with the restore time and key.
Distinguish a wrapper hit from a dependency hit. Keep lint read-only
and able to report after a JVM failure. Only successful default-branch
Tests jobs may save modules. Keep the `setup-gradle` cache disabled and
Release free of Gradle dependency caches.

**Retries.** Preserve the [Maven retry limits](../../../docs/development/ci.md#maven-central-throttling-before-gradle-tasks)
in `run-gradle-ci.sh`, including for connected tests. Allow one retry
for an eligible pre-task Maven Central HTTP 429. Reject mixed failures,
script errors and any run that started Gradle tasks. Preserve the
first output and final exit. Device attachment has separate rules.

**Reports.** Check JVM and lint results independently for each flavor
and build type. Inspect compiler warnings in the AndroidTest assembly
step as well as main sources. Check unused preflight expressions
against the payment decision tests, especially terminal errors and
exchange steps before balance checks. Confirm each upload and the
contents of its report tree. A summary written before upload proves
neither.

### Instrumented packaging constraints

Keep the split override limited to debug assembly and device tests.
Check the normal split matrix independently. Require both ARM targets
in the universal APK. Before starting the emulator, verify both debug
apps and both AndroidTest APKs. Build Tools 37 badging can omit the
instrumentation element. Read `targetPackage` using
`aapt2 dump xmltree --file AndroidManifest.xml` and preserve the
`verify-debug-apks.sh` regression.

Use camelCase test method names under `app/src/androidTest`. D8 rejects
spaces before DEX 040. JVM-only tests may keep backticked names.

### Instrumented orchestration

The emulator action executes its script line by line. Keep one Bash
invocation of [run-instrumented.sh](../../../.github/scripts/run-instrumented.sh)
in the action. Review these limits in both workflows.

1. Restrict KVM access to the runner user when `/dev/kvm` is a
   character device.
   Scope `ANDROID_I_WANT_MY_TCG=yes` to the emulator action for
   software emulation. Retain the boot deadline and guest defaults.
   Optional settings writes can fail. Keep `disable-animations: false`.
2. Require `sys.boot_completed`, package and activity services. Keep
   connected Gradle at `--max-workers=2` after prebuilding APKs.
3. Preserve the first XML, exit and logcat before another attempt.
   Retry only a reported attachment failure on a healthy guest.
   Capture crash, system, main and events logs, memory and disk
   diagnostics on failure. Keep sensitive output private.
4. Use the same [report checker](../../../scripts/check-test-reports.py)
   inside and after the emulator. Require nonempty XML results and
   zero exit records per flavor. Check case and suite output for
   sanitizer reports even when Gradle returns zero. Verify actual
   sanitizer coverage and physical ARM behavior separately.

## Monero and LWS native checks

Compare the [native contract](../../../external-libs/AGENTS.md) with
the gitlink, initialized submodule, catalog, LWS commit and source
hash. Keep exact checks in Tests and the generated Release suite.
Review the three container-only patches, including Bytewords, and
verify the three dependency hashes before and after application.

- Check host and Android diagnostics separately. Compare the selected
  compiler, target, NDK symbol tool and target pkg-config metadata.
  Inspect OpenSSL's generated configuration for API 29 on both ABIs.
- Keep the Linux codec fixture isolated with networking disabled.
  Exclude host executables from Android artifacts. Require the defined
  symbol `wire::json_reader::check_complete()` in both ARM `libwallet.a`
  files. An undefined reference cannot demonstrate inclusion.
- Stage the native manifest outside `native-out/` until hashing ends.
  Keep three metadata lines before the checksum list and retain the
  self-inclusion regression. Consumers verify source SHA and gitlink.
  The third line describes Monero and cannot authenticate the build.
- In every [archive consumer](../../../.github/scripts/install-native-archives.sh),
  accept the wrapped or flat layout. Recompute the sorted inventory
  from disk, including the patch series, `external-libs/lws/*` and
  `external-libs/build.sh`. Reject symlinks, extra or missing files
  and digest mismatches before installing either ABI.
- Inspect [packaged ELF files](../../../scripts/check-wallet-elf.py)
  with the pinned NDK in CI. Match JNI exports and review `DT_NEEDED`
  and static libc++ linkage before any allowlist change. Require
  separate integration evidence for decoder use and route isolation.

## Release review

Apply all [release invariants](../../../.github/workflows/AGENTS.md#4-release-invariants).
Trace the aggregate's result checks and native artifact output.
Verify both signers directly require successful instrumentation.
An unsigned diagnostic path must never reach either key. Inspect
each signing environment and draft staging separately.

## Partial release reruns and package validation

Trace native downloads to the artifact name produced by `native`.
For unsigned, signed and prepared APKs follow each producer's
`producer_attempt` output through `needs`. A signing rerun can consume
an earlier build attempt in the same run. Reject cross-run substitution
and digest mismatches. Verify the uploads even if the summary succeeded.

Inspect both consumers of shared YAML anchors. Keep unsigned and signed
ELF regressions independent of signing credentials. Confirm the
[complete inventory](../../../docs/build-and-release.md#release-invariants)
before approving a draft. Check the actual draft notes separately from
the workflow's asset and flag checks.

## Static checks

Run the following static checks when in scope. Use installed tools.
Record unavailable tools and inspect affected files manually. YAML
parsing alone cannot validate action behavior or expression semantics.
Review anchor consumers manually even when zizmor passes.

```sh
actionlint .github/workflows/*.yml
yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml
zizmor --offline --format plain .github/workflows
python3 scripts/sync-release-test-jobs.py --check
python3 scripts/validate-agent-knowledge.py --scope worktree
for script in .github/scripts/*.sh; do bash -n "$script" || exit 1; done
git diff --check
```

Never invoke local workflow runners, builds or test suites. Use the
[CI inspection steps](../../../docs/development/ci.md#establish-what-ran)
to read existing results within scope. Redact findings before sharing.

## Completion criteria

Account for every trigger, job dependency, pin, permission, cache and
secret path. Match test reports, native inputs and each APK to its
producer. Confirm checks remain mandatory. Report the exact revision,
evidence, missing results, required approvals and remaining risk.
Only an authorized run can establish its actual outcome.

## Maintenance & Continuous Learning

Check the AGP unit test component policy in gradle.properties alongside
the six requested JVM tasks in Tests and Release. AGP 9 defaults to the
instrumented build type. A task selection failure can leave even debug
without a report. Preserve the six independent report checks.

Reconcile the workflow contract, human CI guide, security guide and
this procedure whenever gates or evidence paths change. Preserve
redacted incident evidence privately. Apply the
[documentation procedure](../documentation/SKILL.md).
