# Agent Knowledge Validation

Use Python 3.11 or later and Git. The validator uses the standard library.
The [implementation](../scripts/validate-agent-knowledge.py) defines
the supported subset of contract 1.0.0 and report schema 1.0.
Run these examples from the repository root.

```sh
python3 scripts/validate-agent-knowledge.py --scope worktree
python3 scripts/validate-agent-knowledge.py --scope range --base BASE --head HEAD
python3 scripts/validate-agent-knowledge.py --scope worktree --format json
```

The validator finds the Git root from its working directory. Worktree
mode compares HEAD with the combined staged and unstaged state. It
includes untracked nonignored files, deletions and both sides of moves.
Range mode reads the selected head commit's files and configuration
and compares that commit to the merge base. Missing revisions or an
unborn branch cause execution errors. The validator edits no files.

| Rule | Check |
| --- | --- |
| AK001 | Project changes require a substantive instruction or skill update. Only the validator script and its regression module are exempt. |
| AK002 | Nonempty instruction files, required maintenance headings, skill name matching its directory and nonempty description. Frontmatter is inspected as simple single-line fields, not parsed as full YAML. |
| AK003 | In recognized instruction files, relative Markdown links and reference definitions must resolve inside the snapshot. Schemes, fragments and paths in inline code are outside this check. |
| AK004 | Reject cosmetic updates and request human review of substantive updates. Count added and removed normalized lines in each surviving or new file. Together they need at least 24 ASCII letters or digits and, by default, one changed line. Headings, blank lines, recognized date fields and unchanged normalized lines do not count. Deleted files cannot supply updates. |
| AK005 | Invalid configuration, Git state or execution. |
| AK006 | Warn about exact duplicate files and single-line directly opposed must/shall directives. This is not semantic contradiction analysis. |

Recognized names include AGENTS.md, AGENT.md, SKILL.md, SKILLS.md, CLAUDE.md,
GEMINI.md, copilot-instructions.md, .cursorrules, .windsurfrules and files ending
in .agent.md, .instructions.md or .mdc. Root AGENTS.md requires
`Continuous Agent & Skills Maintenance`; skills require
`Maintenance & Continuous Learning`.

A directory name alone does not classify an instruction. In this
checkout, `AGENTS.md`, `SKILLS.md` and the fifteen `SKILL.md` files
are recognized by name. Supporting files such as [TASKS.md](TASKS.md),
this guide and `docs/` pages count as project files. Check their links,
anchors and consistency separately. A register edit alone cannot
satisfy AK001. Inspect AK004 against the actual changed behavior even
if the command exits successfully.

Exit code 0 allows warnings. Code 1 reports a policy failure. Code 2
reports an execution or configuration error. Text output includes `[STATUS] AKnnn` and
summary counts. JSON contains `schema_version`, `contract_version`, `status`,
`summary` (errors/warnings counts), `checks`, `errors`, and `warnings`. Each check
contains `rule_id`, `status`, `message`, `files`, and `remediation` (null if absent).
Argument syntax errors use argparse's stderr diagnostic and exit 2.

## Optional configuration

`.agent-knowledge-validator.toml` supports only `[validator]` with mandatory
`contract_version = "1.0.0"` and these optional keys:

- `exclude_paths`: list of relative fnmatch globs exempt from AK001 only. Document
  any exclusion in AGENTS.md. No repository exclusions are currently configured.
- `instruction_globs`: list of additional relative instruction globs.
- `minimum_changed_lines`: integer from 1 to 1000.
- `required_headings` and `required_phrases`: tables mapping relative instruction
  paths to lists of required strings.

Unknown keys, absolute paths and parent traversal are rejected.
Unsupported keys include `strict_text`, `skill_reference_prefixes`
and `inline_path_checks`. Python fnmatch semantics apply. Asterisks
can cross path separators. Configuration cannot disable AK002–AK006
or execute commands.

## Maintenance and evidence

Review the relevant instructions after each implementation change. Preserve lessons
about failure causes, boundaries and verification. Avoid filler.
Update this contract and the CI-only regression module when behavior changes.

The [regression module](../scripts/tests/test_agent_knowledge.py) runs
only in authorized CI. The corresponding suite command is

```sh
python3 -m unittest discover -s scripts/tests -p 'test_agent_knowledge.py'
```

The manual `.github/workflows/agent-knowledge-validation.yml` runs this regression
module and worktree validation behind the owner gate. Its optional `base` input
additionally validates a committed range against the dispatched SHA using full history.
Without `base`, a clean checkout cannot assess whether committed project changes
included a knowledge update. Local execution of the
validator is static analysis. Regression tests remain CI-only under
[AGENTS.md §5](../AGENTS.md#5-build-test-and-evidence-policy).

The tool reads repository instructions and local Git objects. It makes
no network requests and handles no wallet data. Its output includes repository paths and policy
text. Textual checks do not prove instruction relevance, runtime correctness,
anonymity, privacy or security. Multiline directives, complex Markdown and YAML,
submodule contents and general semantic contradictions require human review.
