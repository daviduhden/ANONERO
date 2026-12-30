# Verification and change control

Use this guide with the [root policy](../AGENTS.md). Choose checks
within the current assignment. Local permission to inspect a file or
write a test grants no permission to execute a test or publish a change.

## 5. Build, test, and evidence policy

### Decide what is authorized

| Operation | Boundary |
| --- | --- |
| Read existing results | Inspect with `gh workflow list`, `gh run list` and `gh run view ID --attempt N`. Inspect logs with `--log` if needed. Avoid printing secrets or copying unredacted logs. Match the ref, SHA, attempt and job. |
| Follow a run | Use `gh run watch ID` only when following is in scope. Honor a request to stop after dispatch without polling. |
| Start or mutate CI | Only the main agent may act. Require explicit permission for each dispatch, rerun, cancellation or approval. A rerun uses the original revision. |
| Sign, stage or publish | Require separate authority for each operation and the [distribution checks](skills/releases/SKILL.md). Inspect effects before dispatch. The Release workflow can sign even with draft staging disabled. |
| Change repository controls | Require specific owner approval for each change. Keep [GitHub security guidance](../docs/development/github-security.md) synchronized. |

### Local checks and CI evidence

Only static analysis is allowed locally. Never compile, run tests, invoke
Gradle, make, CMake, Ninja, Docker, Podman, adb, emulators or project
builds. Authorized GitHub Actions provides build and automated test
evidence. Record physical device results separately.

- Inspect source and Git history, search with `rg`, parse manifests
  and configuration, use `bash -n` and run relevant read-only static
  scripts. Check the [static analysis procedure](skills/static-analysis/SKILL.md)
  before invoking a script. A script that builds or runs a regression
  suite is outside local scope.
- Use installed tools in read-only mode. Examples include `ktlint`,
  `clang-format --dry-run --Werror`, `ruff check --no-cache`,
  `ruff format --check --no-cache`, `shfmt -d`, `shellcheck`,
  `yamllint`, `zizmor --offline` and `actionlint`. Respect
  `.editorconfig`, `.clang-format`, `.yamllint` and `pyproject.toml`.
  Never reformat vendored code or silence a failing check.
- Keep every checked-in workflow manual via `workflow_dispatch`.
  Review the [job map](../docs/build-and-release.md#manual-ci) and
  [workflow instructions](../.github/workflows/AGENTS.md). Keep Release's
  required test jobs synchronized. Do not introduce callable workflows.
  Distinguish GitHub-managed services from repository triggers.
- Align private reporting, issue contacts, Dependabot, manual dependency
  review, default CodeQL, secret scanning and branch or environment
  protections with the [security controls](../docs/development/github-security.md).
  Never replace default CodeQL with a conflicting advanced setup or
  dismiss alerts merely to pass a gate.

### Diagnose and report findings

1. Inspect relevant successes, failures, cancellations and skipped
   stages. Bind evidence to commit, ref, workflow, attempt, producer job,
   product, variant and ABI as applicable. Record expired, missing or
   inaccessible reports separately from failed tests.
2. Trace the first relevant diagnostic to project code, configuration,
   a dependency or the runner. Include compiler warnings, sanitizer
   reports and JNI failures in successful jobs. Compare requested and
   resolved tools before claiming a warning was fixed.
3. Search related declarations, callers and equivalent patterns. For a
   Kotlin import or type error inspect injected dependencies, nullable
   preferences and removed locals across both products. For a bounded
   parser trace allocations before validation, including platform work.
4. Preserve first-attempt evidence before any authorized retry. Reconcile
   aggregate and nested XML counts with individual cases, per-flavor exit
   codes and guest output. Require a report for each expected variant
   before attributing results. Inspect later stages after a failure.
5. Where changes are in scope, fix the cause, preserve fail-closed
   behavior and add a regression or static guard. Never use blanket
   suppressions, `continue-on-error`, `|| true` or a removed check to
   make a failure disappear. Recheck all dependent stages.
6. Keep private incident evidence outside the repository. Record the
   reusable failure pattern and recovery steps in
   [CI troubleshooting](../docs/development/ci.md) when relevant.
   Put unresolved work and evidence limits in [TASKS.md](TASKS.md).

Distinguish observations from source or static checks, inferences,
prepared tests, actual runs and unresolved evidence. No static result
proves runtime correctness, security, fund safety or anonymity.

## 8. Git and review

### 8.1 Mandatory authorization

Never commit, amend, push, create or publish a tag, stage a draft or
publish a release without prior explicit approval from the user for
that operation and task. Commit approval does not cover a push.
A new task, silence,
available credentials or an instruction to continue grants no rights.
Honor narrower scope and revocation immediately.

Only the main agent may carry out authorized Git or remote writes.
Supervising workers grants no authority to approve those operations.
Prevent indirect writes through hooks, scripts, workers, API clients
or automation. Work on `main`. Never force-push, rewrite published
history, move a published tag or create release branches.

When an operation needs approval, identify the reason and provide
the change summary, affected files, verification results, proposed
small thematic commits, target branch and remote where applicable,
and exact commands without credentials. Wait for explicit approval
before the dependent action. Continue independent authorized work.
Without approval, leave the changes uncommitted and unpublished.

### 8.2 Commit and review rules

- Use the configured Git identity without overriding `user.name` or
  `user.email`. Write US English messages. Never credit an agent as
  author, coauthor or in a `Co-authored-by` trailer.
- Include only the reviewed change. Exclude secrets, keystores, logs,
  APKs, native archives, generated caches and build outputs. Preserve
  unrelated work, authorship, notices, formatting and open tasks.
- Review status, the complete diff, untracked files and any generated
  artifacts after writers stop. Check redaction, profile isolation,
  failure behavior, public and JNI contracts, resources in every locale,
  migration safety and version compatibility. Run the
  [knowledge validator](validation.md), inspect AK004, check whitespace
  and complete the [coordination gate](skills/agent-coordination/SKILL.md#mandatory-synchronization-barrier).
