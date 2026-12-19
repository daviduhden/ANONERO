# GitHub security integration

Audit date: 2026-12-19; post-merge verification at `215368f` on 2026-12-19.
Repository: `daviduhden/ANONERO` (public, default branch `main`). This document
records the repository's GitHub security configuration, the local files that implement
it, and the administrative steps that require the repository owner's explicit
authorization.

The repository keeps its manual-dispatch-only CI contract from `AGENTS.md`. Security
workflows in this repository must use only `workflow_dispatch` and every executable job
must depend on the owner authorization gate. Do not add automatic triggers or replace a
remote setting without the owner's authorization.

## 1. Current repository state

State observed through the GitHub API on 2026-12-19 (read-only inspection):

| Feature | State | Evidence and notes |
| --- | --- | --- |
| Security policy | Enabled and verified remotely | GitHub reports `securityPolicyUrl == https://github.com/daviduhden/ANONERO/security/policy` and `isSecurityPolicyEnabled == true` after `215368f`. Private vulnerability reporting is enabled. |
| Security advisories | Available; no published advisories | Public repository with GitHub Security Advisories and CVE request support. Draft advisories and CVE requests are only created or published by the owner. |
| Private Vulnerability Reporting | Enabled and verified | GitHub API reports `private-vulnerability-reporting.enabled == true`. The private report URL is `https://github.com/daviduhden/ANONERO/security/advisories/new`. |
| Dependabot alerts | Enabled and verified | Vulnerability alerts endpoint returned HTTP 204. Eight open alerts were observed at the baseline; all are transitive build-tooling dependencies reported under `settings.gradle.kts`. |
| Dependabot security updates | Enabled and verified | `automated-security-fixes.enabled == true`, `paused == false`. Gradle security updates have an upstream limitation: transitive dependencies submitted through the dependency submission API cannot be patched automatically unless a direct parent declaration or lockfile can be updated. |
| Dependabot version updates | Enabled and verified | `.github/dependabot.yml` reached `main`; GitHub opened grouped PRs #1 (`github-actions` group: `gradle/actions/setup-gradle` 6.4.1 to 6.5.0) and #2 (`gradle` group: 10 updates) with automatic `dependencies`, `github_actions`, and `java` labels. Both remain open for maintainer review. |
| Dependency graph | Enabled and verified | Six manifests detected and the SPDX 2.3 SBOM endpoint responds. Automatic dependency submission is active (`Automatic Dependency Submission (Gradle)` workflow) and the dependency graph workflow is active. |
| Dependency Review | Configured and workflow active; pending owner run | Manual `.github/workflows/dependency-review.yml` is active on the default branch and uses `actions/dependency-review-action` pinned to `v5.0.1`. Automatic `pull_request` review is incompatible with the manual-only workflow policy; no owner-authorized run has been recorded yet. |
| Code Scanning | Enabled and verified remotely; 0 open alerts | CodeQL default setup is configured for `actions`, `c-cpp`, and `python` with the default query suite, `remote` threat model, and weekly schedule. Analyses at `215368f` succeeded with zero results; the 13 baseline actions cache-poisoning alerts are closed. A Java/Kotlin analysis failed earlier and is not currently in the selected language list. |
| CodeQL | Default setup active | No advanced `codeql.yml` workflow is added because default setup is active and the two mechanisms are incompatible. The code scanning default setup is a GitHub-managed workflow, not a repository workflow file. |
| SARIF Integration | Not configured | CodeQL default setup currently covers `actions`, `c-cpp`, and `python`; Java/Kotlin is not selected yet. The existing Python checks and Android Lint are project-specific correctness/quality checks, not a replacement security analyzer; no duplicate SARIF upload is added. |
| Secret Scanning | Enabled and verified | `secret_scanning.status == enabled`; zero open secret-scanning alerts were observed. Generic non-provider patterns and validity checks are disabled in the repository settings. |
| Push Protection | Enabled and verified | `secret_scanning_push_protection.status == enabled`. Bypass policy remains the GitHub default; the repository is effectively owner-maintained. |
| GitHub Actions hardening | Implemented and verified statically and by post-merge CodeQL rescan | Actions are pinned to full commit SHAs with version comments; default `GITHUB_TOKEN` permission is read-only; jobs use explicit least-privilege permissions, timeouts, concurrency groups, and `persist-credentials: false`. The test workflow no longer accepts a revision redirect input; CodeQL rescanned `215368f` with zero open alerts after the merge. Remote Actions allowlist and SHA-pinning enforcement still need owner action. |
| Artifact Attestations | Not implemented | Release assets already have per-app v2/v3 signatures, pinned certificate checks, and `SHA256SUMS`. Adding `actions/attest` would change the release trust boundary and needs explicit owner authorization plus a pinned action and CI validation. |
| SBOM | Available through GitHub; no extra workflow | The dependency graph provides SPDX 2.3 export. Native inputs are pinned and inventoried in `docs/architecture/dependencies.md` and `external-libs/build.sh`; GitHub's SBOM does not describe those manually pinned sources. |
| Repository Rulesets | Not configured | API returned zero rulesets. Recommended rules are described below and require owner action. |
| Branch Protection | Not configured | The `main` branch protection API returned HTTP 404. Recommended ruleset/branch-protection settings are described below. |
| Environments | Configured and verified | `android-anon-release`, `android-nero-release`, and `release` require reviewers, set `can_admins_bypass == false`, and allow deployments only from the custom `main` branch policy. |
| Actions permissions | Verified; hardening recommended | Actions enabled, `allowed_actions == all`, `sha_pinning_required == false`, default workflow permissions `read`, and Actions cannot approve pull requests. Restricting allowed actions and requiring SHA pinning is recommended. |
| Releases and tags | None observed | GitHub Releases and tags lists were empty at the baseline, so no published-advisory/tag remediation is possible yet. |

## 2. Local configuration

| File | Purpose |
| --- | --- |
| [`.github/SECURITY.md`](../.github/SECURITY.md) | Supported versions, scope, Private Vulnerability Reporting instructions, report contents, coordinated disclosure, advisory/CVE process, and dependency policy. |
| [`.github/ISSUE_TEMPLATE/config.yml`](../.github/ISSUE_TEMPLATE/config.yml) | Directs security reports to GitHub Private Vulnerability Reporting while keeping ordinary issues enabled. |
| [`.github/dependabot.yml`](../.github/dependabot.yml) | Weekly Gradle and GitHub Actions version updates with grouped minor/patch updates and separate major updates. |
| [`.github/workflows/dependency-review.yml`](../.github/workflows/dependency-review.yml) | Owner-gated manual dependency review for a supplied base and head ref; vulnerability review enabled, license policy disabled, no PR comment permissions. |
| [`.github/workflows/test.yml`](../.github/workflows/test.yml) | Checks out only the dispatched commit, uses read-only cache writes only on the default branch, and retains the owner gate and required release suite. |
| [`.github/workflows/agent-knowledge-validation.yml`](../.github/workflows/agent-knowledge-validation.yml) | Adds an explicit read-only job permission while preserving the owner gate and manual dispatch. |
| [`.gitignore`](../.gitignore) | Excludes local environment files, private key/certificate containers, and signing properties in addition to existing keystores and caches. |
| [`external-libs/.dockerignore`](../external-libs/.dockerignore) | Excludes VCS metadata, credentials, and key material from container build contexts. |
| [`.github/workflows/AGENTS.md`](../.github/workflows/AGENTS.md) | Workflow contract updated for the new manual dependency-review workflow and removed revision redirect input. |
| [`.agents/skills/github-actions/SKILL.md`](../.agents/skills/github-actions/SKILL.md) | Operational procedure for the GitHub security configuration. |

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
  the eight-patch series and native release validation. Automated branch bumps would
  usually not be a supported Monero release and require coordinated patch work.
- `pip` is omitted: `pyproject.toml` contains only Ruff configuration and the Python
  scripts use the standard library.
- No `ignore` rule suppresses security updates. Major Gradle and GitHub Actions updates
  are intentionally left outside the minor/patch groups so they arrive separately.
- No custom labels or commit-message prefix are set: the repository had no dependency
  labels, so Dependabot created its default `dependencies` and ecosystem labels (`java`,
  `github_actions`) automatically; PR titles follow the detected
  `build(deps): bump ...` style. Production, debug, and test declarations in the Gradle
  manifests are all eligible for version updates.

## 3. GitHub-managed features requiring administrative action

Do not run these commands without explicit authorization from the repository owner.
They change remote repository settings. Commands use `gh` authenticated as an account
with repository administration permission.

### 3.1 Enable Java/Kotlin in CodeQL default setup

The current default setup covers `actions`, `c-cpp`, and `python`. Earlier Java/Kotlin
autobuild failed, so it is not selected. Add `java-kotlin` and monitor the resulting
validation run:

```sh
gh api -X PATCH repos/daviduhden/ANONERO/code-scanning/default-setup --input - <<'JSON'
{
  "state": "configured",
  "languages": ["actions", "c-cpp", "python", "java-kotlin"],
  "query_suite": "default",
  "threat_model": "remote"
}
JSON
```

Check the result with:

```sh
gh api repos/daviduhden/ANONERO/code-scanning/default-setup
gh api 'repos/daviduhden/ANONERO/code-scanning/analyses?per_page=10'
```

If the Java/Kotlin default analysis still fails because no build is available, do not
add a second advanced CodeQL workflow while default setup remains configured. Make a
separate decision between fixing the default setup and replacing it with an advanced
workflow; an advanced workflow would need a manual-only-compatible design or an explicit
change to the repository CI policy.

### 3.2 Secret scanning generic patterns and validity checks

Secret scanning and push protection are already enabled. Generic/non-provider patterns
and validity checks are disabled. If the account's plan supports them, enable them in
Settings → Security and quality → Secret Protection, or check the current REST schema
and update the repository setting:

```sh
gh api -X PATCH repos/daviduhden/ANONERO --input - <<'JSON'
{
  "security_and_analysis": {
    "secret_scanning_non_provider_patterns": {"status": "enabled"},
    "secret_scanning_validity_checks": {"status": "enabled"}
  }
}
JSON
```

No repository-specific custom secret pattern is needed: the project has no custom
credential format, and generic patterns cover private keys and common token formats.
Do not add path exclusions that hide test fixtures or configuration files from scanning.

### 3.3 Restrict Actions and require SHA pinning

All current workflow actions already use full commit SHAs, but the repository setting
still allows any action. Restrict the allowlist to the actions this repository uses and
require SHA pinning:

```sh
gh api -X PUT repos/daviduhden/ANONERO/actions/permissions --input - <<'JSON'
{
  "enabled": true,
  "allowed_actions": "selected",
  "sha_pinning_required": true
}
JSON

gh api -X PUT repos/daviduhden/ANONERO/actions/permissions/selected-actions --input - <<'JSON'
{
  "github_owned_allowed": false,
  "verified_allowed": false,
  "patterns_allowed": [
    "actions/checkout@*",
    "actions/setup-java@*",
    "actions/upload-artifact@*",
    "actions/download-artifact@*",
    "actions/dependency-review-action@*",
    "android-actions/setup-android@*",
    "gradle/actions/setup-gradle@*",
    "ReactiveCircus/android-emulator-runner@*"
  ]
}
JSON
```

Review the selected-actions response after applying it and update the list before adding
any new action. `patterns_allowed` applies to public repositories; GitHub-owned and
verified-creator defaults are disabled so the exact pinned action set is the allowlist.
Do not allow unpinned tags; `sha_pinning_required` enforces full-length commit SHAs.

### 3.4 Protect `main` and release tags with rulesets

The repository is maintained by one owner and its required checks run only by manual
dispatch. Do not require PR reviews or required status checks that the owner cannot
satisfy or that would block direct maintenance. Recommended baseline rules:

- Branch ruleset for `~DEFAULT_BRANCH` (`main`): block deletions and non-fast-forward
  (force) pushes. Leave required reviews and required status checks unset unless a review
  workflow exists.
- Tag ruleset for `refs/tags/v*`: block deletions and updates/force pushes so published
  release tags cannot be moved or removed.

Example branch ruleset creation (inspect the response and adjust through the UI if
needed):

```sh
gh api -X POST repos/daviduhden/ANONERO/rulesets --input - <<'JSON'
{
  "name": "protect-main",
  "target": "branch",
  "enforcement": "active",
  "conditions": {
    "ref_name": {
      "include": ["~DEFAULT_BRANCH"],
      "exclude": []
    }
  },
  "rules": [
    {"type": "deletion"},
    {"type": "non_fast_forward"}
  ]
}
JSON
```

Create the tag ruleset in Settings → Rules → Rulesets with target **Tag**, include
pattern `v*`, and enable **Restrict deletions** and **Block force pushes** (and, if
available for tags, **Restrict updates**). Verify both rulesets after applying:

```sh
gh api repos/daviduhden/ANONERO/rulesets
```

Keep the existing environment settings: all three release environments already require
reviewers, deny administrator bypass, and restrict deployment to `main`.

### 3.5 Post-merge verification (2026-12-19, `215368f`)

The repository files are on `main` and the following state was verified read-only:

- GitHub recognizes `.github/SECURITY.md` via the security policy API.
- `.github/dependabot.yml`, `.github/ISSUE_TEMPLATE/config.yml`, and
  `.github/workflows/dependency-review.yml` are present on the default branch.
- CodeQL analyses for `actions`, `c-cpp`, and `python` succeeded at `215368f`; open
  code-scanning alerts dropped from 13 to 0 without dismissing any alert.
- Dependabot version updates are active and opened two grouped pull requests (#1 and #2)
  with automatic labels. They await maintainer review; no dependency versions were
  changed as part of the security integration.
- Eight transitive Gradle-tooling Dependabot alerts remain open.
- The manual Dependency Review workflow and the administrative changes in sections
  3.1–3.4 still require owner action.

Verification commands:

```sh
gh api repos/daviduhden/ANONERO/contents/.github/SECURITY.md >/dev/null
gh api repos/daviduhden/ANONERO/contents/.github/dependabot.yml >/dev/null
gh api repos/daviduhden/ANONERO/contents/.github/ISSUE_TEMPLATE/config.yml >/dev/null
gh api repos/daviduhden/ANONERO/contents/.github/workflows/dependency-review.yml >/dev/null
gh api repos/daviduhden/ANONERO/code-scanning/alerts?state=open
gh api repos/daviduhden/ANONERO/dependabot/alerts?state=open
gh pr list --state open
```

## 4. Existing alerts and pending risks

- **Dependabot alerts (8 at baseline):** Guava, Bouncy Castle (`bcprov-jdk18on`,
  `bcpkix-jdk18on`), `jose4j`, `jdom2`, `commons-lang3`, and `httpclient` are reported as
  transitive dependencies under `settings.gradle.kts` from the Android/Gradle tooling
  classpath. The application's direct Bouncy Castle catalog pin is already 1.87, but
  the tooling classpath carries 1.80.2. Do not dismiss these alerts or add blanket
  overrides without a build/test plan; the Gradle Dependabot limitation prevents
  automatic security-update PRs for these transitive entries. Review the parent tooling
  dependency and native/Gradle compatibility before changing pins.
- **Code scanning alerts (resolved after merge):** The 13 baseline findings were
  `actions/cache-poisoning/poisonable-step` alerts in `.github/workflows/test.yml`
  caused by the workflow-dispatch `ref` input flowing through the authorization job
  output into cache-capable jobs. The workflow now checks out only `${{ github.sha }}`
  and no longer exposes that input. CodeQL rescanned `215368f` with zero open
  code-scanning alerts; no alert was dismissed manually.
- **No Gradle lockfile or dependency verification metadata:** Dependency resolution is
  not pinned beyond the version catalog. Generating and validating a lockfile or
  verification metadata requires a CI Gradle resolution step, not a local build.
- **Dependabot version updates are active:** The first cycle produced two grouped PRs
  rather than per-dependency PRs, confirming the grouping and label configuration. Keep
  watching subsequent cycles for excessive or incompatible PRs; adjust groups/limits
  without hiding security updates.
- **CodeQL Java/Kotlin coverage is incomplete** until the default setup language list is
  updated and the analysis succeeds. The C/C++ and Python analyses cover the JNI adapter
  and scripts; the Actions analysis covers workflow security findings.
- **Native inputs outside GitHub dependency graph:** `external-libs/build.sh`,
  `external-libs/Makefile`, the Containerfile, the Monero submodule, and the patch
  series are manually pinned and reviewed. Dependency graph/Dependabot coverage does not
  replace native build validation.

## 5. Supply-chain decisions

- **SBOM:** Use the dependency graph export when a consumer needs machine-readable
  dependency data:

  ```sh
  gh api repos/daviduhden/ANONERO/dependency-graph/sbom > anonero.spdx.json
  ```

  The export reflects the dependency graph and automatic Gradle submission; it does not
  include the manually pinned native sources. The native inventory remains
  `docs/architecture/dependencies.md` plus the hashes in `external-libs/build.sh`.

- **Artifact attestations:** Recommended after an explicit owner decision. A future
  implementation should pin `actions/attest` to a reviewed commit, scope `id-token:
  write` and `attestations: write` to the smallest release job that handles already
  verified signed artifacts, and verify the attestations with
  `gh attestation verify`. Do not change the existing signing jobs, environments, or
  publication credentials as part of enabling attestations.

- **OpenSSF Scorecard:** Not added. The upstream action requires additional write
  permissions and automatic triggers or a third-party runner, and its GitHub Actions
  checks overlap with the existing CodeQL Actions analysis. Revisit only if the owner
  wants a separate periodic scorecard and accepts the workflow/privacy tradeoffs.

- **SLSA and OIDC:** The build already uses pinned inputs, protected environments,
  per-app signing, and checksum/signature verification, but it is not certified to a
  SLSA level. There is no cloud deployment target that needs OIDC today; if build
  provenance attestations are added later, they can use GitHub OIDC without introducing
  long-lived cloud credentials. Do not claim a SLSA level without independent evidence.

- **Reproducibility:** Keep the existing native pins, hashes, source-date epoch, and
  APK verification gates. Do not claim reproducible APK builds until a controlled
  rebuild comparison exists in CI.

## 6. Validation and limits

Local static validation performed for this change:

- `actionlint .github/workflows/*.yml`
- `zizmor --offline --format plain .github/workflows`
- `yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml`
- `shellcheck` on the workflow shell snippets via `actionlint`; the previous SC2337
  `pipefail`/`grep -q` warnings were removed by replacing the pipelines with safe input
  forms in the architecture-policy and release-verification checks.
- `python3 scripts/sync-release-test-jobs.py --check`
- `python3 scripts/validate-agent-knowledge.py --scope worktree`
- `git diff --check` and Markdown link/path checks

Post-merge remote verification confirmed security policy recognition, successful CodeQL
analyses at `215368f`, closure of the 13 actions alerts, and active grouped Dependabot
version updates. Still pending: an owner-authorized Dependency Review run, the
administrative changes in sections 3.1–3.4, review/merge decisions for Dependabot PRs
#1 and #2, and any future attestation/SBOM publication. Local static validation cannot
prove runtime action behavior or remote settings beyond the observed snapshot.
