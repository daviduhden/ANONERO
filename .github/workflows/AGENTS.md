# GitHub Actions — Agent Instructions

Apply the [root instructions](../../AGENTS.md), especially
[authorization](../../AGENTS.md#81-mandatory-authorization), and the
[GitHub Actions procedure](../../.agents/skills/github-actions/SKILL.md).
Use the [release procedure](../../.agents/skills/releases/SKILL.md)
before any distribution decision. This file governs repository workflows.
It cannot establish the live state of GitHub settings.

## 1. Workflows

| Workflow | Source contract |
| --- | --- |
| [`.github/workflows/test.yml`](test.yml) | Owns the eight shared jobs. Its only input is `run_instrumented`, defaulting to true. |
| [`.github/workflows/release.yml`](release.yml) | Requires a tag, embeds the Tests jobs and adds aggregation, an unsigned build, isolated signing, preparation and optional private draft staging. |
| [`.github/workflows/dependency-review.yml`](dependency-review.yml) | Compares owner-supplied `base` and `head`. Keep vulnerability review, read-only permissions, no PR comments, cache or secrets. |
| [`.github/workflows/agent-knowledge-validation.yml`](agent-knowledge-validation.yml) | Runs validator regressions and worktree inspection at the dispatched SHA. An optional `base` adds a committed-range comparison using full history. |
| [`.github/workflows/verify-release.yml`](verify-release.yml) | Owner-gated, read-only post-publication verification of a released tag. Downloads public assets and checks checksums, signatures, certificates, manifests, native libraries and aliases. |

Check the [job matrix](../../docs/build-and-release.md#manual-ci)
against both workflow files. A clean checkout without a base cannot
assess committed instruction changes. Dependency Review has no license
policy. Do not enable license enforcement without an owner decision.

## 2. Manual-only and owner authorization

Keep `workflow_dispatch` as the only trigger. Never add callable,
scheduled, branch, tag, pull request or other automatic entry points.
The `authorize` job must have empty permissions and require exactly

```text
github.actor == github.repository_owner && github.triggering_actor == github.repository_owner
```

Every other job must depend directly on `authorize`. Check conditions
that can run after a failure or skip. Reject any path that lets a
non-owner start work. For a partial rerun, identify the triggering
actor and whether this attempt ran the gate or used a previous
result. A transfer to an organization changes the owner value.
Reevaluate the gate before any transfer.

Only the supervisor can perform expressly authorized remote writes.
Respect the assigned scope for read-only inspection. Check the scope
of each dispatch, retry, cancellation, deployment approval, signing,
draft and publication separately. Before dispatch, inspect running
and pending work in the affected [concurrency group](../../docs/development/github-security.md#what-a-manual-workflow-controls).
Preserve timeouts, group keys and Release's `cancel-in-progress: false`.

Recommend owner-only write and admin access. Protect `main` against
deletion and force pushes and protect `v*` tags. Check the effective
rule for the exact tag. Require independent review where a reviewer is
available. Avoid branch requirements that assume automatic CI or lock
out a sole maintainer. Check the action allowlist and full SHA policy
in the [repository security guide](../../docs/development/github-security.md).

## 3. Non-negotiable rules

### Permissions, code and caches

- Default to `contents: read`. Only `publish` requests `contents: write`.
  Preserve empty permissions on authorization, Release aggregation,
  both signing jobs and preparation. Scope `GH_TOKEN` to draft staging.
- Pin every `uses` entry to a full commit SHA with its version comment.
  Keep `persist-credentials: false` on checkouts and `fetch-depth: 0`
  for history, provenance or tag checks. Keep `verify-signature: true`
  on every Java setup step.
- Bind every shared checkout to `${{ github.sha }}`. Never redirect
  a cache-capable checkout through a dispatch input or a job output.
  Limit shared Gradle module cache writes to successful Tests jobs on
  the default branch. Lint stays read-only and eligible for independent
  diagnostics after JVM failure. Do not add caches to Release.
- Keep production credentials out of build and test jobs. Never expose
  them to pull request code. Each signer uses its own protected
  environment, downloads only its unsigned input and has no checkout.
  Only its signing step may receive signing secrets.
- Never add telemetry or persistent identifiers. Do not upload source,
  artifacts, logs or metadata to external services.
  Exclude wallet data, addresses, identifiers, private endpoints,
  credentials and unintended debug symbols from reports and artifacts.
  Keep public summaries limited to reviewed counts, identities,
  checksums and evidence references.

### Evidence and failure handling

Keep required checks fatal. Never hide a failure by skipping a job,
disabling a platform, dropping an assertion or suppressing diagnostics.
Check both products in debug, stageNet and release. Require six JVM
report sets and six lint XML verdicts. Preserve JNI, native diagnostics,
anonymity, cancellation, localization and Kotlin/C++ policy checks and
the CI-only Python regression suite.

Keep both ARM variants and a universal APK. Limit split overrides to
debug assembly and device tests. Check ELF identity and wallet exports
in packaged APKs before upload. Require successful verification and
`if-no-files-found: error` for debug uploads. Keep mixed-flavor report
names identifiable with `anon-nero`. Keep unsigned release inputs
separate from Tests artifacts.

Retain bounded retry rules and first-attempt evidence. Missing device
reports, unhealthy guests, nonzero exits, empty test results and
sanitizer findings block acceptance. See the
[instrumentation procedure](../../.agents/skills/github-actions/SKILL.md#instrumented-orchestration).

### Repository controls

Keep [private reporting](../SECURITY.md), the
[issue contact](../ISSUE_TEMPLATE/config.yml) and
[Dependabot scope](../dependabot.yml) aligned. Preserve CodeQL default
setup unless the owner explicitly replaces it. Never duplicate it
with an advanced workflow. Never dismiss security alerts to pass a
check. Fix the cause or record the blocker without exposing private
findings.

Remote configuration changes require separate owner authorization,
including security features, CodeQL languages, scanning options,
rulesets, branch protections, reviewers and Actions permissions.
Document approved policy changes in the
[security guide](../../docs/development/github-security.md).

## 4. Release invariants

The checked-in gate selects `main` and the release tag `v2.5.1`,
Android code 14. Verify publication status in the release record.
Build and staging compare the annotated
tag target with the dispatched commit. These checks do not pin a
historical commit or authenticate a tag signature. Verify effective
tag protections and compare the [release record](../../docs/reference/release-history.md)
before any dispatch. The existing release or draft check runs after
signing. Never rely on it to prevent key use.

Require a new version, higher code and separately authorized annotated
tag for a later release. Never add a release branch or debug signer.

1. Match the complete version and code in `app/build.gradle.kts` with
   the selection, build and staging checks. Require the same commit
   for the protected tag, dispatch, build, native manifest and staging
   checkout. Reject an incorrect ref or tag at authorization.
2. Keep `test` dependent on all eight embedded jobs and the owner gate.
   Reject missing, failed, canceled or unexpectedly skipped jobs. Only
   `run_instrumented=false` permits a skipped instrumented job and
   unsigned diagnostics. Require the same-run native artifact.
3. Require direct dependencies on `authorize`, `build` and successful
   `instrumented` for both signers. Trace each download to its actual
   producer attempt in that run. Reject digest mismatches. Recompute
   native inventory and patch hashes against the checkout and Monero
   gitlink before installation.
4. Require the [APK inventory](../../docs/build-and-release.md#release-invariants).
   Verify package, version, API 29 minimum, target SDK, disabled
   debugging, both ARM architectures and ZIP alignment. Check ELF
   class, machine and little-endian `ET_DYN` before and after signing.
   Require arm64 16 KiB LOAD alignment. Reject duplicate ZIP names,
   existing signatures and ownership challenges before signing.
5. Check each environment fingerprint against the workflow pin and
   [signer record](../../docs/android-release-signing.md#check-the-signer-before-installing).
   Keep keystores in restricted temporary storage under `RUNNER_TEMP`
   with cleanup on exit. Never expose the store or passwords.
6. Verify one signer per APK, v2 and v3 enabled, v1 and v4 disabled.
   Accept only reviewed `V3.0 Signer:` and `Signer #1` digest labels.
   Reject missing, duplicated or ambiguous digests. Require a consistent
   public key and certificate per flavor and distinct keys and
   certificates across flavors.
7. Require exact checksum coverage of six versioned APKs and four
   byte-identical universal aliases. Keep both signing environments
   and the separate `release` environment restricted to `main` with
   required reviewers. Never place signing credentials in `release`.
8. The default `publish=false` still allows signing when instrumentation
   succeeds. Only `publish=true` with successful preparation and
   instrumentation can stage a private draft with prerelease disabled.
   Recheck tag, inventory and uploaded digests. Never overwrite assets
   or existing drafts. Public distribution requires explicit approval
   for that exact verified draft. Advance permission can cover only
   the named scope.

## 5. Changing a workflow

1. Read the entire job and its consumers. Trace inputs, outputs, cache
   writes, action pins, environment access and artifacts.
2. Reuse the [shared helpers](../../docs/development/ci.md#workflow-helper-scripts)
   after checkout. Signing jobs install pinned tools directly. Review
   both consumers of shared YAML anchors.
3. Edit shared jobs in Tests. Follow the
   [synchronization procedure](../../docs/build-and-release.md#maintain-the-embedded-release-suite)
   only when workflow edits are authorized. Never hand-edit the
   generated block independently. Check the aggregate and every gate.
   Preserve synchronizer checks for owner conditions, permitted jobs
   before the suite, active tag checks and signing secret scope.
4. Document any approved new secret within its protected environment.
   Update this contract, the procedure and affected human guides
   whenever the workflow contract changes.

## 6. Static checks

Run the [static workflow checks](../../.agents/skills/github-actions/SKILL.md#static-checks)
when the files are stable. Never run `act`, Gradle, native builds,
containers, emulators or tests locally. This includes `scripts/tests`.
Reading results does not authorize retries.

## 7. Checklist

- Owner gate, trigger, dependencies and concurrency inspected.
- Pins, scoped permissions, checkout, cache and credential paths verified.
- Native provenance, test verdicts and artifact consumers traced.
- Signing, draft and public distribution treated as separate operations.
- Documentation, private reporting and security settings reconciled.
- Evidence tied to the exact SHA, run and attempt. Static findings,
  missing results and unverified runtime behavior identified separately.

## APK evidence across attempts

Follow [partial reruns](../../docs/development/ci.md#missing-apks-after-a-partial-rerun).
Keep upload names unique by run and attempt. For Release downloads,
use the `producer_attempt` output of `build`, each signer and `prepare`
for their respective APK artifacts. Use the artifact name from
`native` for the native archives. Tests uploads debug APKs for review.
Its instrumented job builds its own copies. Never substitute the
consumer attempt or another run's similarly named artifact.

## Version selection

Read the [release review](../../.agents/skills/releases/SKILL.md)
before editing a version gate. An existing tag, prior permission or
successful historical build grants no authority for a new release.

### Wallet native inputs and exports

Apply the [native checks](../../.agents/skills/github-actions/SKILL.md#monero-and-lws-native-checks).
Confirm both ARM builds and the isolated Linux fixture. Keep Linux
executables out of Android artifacts. Native archive checks alone
cannot establish that a device loads the packaged library.
