---
name: static-analysis
description: "Use when asked to audit, review, or validate ANONERO without compiling or running tests: reference and symbol checks, JNI parity, localization, manifest and dependency review, secret scans, compatibility analysis, or diff review."
---

# Static analysis and audits

## When to use

- A review or audit request where builds/tests are prohibited.
- Checking references, JNI contract, i18n, manifest, dependencies, or formats.
- Investigating a suspected regression, leak, or dead code path.
- Producing an evidence-backed findings report.
- Coordinating a multi-phase or delegated audit through `agent-coordination`.

Do not use to claim runtime success, fund safety, or cryptographic proof.

## Hard constraints

- Never run `./gradlew`, `make`, `cmake`, `docker`/`podman`, `adb`, an emulator, or
  any project build/test.
- Never install dependencies to run a check.
- Never exfiltrate source, logs, keys, or wallet data.
- Allowed: reading, `git`, `grep`/`rg`, `find`, `file`, `python3` static scripts,
  XML/TOML/JSON parsing with the standard
  library, `bash -n`, `git diff --check`.
- Optional YAML parsing only if PyYAML is already installed. If not, inspect
  manually and say so.

## Read first

- `AGENTS.md`
- `.agents/skills/agent-coordination/SKILL.md` for initial parallel review and the final handoff
- `docs/user/features.md`
- `docs/architecture/dependencies.md`
- `docs/development/github-security.md`
- `.github/SECURITY.md`
- `.github/dependabot.yml`
- `docs/development/ci.md`
- `scripts/check-jni-contract.py`
- `scripts/check-native-diagnostics.py`
- `scripts/check-i18n.py`
- `app/build.gradle.kts`
- `gradle/libs.versions.toml`
- `app/src/main/AndroidManifest.xml`
- `.github/workflows/test.yml`

## Audit procedure

1. **Define scope.** List the directories, commits, and questions. Record the exact
   `HEAD` and dirty state.
2. **Build an inventory.** Files, languages, entry points, persistence, network,
   secrets, CI.
3. **Inventory every diagnosis.** For each compile error, warning, test failure, crash,
   JNI/sanitizer diagnostic, or historical CI failure, record the run/commit, root cause,
   related files, equivalent patterns, fix, and regression check in a private incident report. Read logs
   and retained reports from successful and cancelled runs as well. Bind evidence to the tested SHA. Parse
   retained reports for failures, errors and skips, and distinguish runner
   cancellation from a test failure. Separate build warnings
   from external tool diagnostics, and mark evidence gaps explicitly when artifacts expire.
4. **Search for the pattern, not only the line.** Review declarations, definitions,
   consumers, tests, and the same design in other components. A single fixed warning does
   not close the audit. For Kotlin type/import failures, inspect every call site of the
   affected helper, every `by inject(...)` import, preference reads that return nullable
   values, and locals removed by a refactor; these usually have sibling occurrences.
   Check imports across Kotlin sources and root build scripts separately.
   Before removing an apparently unused import, account for aliases, implicit
   operators, delegates and extension resolution. Inspect the diff for changes
   outside the import block and leave variant compilation to CI.
5. **Establish the baseline.** Run only allowed static checks:
   - `python3 scripts/check-jni-contract.py`
   - `python3 scripts/check-i18n.py`
   - `git diff --check`
   - manifest/resource/dependency parsing.
6. **Trace invariants.** Use the root anonymity, privacy, and security invariants and the
   relevant skill as the checklist. For each, find the enforcing code or state clearly
   that it is absent.
7. **Search for high-risk patterns.**
   - secrets in logs, prefs, intents, clipboard, notifications, tests;
   - new persistent identifiers, analytics, tracking, or correlation surfaces;
   - cleartext/network clients outside wallet2 or paths that bypass the selected transport;
   - DNS resolution before the proxy, redirects, retries, or silent fallback;
   - `setTrustedDaemon(true)` in LWS paths;
   - `Double`/`getAmountFromDouble` for new amounts;
   - unchecked JNI strings/arrays/handles;
   - profile cross-reads;
   - `allowBackup`, exported components, new permissions;
   - disabled security checks in workflows.
8. **Check compatibility.** Backup versions, legacy PIN, `.premigrate`, JNI
   signatures, Monero pin/patches, minSdk, ABIs.
9. **Verify references.** Every path, symbol, resource, and command cited in a report
   must exist. Use `rg -n` and file existence checks.
10. **Classify evidence and severity.** Separate verified static, inferred, and
   unverified. Do not inflate confidence.
11. **Write actionable findings.** Each finding: file:line, what is wrong, impact,
   confidence, recommended fix, and the CI check that would confirm it.
12. **State limitations.** No runtime, device, network, or side-channel proof.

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

GitHub security configuration checks:

```sh
yamllint -c .yamllint .github/workflows/*.yml .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml
actionlint .github/workflows/*.yml
zizmor --offline --format plain .github/workflows
grep -rnE '^  (push|pull_request|pull_request_target|schedule|release|workflow_run|repository_dispatch):' .github/workflows/
grep -rn "uses:" .github/workflows/*.yml
```

Inspect each external action reference for a full 40-character commit pin.
Check local relative actions separately. A text search cannot prove YAML semantics.

Read-only GitHub API inspection (never mutate remote state, upload SARIF, or dismiss
alerts without explicit authorization) may verify PVR, Dependabot, CodeQL, secret
scanning, Actions permissions, rulesets, and alerts. Treat remote results as snapshot
evidence tied to the date and commit; local files do not prove remote enablement.
Check that .github/SECURITY.md links to the real owner/repository URL, `.github/ISSUE_TEMPLATE/config.yml`
does not invite public vulnerability reports, and Dependabot ecosystems match actual
manifests rather than artificial files.

## Completion criteria

- [ ] Scope, HEAD, and dirty state recorded.
- [ ] Every finding has file:line evidence and a confidence level.
- [ ] Runtime/cryptographic claims are marked unverified.
- [ ] GitHub security claims distinguish local files, read-only remote snapshots, and
      pending owner/merge validation.
- [ ] References and paths are real; Markdown links resolve from their file location.
- [ ] No build/test was run.
- [ ] Limitations and recommended CI verification are explicit.


For every new feature ask what information it reveals, which identities/connections/
activities it links, and how to reduce exposure without harming fund safety. Run the
allowed source guards `python3 scripts/check-native-diagnostics.py` and
`python3 scripts/check-anonymity-boundaries.py`. Review narrow textual guards alongside
code; they do not prove packet routing, concurrency or native correctness. The native
diagnostic guard scans all applied patch additions with reviewed allowlists and
comment-stripped adapter code; the anonymity guard also validates manifest permissions,
exported components, backup exclusions, FileProvider paths, `FLAG_SECURE`, lock-overlay
semantics and the new transaction/preference/wipe boundaries. The release synchronizer
validates exact shared jobs, authorization dependencies, permissions, cache policy and
build/publish gates; its negative tests run only in CI.


Also run `python3 scripts/check-kotlin-cancellation.py` and
`python3 scripts/sync-release-test-jobs.py --check` as allowed source checks. Constructor
contracts cover native source types, four model constructors and four callbacks.
Generated descriptors still require CI. i18n discovers
all strings*.xml feature catalogs while keeping strings.xml mandatory, rejects missing
locale keys/plurals/quantities, placeholder or printf-format mismatches, possible
untranslated English prose, unresolved `R.string`/`@string` references, unsupported
locale directories, and hardcoded Kotlin/notification/XML UI prose. Static-checker
regressions under scripts/tests execute only in CI, not locally.

For instruction maintenance, use `python3 scripts/validate-agent-knowledge.py --scope worktree`
and review AK004 warnings against the actual change. Range mode validates the committed
head snapshot; local instruction edits cannot satisfy a committed-range review.
The regression module `scripts/tests/test_agent_knowledge.py` runs only in CI.

For prose and navigation, also follow the [documentation skill](../documentation/SKILL.md).

## Comment-only changes

Start from the index and worktree status so existing edits can be distinguished from
documentation changes. Review every diff hunk for syntax-sensitive contexts such as
raw strings, shell heredocs, YAML block scalars, Make recipes, and C++ preprocessor
continuations. Preserve directives, legal headers, and generated block markers.
Where possible, compare parsed content before and after (for example Python ASTs,
TOML values, workflow YAML including embedded scripts, and XML including resource
text). Use the release synchronizer to confirm that workflow comments outside the
shared block preserve its source-of-truth relationship. Static equivalence checks
cover the parsers and sources inspected. Build and device behavior still require CI.

## Maintenance & Continuous Learning

Keep example commands read-only and scoped. Check each option against its
actual tool and report unavailable evidence separately from failed checks.

Review the [regression scenarios](../../../docs/development/validation.md)
and apply the [documentation procedure](../documentation/SKILL.md).
