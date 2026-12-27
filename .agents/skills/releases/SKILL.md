---
name: releases
description: "Review Android version changes, tag provenance, protected signing, draft custody and public distribution for ANON and NERO. This procedure grants no authority to write."
---

# Android version and distribution review

## When to use

Select this procedure for a version bump, upgrade compatibility review,
tag, release run, signing decision, draft inspection or publication.
Use [GitHub Actions](../github-actions/SKILL.md) for workflow mechanics
and [compatibility](../compatibility-migrations/SKILL.md) for upgrades.

## Read first

Read [authorization](../../../AGENTS.md#81-mandatory-authorization),
[workflow rules](../../../.github/workflows/AGENTS.md) and the human
[distribution procedure](../../../docs/build-and-release.md). Compare
the [signer record](../../../docs/android-release-signing.md) with the
previous package, the protected environment and the independent pin.
Never request private keys, passwords or keystore contents.

Record the requested operation, version, commit, prior distribution and
evidence gaps. An owner check in CI is independent of task permission.
Only the main agent may perform explicitly authorized writes. Keep review
read-only unless the user authorized that specific operation in this task.
A version change does not authorize committing it, pushing it, tagging,
dispatching, signing, approving a deployment, staging or publishing.

## Procedure

1. Read both Android version fields in `app/build.gradle.kts`. Compare
   the code with each previously distributed package. Check package IDs,
   signer continuity, ABI support and upgrade evidence for both products.
   Stop if either product would lose access to its installed data.
2. Match the complete version with the gates in
   [release.yml](../../../.github/workflows/release.yml), release
   regression fixtures, draft metadata, [notes](../../../.github/release-notes.md)
   and [changelog](../../../CHANGELOG.md). Keep each release note
   paragraph or list item on one source line for GitHub rendering.
   A stable-only gate rejects prereleases. Never shorten a version to
   make a tag match or reuse an earlier code for different binaries.
3. Check effective tag rules and the three main-only environments. Use
   immutable annotated `v<SemVer>` tags on main. Verify the tag object
   type and dereferenced commit in both checkouts. Annotation alone
   cannot establish a trusted tag signature. Treat tag creation and
   tag push as separate writes. Never create a release branch.
4. Compare the selected main commit, tag target, dispatched SHA and
   native manifest. Stop if main advanced or the version already shipped.
   Each flavor must pass the required suite including instrumentation
   before its production signer runs. Verify each deployment separately.
   Keep the unsigned build and two signing environments isolated.
5. Follow the [artifact checks](../../../.github/workflows/AGENTS.md#4-release-invariants).
   Trace each download to its producer run, attempt and digest. A partial
   rerun may use earlier producer attempts. Check SDK targets, ELF
   architectures and library inventory on both sides of signing. Verify
   the two public keys and certificates are distinct, compare aliases
   byte for byte and independently verify the complete checksum list.
6. Treat `publish=true` as a request to stage a private draft. Verify
   its ID, tag, release flags, notes, file names and server digests
   against that run. Require separate publication authorization for
   this exact draft, even if supplied in advance. Verify the device,
   upgrade, legal and distribution checks before any public release.
   Publish only the verified draft without rebuilding or re-signing.

## Static checks and failure modes

Use read-only inspection as appropriate. These commands do not build,
dispatch or change a release.

```sh
git status -sb
git log -1 --format=%H
git tag --list 'v*'
gh release list --exclude-drafts
python3 scripts/sync-release-test-jobs.py --check
git diff --check
```

For a known tag, inspect its object with `git cat-file -t refs/tags/TAG`
and its target with `git rev-parse 'refs/tags/TAG^{}'` after substituting
the exact name. Check public assets with `gh release view TAG`. Distinguish
a missing local object from a missing remote tag. A preexisting draft,
unexpected asset, missing digest or mismatched ref blocks distribution.
Preserve the evidence. Never overwrite an asset, move a published tag,
change a pin to match a failure or infer approval from a successful job.

## Completion criteria

Report version, SHA, tag status, exact run and attempt, per-app evidence,
remaining gates and the last authorized operation actually completed.
Distinguish source, unsigned outputs, signed artifacts, verified draft and
public assets. Record an unavailable check as unverified. A blocked
publication can still yield a complete read-only review.

## Maintenance & Continuous Learning

Update the workflow contract, human signing and release guides, affected
fixtures, release notes, change history and [catalog](../../SKILLS.md)
when their facts change. Record dated release evidence apart from open
device checks. Follow the [documentation procedure](../documentation/SKILL.md)
and [validation contract](../../validation.md).
