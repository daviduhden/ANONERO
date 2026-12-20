# GitHub security integration

Audit date: 2026-12-19; post-merge verification at `39877dd` and administrative
hardening applied on 2026-12-19. Repository: `daviduhden/ANONERO` (public, default
branch `main`). This document records the repository's GitHub security configuration,
the local files that implement it, and the administrative steps that require the
repository owner's explicit authorization.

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
| Dependabot alerts | Enabled and verified; 0 open alerts | Open alert count is 0 after Dependabot PR #2 merged. All eight baseline transitive tooling alerts (Guava, Bouncy Castle, `jose4j`, `jdom2`, `commons-lang3`, `httpclient`) closed without manual dismissal. |
| Dependabot security updates | Enabled and verified | `automated-security-fixes.enabled == true`, `paused == false`; no open alerts currently. Gradle security updates retain the upstream limitation for transitive dependencies submitted through the dependency submission API when no direct parent declaration or lockfile can be updated. |
| Dependabot version updates | Enabled and verified | Grouped PRs #1 (`github-actions`: `gradle/actions/setup-gradle` 6.4.1 to 6.5.0) and #2 (`gradle`: 10 updates including AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.4) were merged by the maintainer. Automatic `dependencies`, `github_actions`, and `java` labels and grouped PR behavior were confirmed. |
| Dependency graph | Enabled and verified | Six manifests detected and the SPDX 2.3 SBOM endpoint responds. Automatic dependency submission is active (`Automatic Dependency Submission (Gradle)` workflow) and the dependency graph workflow is active. |
| Dependency Review | Enabled and verified | Manual `.github/workflows/dependency-review.yml` uses `actions/dependency-review-action` pinned to `v5.0.1`. Owner-authorized run 50507976575 passed for base `937020a` → head `39877dd`, covering the merged Dependabot PR #1/#2 dependency changes with vulnerability checks enabled and license checks disabled. |
| Code Scanning | Enabled and verified remotely for `actions`, `c-cpp`, `python`; 0 open alerts | CodeQL default setup uses the default query suite, `remote` threat model, and weekly schedule. Analyses at `39877dd` succeeded with zero results; the 13 baseline actions cache-poisoning alerts are closed. The 2026-12-19 Java/Kotlin validation run (50507717872) failed with `unsuccessful execution, exit code: 0` and the language was not retained. |
| CodeQL | Default setup active; partially compatible | Default setup covers `actions`, `c-cpp`, and `python`. No advanced `codeql.yml` workflow is added because default setup is active and the two mechanisms are incompatible; Java/Kotlin requires an extractor compatible with Kotlin 2.5.0 (section 3.1). |
| SARIF Integration | Not configured | CodeQL default setup covers `actions`, `c-cpp`, and `python`; Java/Kotlin remains uncovered because default-setup autobuild fails. The existing Python checks and Android Lint are project-specific correctness/quality checks, not a replacement security analyzer; no duplicate SARIF upload is added. |
| Secret Scanning | Enabled and verified; 0 open alerts | `secret_scanning.status == enabled`; zero open secret-scanning alerts. Non-provider patterns and validity checks remain disabled: the 2026-12-19 API update returned 200 but the readback stayed disabled, so the feature is not applied for this repository/plan. |
| Push Protection | Enabled and verified | `secret_scanning_push_protection.status == enabled`. Bypass policy remains the GitHub default; the repository is effectively owner-maintained. |
| GitHub Actions hardening | Configured and verified | Actions are pinned to full commit SHAs with version comments; default `GITHUB_TOKEN` permission is read-only; jobs use explicit least-privilege permissions, timeouts, concurrency groups, and `persist-credentials: false`. Remote Actions permissions now use `allowed_actions: selected` with exact pinned-action patterns and `sha_pinning_required: true`. CodeQL rescans confirmed zero open alerts. |
| Artifact Attestations | Not implemented; evaluated | Release assets already have per-app v2/v3 signatures, pinned certificate checks, and `SHA256SUMS`. Adding `actions/attest` would change the release trust boundary and was deferred pending an explicit signing/provenance decision. |
| SBOM | Available through GitHub; no extra workflow | The dependency graph provides SPDX 2.3 export. Native inputs are pinned and inventoried in `docs/architecture/dependencies.md` and `external-libs/build.sh`; GitHub's SBOM does not describe those manually pinned sources. |
| Repository Rulesets | Enabled and verified | Active rulesets `protect-main` (id 29990281, `~DEFAULT_BRANCH`, deletion and non-fast-forward blocked) and `protect-release-tags` (id 29990282, `refs/tags/v*`, deletion and non-fast-forward blocked), with no bypass actors. |
| Branch Protection | Not configured; covered by ruleset | The classic `main` branch protection API remains HTTP 404, but ruleset `protect-main` enforces deletion and force-push restrictions without requiring reviews or status checks that would block a sole maintainer or conflict with manual-only CI. |
| Environments | Configured and verified | `android-anon-release`, `android-nero-release`, and `release` require reviewers, set `can_admins_bypass == false`, and allow deployments only from the custom `main` branch policy. |
| Actions permissions | Configured and verified | Actions enabled with `allowed_actions == selected`, `sha_pinning_required == true`, `github_owned_allowed == false`, `verified_allowed == false`, and exact `owner/repo@*` patterns for the eight actions in use. Default workflow permissions remain `read` and Actions cannot approve pull requests. |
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

## 3. Administrative settings and verification

These remote repository settings were applied on 2026-12-19 with explicit owner
authorization. Commands use `gh` authenticated as an account with repository
administration permission. Do not change them further without owner authorization.

### 3.1 Enable Java/Kotlin in CodeQL default setup

[Setup run 50507717872](https://github.com/daviduhden/ANONERO/actions/runs/50507717872)
ran Gradle `clean` and then failed because the Android build had no `testClasses`
task. The root build now maps that lifecycle task to the Kotlin application and
unit test compilers for both debug flavors. It does not run tests, assemble APKs,
or replace the JNI checks. The existing JVM job exercises these compilers.

[Setup run 50577194703](https://github.com/daviduhden/ANONERO/actions/runs/50577194703)
reached both `compileAnonDebugKotlin` and `compileNeroDebugKotlin` through
`testClasses`. CodeQL 2.27.7 rejected Kotlin 2.5.0 with
`KotlinVersionTooRecentError` in both tasks. The extractor required a version
below 2.4.30. GitHub retained Actions, C/C++, and Python. Retry only after
checking [CodeQL compiler support](https://codeql.github.com/docs/codeql-overview/supported-languages-and-frameworks/)
against the project's pinned Kotlin version. Keep the production compiler
and the existing analyses intact.

With separate administrative approval, confirm the current language list and
settings before retrying. Preserve any changes made since the last readback.
The previous request was:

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

Check that the setup run compiled both flavors, that `java-kotlin` remains in
the language list, and that Code Scanning accepted a Java/Kotlin analysis for
the expected commit with Kotlin sources extracted. If validation fails, inspect
the Android SDK and compiler logs before retrying. Keep the existing default
setup active and avoid a concurrent advanced workflow.

### 3.2 Secret scanning generic patterns and validity checks

Secret scanning and push protection are enabled. Generic/non-provider patterns and
validity checks are disabled; an authorized repository PATCH on 2026-12-19 returned
HTTP 200 but the readback remained disabled, so this feature is not applied for the
current repository/plan. If it becomes available, enable it in Settings → Security and
quality → Secret Protection, or check the current REST schema and update the repository
setting:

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

All current workflow actions use full commit SHAs. The repository setting was
restricted on 2026-12-19 to the exact action allowlist and SHA pinning was required:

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
dispatch. On 2026-12-19 the two baseline rulesets `protect-main` and
`protect-release-tags` were created active with no bypass actors. Do not require PR
reviews or required status checks that the owner cannot satisfy or that would block
direct maintenance. Applied rules:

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

### 3.5 Post-merge and administrative verification (2026-12-19, `39877dd`)

The repository files are on `main` and the following state was verified read-only:

- GitHub recognizes `.github/SECURITY.md` via the security policy API.
- `.github/dependabot.yml`, `.github/ISSUE_TEMPLATE/config.yml`, and
  `.github/workflows/dependency-review.yml` are present on the default branch.
- CodeQL analyses for `actions`, `c-cpp`, and `python` succeeded at `39877dd`; open
  code-scanning alerts dropped from 13 to 0 without dismissing any alert.
- Dependabot version updates opened grouped PRs #1 and #2; both were merged by the
  maintainer and open Dependabot alerts dropped from 8 to 0.
- Actions permissions are restricted to the exact pinned-action allowlist with SHA
  pinning required; rulesets `protect-main` and `protect-release-tags` are active.
- Secret-scanning non-provider patterns and validity checks remain disabled after the
  API update; CodeQL Java/Kotlin validation run 50507717872 failed and was not retained.
- Manual workflow execution at `6bc0920`: Agent Knowledge Validation run 50507973602
  passed; Dependency Review run 50507976575 passed for `937020a` → `39877dd`; Tests run
  50507978927 passed all nine jobs after an owner-authorized lint-only rerun. The first
  Android Lint attempt hit Maven Central HTTP 429 (CI-039) and was preserved; the rerun
  passed, including JVM tests, native archives, debug APK assembly and API 35
  instrumentation.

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

- **Dependabot alerts (resolved):** The eight baseline alerts (Guava, Bouncy Castle,
  `jose4j`, `jdom2`, `commons-lang3`, `httpclient`) were transitive Android/Gradle
  tooling dependencies reported under `settings.gradle.kts`. Merging Dependabot PR #2
  (AGP 9.5.3 and related Gradle updates) reduced the open alert count to 0; no alert was
  dismissed manually.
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
  rather than per-dependency PRs; both were merged and resolved all open alerts. Keep
  watching subsequent cycles for excessive or incompatible PRs; adjust groups/limits
  without hiding security updates.
- **CodeQL Java/Kotlin coverage remains incomplete:** validation run 50577194703 reached
  compilation but the extractor rejected the Kotlin version (section 3.1).
  Do not claim coverage until a supported build strategy and successful
  analysis exist. The C/C++ and Python analyses cover the JNI adapter and scripts; the
  Actions analysis covers workflow security findings.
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

Post-merge and administrative remote verification confirmed security policy recognition,
successful CodeQL analyses for `actions`, `c-cpp`, and `python`, closure of the 13
actions alerts, Dependabot PRs #1 and #2 merged with 0 open Dependabot alerts, restricted
Actions permissions with SHA pinning, active `main`/`tag` rulesets, and successful
Agent Knowledge Validation, Dependency Review, and Tests workflows at `6bc0920`. The
Tests run required one owner-authorized lint-only rerun after a Maven Central HTTP 429;
the final run passed all nine jobs. The Java/Kotlin CodeQL validation failed and was not
retained. Still pending: secret-scanning generic/validity availability, a Java/Kotlin
CodeQL build-strategy decision, and any future attestation/SBOM publication. Local
static validation cannot prove runtime action behavior or remote settings beyond the
observed snapshot.
