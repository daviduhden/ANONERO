---
name: documentation
description: "Use when writing, moving or reviewing documentation, changing agent guidance or checking the documentation impact of any implementation change."
---

# Documentation maintenance

## Scope and prerequisites

Read [AGENTS.md](../../../AGENTS.md), the nearest scoped instructions
and the [catalog](../../SKILLS.md). Apply the coordination procedure to
every prompt. Establish the baseline with Git inspection. Identify the
reader, question, implementation owner and existing inbound links.
Preserve upstream text, legal notices, attribution and historical evidence.

## Source and audience map

| Change | Sources to inspect | Review and update where affected |
| --- | --- | --- |
| First use, UI or workflow | Product source sets, navigation, resources, guards | [README.md](../../../README.md), [docs/user/getting-started.md](../../../docs/user/getting-started.md), [docs/user/features.md](../../../docs/user/features.md), task guides under `docs/user/` |
| Theme, navigation or accessibility | Route graph, state owners, windows, resources, stable UI APIs | [docs/architecture/design-system.md](../../../docs/architecture/design-system.md), [window matrix](../../../docs/development/validation.md#window-and-accessibility-coverage), Compose and localization skills |
| Visual identity, icons, themes or imagery | Branding masters/generator, app resources, design system | [branding/guidelines.md](../../../branding/guidelines.md), [branding/README.md](../../../branding/README.md), [provenance](../../../branding/licenses/provenance.md), design system and branding skill |
| Architecture or JNI | Kotlin declarations, C++ exports, CMake, adapters | [docs/architecture/overview.md](../../../docs/architecture/overview.md), interface reference, scoped instructions |
| Network, LWS or secrets | Transport policy, handler, wallet2 patches, persistence | [docs/architecture/network-transport.md](../../../docs/architecture/network-transport.md), [docs/architecture/light-wallet-server.md](../../../docs/architecture/light-wallet-server.md), [docs/security/threat-model.md](../../../docs/security/threat-model.md), user warnings |
| Versions, formats or dependencies | Gradle catalog and wrapper, gitlink, native build and patch scripts | [docs/architecture/dependencies.md](../../../docs/architecture/dependencies.md), compatibility guidance, notices, migration skill |
| Build, CI or distribution | Workflows, release checks, signing contract | [docs/build-and-release.md](../../../docs/build-and-release.md), [docs/development/ci.md](../../../docs/development/ci.md), [docs/development/github-security.md](../../../docs/development/github-security.md), workflow instructions |
| Operating rules and delegation | Root and scoped instructions, host capabilities, validator | [AGENTS.md](../../../AGENTS.md), [.agents/SKILLS.md](../../SKILLS.md), [.agents/skills/agent-coordination/SKILL.md](../agent-coordination/SKILL.md) |
| Release history or gaps | Manifest, tag, public assets, evidence tied to revision | [CHANGELOG.md](../../../CHANGELOG.md), [docs/reference/release-history.md](../../../docs/reference/release-history.md), [validation plan and device matrix](../../../docs/development/validation.md) |

## Procedure

1. Inventory tracked and untracked guides, source comments, templates,
   notices and instructions. Classify them by audience. Preserve product
   and development facts in [human documentation](../../../docs/README.md).
   Keep authorization rules, prompt handling and work restrictions in the agent guides.
   The main agent (the supervisor) updates the [persistent register](../../TASKS.md)
   with scope, ownership and unresolved evidence. Workers report changes
   without writing to that file. If the task forbids file writes, keep the
   register in session and report the restriction. Preserve outcomes without transcripts.
2. Trace user steps to actual labels, permissions, build variants, error
   paths and recovery behavior. Explain irreversible steps before action.
   Match published instructions to the release tag with read-only
   `git show TAG:path` and verify publication separately. Compare the
   current graph, callbacks and manifests to that tag. Label source-only
   features, proposals and unverified device or network behavior. Preserve
   version-specific history.
3. Give each procedure one home. Link from adjacent guides. Retain
   discovery paths and check script dependencies before moving a file.
   Use US English, clear headings, short paragraphs and approximately
   72 columns where practical. Keep commands, links and tables usable.
   Use descriptive links in human guides. In the skill catalog use the
   repository path as the link label to aid discovery.
4. Review the index, root and scoped instructions, catalog and each
   matching skill. For new skills match the directory name to the YAML
   name, supply a precise description and retain the maintenance heading.
   Document scope, files, prerequisites, steps, pitfalls, checks and exit
   criteria. Keep common constraints in the root contract.

## Check a move before deleting the original

Search hidden paths, source comments, release templates, notices and
test fixtures for each old path. The signing regression reads
`docs/android-release-signing.md` and parses the certificate table.
Build comments and packaged credits reference `docs/build-and-release.md`.
The root NOTICE refers to `docs/architecture/dependencies.md`. Keep these
contracts intact. Move inbound references and rebase outgoing paths
together. Inspect fragment targets and paths inside backticks separately
from AK003. It only inspects recognized instruction files. Check public
guides and supporting files in `.agents/` independently. Never edit
legal notices to simplify a move.

For relevant changes, review the guides, root and scoped AGENTS files,
SKILLS.md and matching skills, architecture, build instructions, pins,
compatibility, threat model, validation plan and changelog. Update only
facts that changed. Stale affected guidance blocks completion.

## Common failures and acceptance

A verified tag alone cannot establish publication. A successful emulator
job cannot establish physical compatibility. Avoid copying versions from
an earlier release or presenting a planned screen as available. Do not
copy secrets, incident logs, conversations or temporary checklists.

Check all relative paths, anchors, case, moved references and Markdown
tables, including new files. Review the complete diff, whitespace and
working tree. Obtain independent review of safety claims and navigation.
Do not finish with stale guidance or a missing link.

## Maintenance & Continuous Learning

Run `python3 scripts/validate-agent-knowledge.py --scope worktree` and
`git diff --check`. Review AK004 for semantic relevance. The
[validation contract](../../validation.md) requires substantive instruction
updates for project changes. If no reusable guidance changed, report the
gate conflict instead of manufacturing edits or bypassing the check.
Update this map and the catalog when a topic moves or a new boundary
appears. Record only reusable lessons.

## Inventory boundaries

- Users enter through the root README, the documentation index, the
  feature and setup guides, task guides and glossary. The signer check
  also serves installers. Keep custody instructions under their own heading.
- Developers use CONTRIBUTING, CODE_OF_CONDUCT, the development, build
  and CI guides. Architecture, the threat model, GitHub security and
  patch notes are shared technical references. Keep adjacent KDoc and C++
  comments with the code they explain. Flag stale comments separately
  when a task excludes source edits.
- The private reporting policy stays in `.github/SECURITY.md`. Check the
  issue template contact link against that policy. The release workflow
  consumes `.github/release-notes.md`. Keep that file for the named version.
- Preserve published changes and relevant historical evidence. Keep
  future scenarios and outstanding gates in the validation plan.
  Merge obsolete copies into the owning page after tracing inbound links.
- Operational instructions belong in root and directory AGENTS files
  and this tree. Preserve license texts, NOTICE, packaged credits and
  upstream documents separately from editorial changes.
