---
name: static-analysis
description: "Use for read-only source review, regression diagnosis, reference and symbol checks, JNI, localization, manifests, compatibility, security, CI evidence and final diff review."
---

# Static analysis and audits

## When to use

Use for a read-only audit, regression, suspected leak or unused path.
Check references, JNI, localization, the manifest, dependencies or
formats. Apply [coordination](../agent-coordination/SKILL.md) to
multi-stage and delegated work. Static inspection cannot establish
runtime success, fund safety or cryptographic security.

## Hard constraints

- Follow the [static-only policy](../../../AGENTS.md#5-build-test-and-evidence-policy).
  Never build or test locally. Never install dependencies for a check.
- Keep source, private logs, credentials and wallet data local. Do not
  upload them for analysis.
- Use read-only Git inspection, `rg`, `find`, `file`, Python static
  scripts, XML, TOML and JSON parsing, `bash -n` and `git diff --check`
  within the assigned scope.
- Use the safe loader if PyYAML is already installed. Otherwise,
  inspect YAML manually and identify the remaining uncertainty.

## Read first

Read the [evidence policy](../../verification.md) and check the
[task register](../../TASKS.md) for previous findings. Select the
relevant source and guard for the change.

| Boundary | Compare |
| --- | --- |
| App behavior | [Product roles](../../../docs/user/features.md), route and resource callers, `app/src/main/AndroidManifest.xml`, `app/build.gradle.kts` |
| Build and dependencies | [Input map](../../../docs/architecture/dependencies.md#find-the-source-of-a-version), `gradle/libs.versions.toml`, native inputs and `.github/dependabot.yml` |
| Checks and history | [Tests](../../../.github/workflows/test.yml), [CI diagnosis](../../../docs/development/ci.md) and the [guard scripts](../../../scripts/) |
| Repository controls | [Security reporting](../../../.github/SECURITY.md) and [repository settings](../../../docs/development/github-security.md) |

## Audit procedure

1. Record scope, exact `HEAD`, staged and unstaged changes, untracked
   files and which checks the task permits. Identify entry points,
   persisted data, secrets, network paths and CI jobs.
2. Follow the [diagnosis procedure](../../verification.md#diagnose-and-report-findings).
   For each failure or warning, connect a cause, related occurrences,
   fix and regression to the exact commit and attempt. Inspect skipped
   and canceled stages, retained reports and successful attempts.
   Separate runner and tool diagnostics from project warnings. Record
   unavailable evidence and keep private incident data out of Git.
3. Check declarations, implementations, callers and equivalent paths
   across both flavors. For Kotlin, trace helper imports, `by inject`
   delegates, nullable preferences and locals removed in refactors.
   Check root build scripts independently. Review aliases, operators,
   delegates and extension resolution before removing an import. Treat
   project compiler warnings reported as `w:` diagnostics and Android
   Lint warnings as release defects: fix the cause or a stale test
   expectation instead of suppressing them. Separate third-party
   native/build warnings from project-owned source before reporting.
4. Choose relevant [static checks](#useful-static-checks). Read their
   implementation first. Parse affected manifests, resources and
   dependency files independently of the textual guards.
5. For each [wallet safeguard](../../wallet-safety.md), locate the
   enforcing code or record a gap. Trace both success and failure.
   Inspect these patterns especially carefully.
   - Secrets in logs, preferences, intents, clipboard, notifications
     or fixtures. New trackers, analytics and persistent identifiers.
   - Cleartext, requests outside wallet2, external DNS, redirects,
     retries, silent fallback and `setTrustedDaemon(true)` in LWS.
   - Floating-point amounts, `getAmountFromDouble`, unchecked JNI
     strings, arrays, handles and partial snapshots.
   - Profile cross-reads, `allowBackup`, component exports, new
     permissions and disabled CI checks.
6. Reconcile backup versions, PINs, `.premigrate` recovery, JNI
   signatures, Monero patches, API floor and ABIs with the
   [compatibility procedure](../compatibility-migrations/SKILL.md).
7. Check every path, symbol, resource and command in a finding. Review
   the complete diff, including nontracked files. Label confirmed
   static facts, inferences and remaining runtime uncertainty
   separately. Include the relevant CI or device check.

## Trace regressions past the first failure

Compare a successful run with the first affected attempt and inspect
the intervening commits. For example, a failed AndroidTest assembly
leaves no device verdict. Check DEX-compatible method names, paired
manifest targets, emulator readiness and per-flavor XML and exit files
before proposing another run. A retry can uncover a different error
on the same commit.

Check the dependency graph in [Tests](../../../.github/workflows/test.yml)
and [Release](../../../.github/workflows/release.yml). Track each later
stage as executed, failed, skipped or unverified. Inspect equivalent
paths for both products. Trace native collection through CMake, JNI
exports, APK layouts and signer inputs. Keep observed failures separate
from predictions. Add a regression for each confirmed pattern when
code changes are in scope. Recheck all affected stages statically and
use [CI diagnostics](../../../docs/development/ci.md) for evidence requirements.

### A guard reports a stale pattern

Compare the rule with the actual caller, callee and the last working
revision. A source change can move a required check, obscure a real
omission or alter the guard's parser input. Record the specific result,
the protected invariant and any independent evidence. A narrow match
does not establish runtime behavior. If code edits are permitted, fix
the cause and add positive and negative fixtures without weakening the
invariant. Otherwise report the blocked repair to the main agent for
the [task register](../../TASKS.md). Never mark a failure passed by inspection.

## Findings template

```
Finding: <short title>
Severity: critical | high | medium | low | informational
Confidence: high | medium | low
Evidence: <file:line> <quoted fact>
Impact: <what can go wrong, for whom>
Fix: <specific change>
Verification: <CI job / test / device check still required>
```

## Useful static checks

```sh
python3 scripts/check-jni-contract.py
python3 scripts/check-i18n.py
python3 scripts/check-anonymity-boundaries.py
python3 scripts/check-native-diagnostics.py
python3 scripts/check-kotlin-cancellation.py
python3 scripts/sync-release-test-jobs.py --check
python3 scripts/validate-agent-knowledge.py --scope worktree
python3 - <<'PY'
import ast
from pathlib import Path
for directory in ("scripts", ".github/scripts"):
    for path in Path(directory).rglob("*.py"):
        ast.parse(path.read_text(encoding="utf-8"), filename=str(path))
PY
bash -n external-libs/build.sh
bash -n external-libs/patches/apply.sh
git diff --check
git status --short
find app/src -name '*.java'
grep -rn "usesCleartextTraffic\|allowBackup\|exported=" app/src/main/AndroidManifest.xml
grep -rn "getAmountFromDouble\|toDouble()" app/src/main/java/dev/uhden
grep -rn "setTrustedDaemon" app/src/main/java/dev/uhden
grep -rn "getSecretViewKey\|getSecretSpendKey\|getSeed" app/src/main/java/dev/uhden
```

Inspect workflow triggers, action pins and repository configuration
with installed tools when permitted. Run all available repository
linters after every change, not only on release commits. Keep
formatting-only edits separate from behavioral changes so review and
CI evidence stay attributable.

| Language or scope | Read-only check |
| --- | --- |
| Kotlin and Gradle scripts | `ktlint` on `app/src/**/*.kt` and the Gradle `.kts` files |
| Project C++ | `clang-format --dry-run --Werror` on `app/src/main/cpp/` and `external-libs/lws/` |
| Python | `ruff check --no-cache scripts .github/scripts` and `ruff format --check --no-cache scripts .github/scripts` |
| Shell | `shfmt -d` and `shellcheck` on tracked project `.sh` files |
| Workflows | `yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml`, `actionlint .github/workflows/*.yml`, and `zizmor --offline --format plain .github/workflows` |

```sh
yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml
actionlint .github/workflows/*.yml
zizmor --offline --format plain .github/workflows
grep -rnE '^  (push|pull_request|pull_request_target|schedule|release|workflow_run|repository_dispatch):' .github/workflows/
grep -rn "uses:" .github/workflows/*.yml
```

Inspect each external action reference for a full 40-character commit pin.
Check local relative actions separately. A text search cannot prove YAML semantics.

Use the [read-only inspection procedure](../../../docs/development/github-security.md#inspect-controls-without-changing-them)
within the assigned scope. Label evidence with the date and revision.
Local files cannot establish which protections are active on GitHub.
Do not upload SARIF, dismiss alerts or change remote controls without
explicit authorization. Check the owner and repository in
[SECURITY.md](../../../.github/SECURITY.md) and the
[issue contact](../../../.github/ISSUE_TEMPLATE/config.yml).
Match Dependabot ecosystems to real manifests.

## Completion criteria

- [ ] Scope, HEAD, and dirty state recorded.
- [ ] Every finding has file:line evidence and a confidence level.
- [ ] Runtime/cryptographic claims are marked unverified.
- [ ] GitHub security claims distinguish local files, read-only remote snapshots, and
      pending owner/merge validation.
- [ ] References and paths are real; Markdown links resolve from their file location.
- [ ] No build/test was run.
- [ ] Limitations and recommended CI verification are explicit.

## Limits of the checks

| Check | Inspect separately |
| --- | --- |
| JNI and cancellation | Compare native types, four model constructors and four callbacks. Generated descriptors, execution on both ABIs and coroutine completion require CI. |
| Diagnostics and anonymity | Review comment-stripped adapter code, allowlisted patch additions, permissions, exports, backup rules, FileProvider paths, lock semantics, transactions, preferences and wipe controls. Text matching cannot prove routing or native lifetime. |
| Localization | Inspect every `strings*.xml` catalog and mandatory `strings.xml`. Check references, hardcoded UI text, format and plural compatibility. A missing identifier can appear at many call sites. |
| Release synchronization | Check the generated jobs, owner gate, permissions, caches, signing and draft staging. An unchanged shared block cannot prove release eligibility. |
| Documentation | Review relative links, fragments and code spans, including new files. Inspect AK004 manually. A range check reads the committed head. Worktree changes cannot satisfy that range. |

The checker regressions under `scripts/tests/` run only in authorized CI.
Use the [documentation skill](../documentation/SKILL.md) for prose,
navigation and instruction maintenance.

## Comment-only changes

A documentation assignment does not authorize edits to Kotlin, C++,
scripts, workflows, resources or manifests. Check permission for the
containing file before changing a comment. If writes are out of
scope, report discrepancies with their source locations.

When edits are allowed, inspect the index and worktree first. Review
raw strings, heredocs, YAML block scalars, Make recipes and preprocessor
continuations. Preserve directives, legal headers and generated markers.
Compare parsed Python syntax, TOML values, workflow YAML, embedded
scripts, XML and resource text as applicable. To check workflow
synchronization, use only
`python3 scripts/sync-release-test-jobs.py --check`. The script
requires an explicit mode. Only `--write` changes the workflow.
Report the limits of each comparison. Build and device behavior
still require separate evidence.

## Maintenance & Continuous Learning

Keep example commands read-only and scoped. Check each option against its
actual tool and report unavailable evidence separately from failed checks.

Review the [regression scenarios](../../../docs/development/validation.md)
and apply the [documentation procedure](../documentation/SKILL.md).
