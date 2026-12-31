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
Never request private keys, passwords or keystore contents. Missing
signing material requires [recovery](../../../docs/android-release-signing.md#recover-a-signing-key).
Never run provisioning to inspect a setting or replace a missing key.

Record the requested operation, version, commit, prior distribution and
evidence gaps. An owner check in CI is independent of task permission.
Only the main agent may perform explicitly authorized writes. Keep review
read-only unless the user authorized that specific operation in this task.
A version change does not authorize committing it, pushing it, tagging,
dispatching, signing, approving a deployment, staging or publishing.
Dispatch approval must explicitly cover signing whenever signing jobs run,
including `publish=false`; draft staging and public distribution require
separate approvals.
Never distribute through Google Play.

Start with the [release record](../../../docs/reference/release-history.md).
The checked-in gate selects `v2.5.2`, code 15; `v2.5.2` is the latest
published release. The earlier `v2.5.0` tag was never published as a
release; do not reuse its tag or code. Verify publication status in the
release record before dispatch. Later commits can carry these same Android
version fields. Treat their source and CI evidence separately. Never
dispatch Release to produce new binaries for an existing release. Check
older inventories against the corresponding tag and release record.
A staged private draft whose source or packaged notices fail the
[distribution checklist](../../../docs/development/validation.md#distribution-decision)
must remain unpublished by default. Preserve the draft and immutable tag as
evidence; resolve the gap in source and build under a new authorized version.
If the repository owner explicitly directs publication after being informed
of the gaps, record the informed override and keep remediation as an open task
for the next release.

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
   Check the [packaged source link](../../../app/src/main/assets/licenses/NOTICE.txt)
   and attribution inventory against the shipped components and
   [patch sources](../../../external-libs/patches/README.md) at the same
   tag. Keep release checks separate from the license review.
   A stable-only gate rejects prereleases. Never shorten a version to
   make a tag match or reuse an earlier code for different binaries.
3. Check effective tag rules and the three
   [main-only environments](../../../docs/development/github-security.md#review-release-environments).
   Use immutable annotated `v<SemVer>` tags on `main`. Verify the tag object
   type and dereferenced commit in both checkouts. Annotation alone
   cannot establish a trusted tag signature. Treat tag creation and
   tag push as separate writes. Never create a release branch.
4. Compare the selected `main` commit, tag target, dispatched SHA and
   native manifest. Stop if `main` advanced or the version already shipped.
   Each flavor must pass the required suite including instrumentation
   before its production signer runs. Verify each deployment separately.
   Keep the unsigned build and two signing environments isolated.
   Even with `publish=false`, both signing jobs can use production
   keys. Skipped instrumentation permits only unsigned diagnostics.
5. Follow the [artifact checks](../../../.github/workflows/AGENTS.md#4-release-invariants).
   Trace each download to its producer run, attempt and digest. A partial
   rerun may use earlier producer attempts. Check SDK targets, ELF
   architectures and library inventory on both sides of signing. Verify
   the two public keys and certificates are distinct, compare aliases
   byte for byte and independently verify the complete checksum list.
6. Treat `publish=true` as a request to stage a private draft. Compare
   the draft body with the approved notes yourself. The workflow
   rechecks the tag, title, flags and eleven workflow-uploaded file
   digests; an optional detached checksum signature is a separate
   twelfth asset. Follow the [draft checks](../../../docs/build-and-release.md#verify-and-publish-the-same-draft)
   for independent downloads and any separately authorized detached
   checksum signature. Keep the same draft ID and producer evidence.
   After publication, record the exact Tests, Release and public
   Verify run links, tag object, asset inventory and detached signature
   in the release record.
7. Verify the [distribution checklist](../../../docs/development/validation.md#distribution-decision),
   including device, upgrade and legal requirements. Require separate
   public distribution authorization for this exact draft, even if
   supplied in advance. Publish only that verified draft without
   rebuilding or re-signing. Check its public status, identity,
   Latest designation and all file digests after publication.

## Static checks and failure modes

Inspect local state without building or changing a release.

```sh
git status --short --branch
git log -1 --format=%H
git tag --list 'v*'
python3 scripts/sync-release-test-jobs.py --check
git diff --check
```

For a known tag, inspect its object with `git cat-file -t refs/tags/TAG`
and its target with `git rev-parse 'refs/tags/TAG^{commit}'` after
substituting the exact name. A missing local object says nothing
about remote availability.

When remote inspection is in scope, use `gh release view TAG` to
inspect a public release. Check the authenticated release inventory
privately for existing drafts. A public list can omit drafts. Check
all pages and verify access before drawing conclusions. A failed
lookup cannot authorize creation or a retry.

Stop on an unexpected draft or asset, missing digest, ambiguous
response or mismatched ref. Preserve the evidence. Never overwrite
an asset, move a published tag, change a pin to match a failure or
infer approval from a successful job.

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
