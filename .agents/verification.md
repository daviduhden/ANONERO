# Verification and change control

## 5. Build, test, and evidence policy

### Decide what is authorized

| Operation | Boundary for this task |
| --- | --- |
| Read existing results | Inspect with `gh workflow list`, `gh run list` and `gh run view ID --attempt N --log`. Match the ref, SHA, attempt and job. |
| Follow a run | Use `gh run watch ID` only when following is in scope. Honor any instruction to stop after dispatch without polling. |
| Start or mutate CI | The main agent needs explicit permission for each dispatch, rerun, cancellation or approval. A rerun uses the original revision. |
| Sign, stage or publish | Require separate authority for each operation and the [distribution checks](skills/releases/SKILL.md). A workflow input may have signing or staging effects. Check those before dispatch. |

### Local checks and CI evidence

- **Do not compile locally.** Do not run `./gradlew`, `make`, `cmake`, `docker`/
  `podman`, `adb`, emulators, or any project build.
- **Do not run tests locally.** Unit and instrumented tests are authoritative only in
  GitHub Actions.
- **Static analysis is allowed and expected.** Reading files, `git` inspection,
  `grep`/`rg`, Python static checks in `scripts/`, XML/TOML/YAML parsing, `bash -n`,
  and `git diff --check` do not execute the application. Use them.
- **CI is manual-only.** All workflows use only `workflow_dispatch`. Release embeds
  the required test jobs from Tests; no callable or automatic entry point is allowed.
  Only the main agent may dispatch, retry, approve or
  cancel a remote workflow with explicit permission for that operation.
  Reading existing logs and following a run are observational.
  The owner gate and repository protections are described in `.github/workflows/AGENTS.md`.
- **GitHub security configuration.** Keep the security policy, issue-template contact
  link, Dependabot configuration, and manual dependency-review workflow aligned with
  `.github/SECURITY.md`, `.github/ISSUE_TEMPLATE/config.yml`, `.github/dependabot.yml`,
  `.github/workflows/dependency-review.yml`, and `docs/development/github-security.md`. Do not
  replace the active CodeQL default setup with an incompatible advanced workflow, and do
  not add workflow triggers outside `workflow_dispatch`. Remote repository settings
  (Private Vulnerability Reporting, Dependabot features, CodeQL languages, secret
  scanning options, Actions permissions, rulesets, branch protection) change only with
  explicit owner authorization and must be documented in `docs/development/github-security.md`.
  Do not dismiss dependency, code-scanning, or secret-scanning alerts to make checks
  pass; fix or record the technical blocker.
- **Static linting and formatting are allowed.** Run the checked-in linters without
  compiling: `ktlint`, `clang-format --dry-run --Werror`, `ruff check` /
  `ruff format --check`, `shfmt -d`, `shellcheck`, `yamllint`, `zizmor`, and `actionlint`.
  The configurations in `.editorconfig`, `.clang-format`, `.yamllint`, and
  `pyproject.toml` are authoritative. Never reformat vendored Monero or bypass a linter
  by disabling a rule without a documented project reason. A formatting-only change is
  not proof of compilation; CI remains the build and test authority.
- **CI is the build authority.**
  - `.github/workflows/test.yml`: JVM tests, Android Lint and assembly for
    all six variants, JNI contracts, localization, language policy, native
    archives and optional API 35 instrumentation for both debug products.
  - `.github/workflows/agent-knowledge-validation.yml`: validator regressions,
    worktree review and optional committed-range validation with `base`.
  - `.github/workflows/dependency-review.yml`: owner-gated manual dependency review
    between supplied base and head refs; vulnerability review only, no license policy.
  - `.github/SECURITY.md` and `.github/dependabot.yml`: security reporting policy and
    version-update configuration; remote activation of Dependabot version updates occurs
    only after merge to the default branch.
  - `.github/workflows/release.yml`: required test suite, unsigned release APKs,
    isolated ANON/NERO signing with pinned certificates, checksum/signature verification,
    and private draft staging. Explicit publication authorization may be granted in advance.
- **Every diagnosis requires a root-cause pass.** A compile error, compiler warning, test
  failure, crash, JNI diagnostic, or sanitizer report requires the same process
  even when its job succeeds. Review available logs and artifacts from historical,
  successful, failed, and cancelled runs. Attribute warnings to project code,
  project build configuration, dependencies, or runner tools. Expired evidence
  must be marked unavailable. When fixing a toolchain warning, verify the
  compiler and platform selected after configuration before treating its removal
  as a fix. For each confirmed diagnosis:
  1. root-cause analysis;
  2. a repository-wide search for the same pattern and related variants;
  3. a fail-closed fix;
  4. a regression test or static check;
  5. a private incident record and reusable troubleshooting guidance in `docs/development/ci.md`.
  Compare the resolved toolchain and reports against the exact tested SHA. Record
  cancellation and unavailable or missing artifacts separately from test failures.
  A successful job does not clear a compiler warning or sanitizer finding.
  A disappearing original diagnostic is not completion. Do not hide warnings with
  `continue-on-error`, `|| true`, blanket suppressions, or removed checks. A type/import
  error after a refactor is a pattern signal: check every call site, nullable preference
  read, and injected dependency in the same change.
- **Evidence levels.** Label conclusions as:
  - *verified static*: directly visible in a file or produced by a static check;
  - *inferred*: follows from code but was not executed;
  - *unverified*: needs CI, a device, or a cryptographic review.
  Never present static review as proof of runtime behavior, fund safety, or security.

For instrumentation diagnoses, reconcile aggregate and nested XML counts with actual test cases, per-flavor exit codes and captured guest output. Preserve the initial evidence before any eligible retry.

When a parser has a finite allowlist, review allocations before validation as well as the accepted payload. Record which allocations the platform performs before application limits apply.

## 8. Git and review

### 8.1 Mandatory authorization

**Never run `git commit` (including `--amend`), `git push` (including `--force` and
`--force-with-lease`), create or publish tags, or use `gh`/GitHub API equivalents
without prior, explicit, unambiguous authorization from the human supervisor.**

Permission is scoped to the named operation and current task. Never carry
it over to a subsequent prompt. Silence, “continue” and “finish the project”
grant no authority. Honor a narrower scope or a later revocation.

- Authorization for a commit does **not** authorize a push. Each operation needs a
  separate, explicit approval for the approved scope.
- Do not delegate commit or push operations to a subagent, hook, script, or automation
  to bypass the restriction.
- Do not create or publish release tags without authorization.
- The main agent is responsible for preventing unauthorized indirect operations.

Before requesting authorization, stop and present:

1. a summary of the changes;
2. the modified/created files;
3. the verification results;
4. a proposed split into small, coherent commits;
5. the target branch and remote, if applicable;
6. the exact commands to be run.

Wait for the supervisor’s response. If no authorization is received, leave the changes
in the working tree, uncommitted and unpublished.

Work that remains allowed without authorization: analyzing the repository, creating
and editing files, fixing defects, reviewing diffs, inspecting history, running
`git status`/`git diff`, and preparing commit proposals.

### 8.2 Commit and review rules

- Use the Git identity already configured in the environment. Do not override
  `user.name` or `user.email`.
- Never add the agent as author, co-author, or `Co-authored-by` trailer.
- Make small, coherent, incremental commits when authorized.
- Do not commit build outputs, native archives, APKs, keystores, secrets, logs, or
  generated caches.
- Do not modify files outside the requested work. In particular, do not “clean up”
  unrelated copyright edits, formatting, or TODOs.
- Before finishing, review the diff for:
  - secret leakage and redaction;
  - profile leakage;
  - fail-open behavior;
  - changed public/JNI contracts;
  - missing string resources in all locales;
  - migration/format compatibility;
  - unrelated files.
