# Review repository security

For a suspected vulnerability, follow the [private reporting policy](../../.github/SECURITY.md).
This guide is for maintainers reviewing repository settings. Check the live
configuration and record the time and commit in a private review record.
Keep raw alerts and logs out of public issues. For build failures, start
with [CI troubleshooting](ci.md). For an APK you plan to install,
[verify the signature](../android-release-signing.md#check-the-signer-before-installing).

## Inspect controls without changing them

Use an authorized GitHub CLI session. These queries read settings. If access
is denied, mark the control as unverified and ask the owner to check it.

```sh
repo=repos/daviduhden/ANONERO
gh api "$repo/private-vulnerability-reporting"
gh api "$repo" --jq .security_and_analysis
gh api "$repo/automated-security-fixes"
gh api "$repo/code-scanning/default-setup" --jq '{state,languages,query_suite}'
gh api "$repo/actions/permissions"
gh api "$repo/actions/permissions/selected-actions"
gh api "$repo/rulesets" --paginate --jq '.[] | {id,name,target,enforcement}'
```

- Verify that private reporting is available from the Security tab. Review
  advisories and open Dependabot, code scanning, and secret scanning alerts
  privately. Revoke exposed credentials before discussing their location.
- Inspect push protection, secret scanning, and optional pattern and validity
  checks individually. Recheck effective settings after any approved change.
- Match CodeQL languages to successful analyses on the reviewed SHA.
  Check Java/Kotlin separately from C++, Actions, and Python. A configured
  language alone does not establish that the Android build was analyzed.
- Review each active ruleset's conditions, bypass list, and protections
  against deletion and forced updates for `main` and release tags matching
  `v*`. Check the exact next tag and existing tags such as `refs/tags/v2.4.0`.
  Keep the action allowlist aligned with full-length reviewed commit
  pins. Review token permissions per job, including jobs that use caches.

Before retrying a failed Java/Kotlin analysis, compare the hosted extractor
support range with the compiler in the version catalog. Review the build
and extraction logs separately. Require successful analysis and confirm
the language remains enabled. Avoid duplicate scanning workflows.

## Check dependencies

Review the [Dependabot configuration](../../.github/dependabot.yml) alongside
the [dependency inventory](../architecture/dependencies.md). Check the dependency
graph, automatic submission, alerts, and security updates separately. Compare
the intended base and head in the manual
[Dependency Review workflow](../../.github/workflows/dependency-review.yml).
Its severity threshold is high for runtime and development dependencies.
Review licenses and native inputs separately. GitHub-managed dependency
submission and CodeQL can produce their own runs independently of the
manual workflows in this repository.

### Dependabot scope decisions

- `gradle` at `/` covers the root build, `app/build.gradle.kts` through the settings
  project structure, `gradle/libs.versions.toml`, and the Gradle wrapper.
- `github-actions` at `/` covers workflow `uses:` references and updates the pinned
  SHA plus inline version comment where supported.
- `docker` is omitted: `external-libs/Containerfile` uses `FROM ${BASE}` with a
  digest supplied through build arguments from the Makefile, so Dependabot cannot
  resolve or update the base digest reliably. Native downloads are pinned with hashes
  in `external-libs/build.sh` and need build verification.
- `gitsubmodule` is omitted: `external-libs/monero` is a security-critical pin tied to
  the wallet and container patch series and native release validation. Automated branch bumps would
  usually not be a supported Monero release and require coordinated patch work.
- `pip` is omitted: `pyproject.toml` contains only Ruff configuration and the Python
  scripts use the standard library.
- No `ignore` rule suppresses security updates. Major Gradle and GitHub Actions updates
  are intentionally left outside the minor/patch groups so they arrive separately.

Use `gh api "$repo/dependency-graph/sbom"` for the graph's SPDX inventory.
Check native downloads, patches, and container inputs separately. APK signatures
and checksums do not establish build provenance. Verify any claimed attestations
independently. Keep OIDC and attestation write permissions out of jobs that
do not need them.

## Review release environments

Inspect the reviewers, bypass settings, and deployment policies for each
environment before signing or publishing.

```sh
for env in android-anon-release android-nero-release release; do
  gh api "$repo/environments/$env" --jq '{protection_rules,deployment_branch_policy,can_admins_bypass}'
  gh api "$repo/environments/$env/deployment-branch-policies" --paginate
done
```

1. Confirm that all three environments admit only `main`. Keep the same
   branch for development and distribution. Never add a temporary branch,
   wildcard or tag exception to get a deployment through.
2. Record the policy IDs, required reviewers and bypass settings. Preserve
   signing key isolation. Only the `publish` job (draft staging) may request
   repository write access in the release workflow.
3. Before each approval, compare the reviewed SHA with the protected
   `v<SemVer>` tag, run and checkout. Review the [build and release checks](../build-and-release.md)
   and [signing identities](../android-release-signing.md). Reject mismatches.
4. Each signing approval applies to one app. The `release` approval
   permits private draft staging. Public distribution requires separate
   owner authorization for the [verified draft](../build-and-release.md#verify-and-publish-the-same-draft).
   Recheck the effective policies after any authorized administrative change.
