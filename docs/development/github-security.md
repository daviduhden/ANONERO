# Review repository security

For a suspected vulnerability, follow the
[private reporting policy](../../.github/SECURITY.md). For build
failures, use [CI troubleshooting](ci.md). To install an APK,
[verify its signature](../android-release-signing.md#check-the-signer-before-installing).

This checklist is for maintainers. It describes the repository's
intended protections. GitHub settings, effective access and open
alerts require a fresh inspection. Record the repository, UTC time,
reviewed commit, controls checked and missing evidence privately.

## Inspect controls without changing them

Use an authorized GitHub CLI session. These queries read settings.
If access is denied or a field is unavailable, mark the control
unverified. A missing response cannot establish that a feature is off
or that a check passed. Changes require separate owner approval.

```sh
repo=repos/daviduhden/ANONERO
gh api "$repo/private-vulnerability-reporting"
gh api "$repo" --jq .security_and_analysis
gh api "$repo/automated-security-fixes"
gh api "$repo/code-scanning/default-setup" --jq '{state,languages,query_suite}'
gh api "$repo/actions/permissions"
gh api "$repo/rulesets" --paginate --jq '.[] | {id,name,target,enforcement}'
```

1. Verify private reporting in the Security tab. Compare the
   [issue contact](../../.github/ISSUE_TEMPLATE/config.yml) with the
   reporting policy. Review Dependabot alerts, code scanning, secret
   scanning and advisories privately. Secret-scanning results can
   contain the exposed secret. Never paste raw responses or logs into
   an issue. Arrange immediate revocation with the credential owner.
2. Check secret scanning, push protection, pattern and validity
   checks individually. Record any gaps. Recheck effective settings
   after approved changes.
3. Review who can write to the repository or change its controls.
   Inspect the conditions, bypass list and enforcement of each
   applicable ruleset. Protect `main` and release tags against deletion
   and forced updates. Check the exact next tag and existing tags such
   as `refs/tags/v2.5.2`. A ruleset name cannot establish coverage.
4. Review allowed actions and full-length commit pins. If the policy
   selects individual actions, inspect
   `gh api "$repo/actions/permissions/selected-actions"`. Compare the
   result with each `uses` entry. Check token permissions, cache access
   and environment references for each job.

### What a manual workflow controls

The [repository workflows](../../.github/workflows/) accept only
`workflow_dispatch`. When `authorize` runs, it checks the original
actor and the user triggering that attempt against the repository
owner. Protect the workflow files themselves. Someone able to replace
a workflow could change its checks.

A [partial rerun](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs)
uses the original actor's privileges and can reuse results from jobs
outside the retry. Check the triggering actor, the jobs that actually
ran and any earlier authorization result used for each attempt.
Trace each [artifact to its producer](ci.md#missing-apks-after-a-partial-rerun).

Check running and pending jobs before a dispatch. GitHub's
[concurrency rules](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/control-workflow-concurrency)
can replace a pending run in any of these groups, even if the running
one is protected from cancellation.

| Workflow | Runs that share a group | Can a new run cancel one in progress? |
| --- | --- | --- |
| [Tests](../../.github/workflows/test.yml) | Same workflow and ref | Yes |
| [Dependency Review](../../.github/workflows/dependency-review.yml) | Same ref and same base and head inputs | Yes |
| [Build, sign, and stage APKs](../../.github/workflows/release.yml) | Same ref | No |

GitHub-managed dependency submission and CodeQL have separate
lifecycles. Match each CodeQL language to an actual successful
analysis of the reviewed SHA. Check Java/Kotlin separately from C++,
Actions and Python.

Before retrying a failed Java/Kotlin analysis, compare the hosted extractor
support range with the compiler in the version catalog. Review the build
and extraction logs separately. Require successful analysis and confirm
the language remains enabled. Avoid duplicate scanning workflows.

CodeQL 2.27.7 rejected Kotlin 2.5.0 because its Java/Kotlin extractor
supports versions below 2.4.30. The project therefore keeps Kotlin at
2.4.21 and holds automatic Kotlin version updates until the hosted
extractor supports newer releases; Dependabot security updates remain
eligible. After the Kotlin 2.4.21 change is pushed, re-enable
`java-kotlin` with separate owner approval and require a successful
analysis before claiming Java/Kotlin coverage. Recheck extractor
support and the language readback whenever the pin or hold changes.
Keep the root build file free of contiguous Android Gradle plugin
markers (`com.android.tools.build:gradle`, `com.android.application`,
`com.android.library`) so CodeQL autobuild runs `testClasses` instead of
`assemble`, which requires prebuilt native archives.

## Check dependencies

Check the dependency graph, automatic submission, alerts and security
updates separately. Review the [dependency inventory](../architecture/dependencies.md)
against both the build configuration and the submitted snapshot.

The manual [Dependency Review workflow](../../.github/workflows/dependency-review.yml)
compares the supplied base and head. Record the actual commits for
both, especially when using a moving branch or pull request ref.
The checked-out workflow commit alone cannot identify that comparison.
The check uses a high severity threshold for runtime and development
dependencies. Snapshot warnings can trigger a wait of up to 120 seconds.
The job has read-only access and does not check licenses or post pull
request comments.

### Dependabot scope decisions

The [Dependabot configuration](../../.github/dependabot.yml) schedules
weekly version updates for Gradle and GitHub Actions at the repository
root. Each ecosystem groups minor and patch updates and leaves major
updates separate. Gradle ignores version updates for the Kotlin
compiler and its plugins while CodeQL cannot extract the newer compiler;
this hold does not apply to security updates.

- Check the root build, app module, catalog and Gradle wrapper. For
  Actions, verify each pin and inline version comment.
- Review the container base manually. The Makefile passes a digest to
  `FROM ${BASE}`. Verify the hashes in `external-libs/build.sh` and
  check the Monero submodule together with its patch series and both
  native builds. These inputs are outside the configured updates.
- The project uses `pyproject.toml` for Ruff configuration. It has no
  configured Dependabot `pip` job.

Use `gh api "$repo/dependency-graph/sbom"` to inspect the submitted
software inventory. Check licenses, native downloads, patches and
container inputs separately. APK signatures and checksums alone cannot
establish build provenance. Verify any claimed attestations separately.
Grant identity token or attestation write permissions only where needed.

## Review release environments

Inspect reviewers, bypass settings and deployment policies for each
environment before approving signing or staging a draft.

```sh
repo=repos/daviduhden/ANONERO
for env in android-anon-release android-nero-release release; do
  gh api "$repo/environments/$env" --jq '{protection_rules,deployment_branch_policy,can_admins_bypass}'
  gh api "$repo/environments/$env/deployment-branch-policies" --paginate
done
```

1. Compare the result with the checks in the
   [provisioning script](../../scripts/provision-android-signing.sh).
   Each environment must have a custom deployment policy admitting
   only the branch `main`, require reviewer approval with the owner
   among the reviewers and disallow administrator bypass. Never add
   temporary branches, wildcards or tag exceptions to pass a gate.
   Do not run provisioning to inspect a setting. It can write
   credentials.
2. Record policy IDs and reviewers. Preserve
   [signing key isolation](../android-release-signing.md#key-custody).
   Signing jobs and the preparation job have no repository token
   permissions. Only draft staging requests `contents: write`.
3. Before each approval, compare the reviewed SHA with the protected
   `v<SemVer>` tag, run and checkout. Review the [build and release checks](../build-and-release.md)
   and [signing identities](../android-release-signing.md). Reject mismatches.
4. Each signing approval applies to one app. The `release` approval
   permits private draft staging. Public distribution requires separate
   owner authorization for the [verified draft](../build-and-release.md#verify-and-publish-the-same-draft).
   Recheck the effective policies after any authorized administrative change.
