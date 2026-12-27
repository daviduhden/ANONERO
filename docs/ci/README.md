# Diagnosing Android CI failures

Start with the first failed step for the affected flavor and architecture.
A missing report after a compilation error means the tests never produced
a verdict. A successful job can still contain warnings or a sanitizer report.

## Establish what ran

1. Match the repository, workflow, event, ref, full commit SHA, run ID and
   attempt. Inspect the workflow at that commit. Check the owner gate,
   inputs and job dependencies before investigating a skipped job.
2. Compare the affected job with the same flavor, ABI and task on a known
   working revision. Check the resolved JDK, Gradle, Kotlin, Android plugin,
   SDK, NDK, compiler and guest image in the logs. Configuration pins alone
   cannot show which tools ran.
3. Preserve the first failure, exit status, reports and relevant diagnostics
   before any authorized retry. Keep each attempt separate. Mark cancellations,
   expired artifacts and missing reports explicitly. A cancelled run can still
   contain an earlier failed job; inspect each job's steps instead of treating
   the cancellation as proof that nothing ran. Redact wallet data,
   addresses, credentials, QR payloads and private endpoints.
4. Identify whether the failing component belongs to the application, the
   build configuration, an upstream dependency or the runner. Check other
   callers and both flavors for the same pattern. Add a focused regression
   and confirm the failing path runs on the corrected revision.

Use [Tests](../../.github/workflows/test.yml) for build and device evidence.
[Release](../../.github/workflows/release.yml) embeds the required checks
and adds packaging, signing and draft staging. Both workflows require
manual dispatch. To investigate a run without starting another one, replace
the example ID with the run under review and use GitHub CLI in the checkout.

```sh
run=123456789
gh run view "$run" --json headSha,headBranch,attempt,event,status,conclusion,jobs
gh run view "$run" --log-failed
```

For a warning in a successful step, use `gh run view "$run" --job JOB_ID --log`
with the numeric job ID from the first command. Keep logs in a private
session. Match the attempt before downloading reports. Reproduce the smallest
affected [test](../development.md#run-tests-locally) or
[native build](../build-and-release.md#3-native-build) with disposable data.
A local reproduction helps explain the problem. Require a new CI result for
the corrected revision before attributing the fix to a release.

## Build and dependency resolution

| Symptom | What to check |
| --- | --- |
| Gradle fails before configuration | Confirm the wrapper JAR exists at the tested SHA as checked by `setup-gradle` (`validate-wrappers: true`). Inspect the first dependency resolution error before changing repositories or pins. |
| Maven returns HTTP 429 during pre-task configuration | Identify the URL, failing task and cache key. Distinguish pre-task configuration resolution (root classpath or a project compile/lint classpath) from a task already in progress. The [Gradle wrapper script](../../.github/scripts/run-gradle-ci.sh) retries once after 120–180 seconds only for Maven Central GET/HEAD 429 failures. Preserve application and test failures. |
| An SDK download times out | Check runner and network state before rerunning an authorized workflow. [The SDK installer](../../.github/scripts/install-android-sdk.sh) has no automatic retry. |
| Android SDK setup cannot recreate `/usr/local/lib/android` | Keep the preinstalled SDK parent directory when freeing runner disk space in any job that uses `setup-android`; the non-root runner cannot recreate `/usr/local/lib`. |
| A cache hit still causes downloads | Check which job saved the entry and whether it contained the required modules. Compare a cold run with a successful restore using the same inputs. Keep release dependency caches disabled. |
| Native sources or patches are missing | Compare the Monero gitlink, checked-out submodule SHA, patch inventory and checksums. Inspect the first rejected patch. Preserve the pinned source and exact application requirements. |
| Native patch application reports "repository lacks the necessary blob to perform 3-way merge" | Apply the pinned series with `git apply --index` on a clean, initialized submodule at the pinned commit; never request a 3-way merge that requires absent blobs. Preserve the first rejected patch and rerun on a fresh submodule checkout. |
| Automatic Dependency Submission fails with Maven Central HTTP 429 | The GitHub-managed submission workflow resolves the root buildscript independently of repository tests. Confirm the log shows an external configuration-time 429 rather than an application failure, keep dependency review and Tests evidence separate, and rerun only when authorized. |
| A generated build tool cannot execute | Check whether the generator was compiled for the host or for Android. Host generators must run on the runner. Inspect the target compiler separately. |
| OpenSSL reports a duplicate Android API definition | Inspect the actual Clang wrapper for each ABI. Preserve the explicit API floor when removing duplicate flags. An unintended switch to the NDK maximum can silence the warning while breaking compatibility. |

## Kotlin, resources and native interfaces

- For unresolved symbols or type errors, inspect imports, coroutine receiver
  scope, injected dependencies, nullable preference reads and every call site.
  Rethrow coroutine cancellation before handling ordinary failures. Keep pure
  JVM fixtures free of constructors that load the native wallet library.
- Compare lint XML and compiler output for both flavors. Group repeated warnings
  by source location and rule. Inspect resource escaping, translated format
  arguments, plural quantities and Compose context reads. A suggested preference
  helper returning `Unit` cannot preserve a required Boolean commit result.
- For a JNI mismatch, compare Kotlin declarations, generated signatures and
  native exports. Check return types, array-region calls, pending JVM exceptions,
  native handles and ownership of strings and references. Keep exceptions
  inside the JNI boundary and report fixed, redacted errors.
- Check every conversion from wallet amounts to signed Android values, including
  totals, fees and callbacks. Cover negative input, overflow and the largest
  representable value. An invalid result must block approval of a spend.
- Use the [JNI contract](../../scripts/check-jni-contract.py),
  [native diagnostics](../../scripts/check-native-diagnostics.py) and
  [privacy checks](../../scripts/check-anonymity-boundaries.py) to locate
  source violations. Device execution is still required for native lifetime,
  callback ordering and failure recovery.

## Workflow helper scripts

The workflows keep shell and report logic in `.github/scripts/` so the shared
suite and release workflow execute the same checks:

- [check-gradle-wrapper.sh](../../.github/scripts/check-gradle-wrapper.sh)
  requires the wrapper JAR, wrapper properties, and pinned
  `distributionSha256Sum` before Gradle runs; `setup-gradle` with
  `validate-wrappers: true` validates the wrapper JAR itself.
- [install-android-sdk.sh](../../.github/scripts/install-android-sdk.sh)
  installs unpinned `platform-tools`, the pinned platform/build tools
  (`standard`), and pins the NDK/CMake in `native` mode, then asserts `aapt2` or
  NDK presence.
- [free-runner-disk.sh](../../.github/scripts/free-runner-disk.sh) removes
  optional runner toolchains. Android jobs that invoke disk cleanup must pass
  `--keep-android`.
- [verify-debug-apks.sh](../../.github/scripts/verify-debug-apks.sh) checks
  flavor package IDs, the API 29 floor, `targetSdk`, JNI libraries, and, when
  requested, exactly one AndroidTest APK with the matching target package.
  Build Tools 37 `aapt2 dump badging` omits the instrumentation element, so read
  `targetPackage` from `aapt2 dump xmltree --file AndroidManifest.xml` instead.
- [lint-summary.py](../../.github/scripts/lint-summary.py) verifies both
  lint XML reports for each build type. Verification rejects missing reports,
  malformed XML, unexpected roots and Error or Fatal findings. The summary
  prints only counts and the artifact name.
- [check-kotlin-cpp-policy.sh](../../.github/scripts/check-kotlin-cpp-policy.sh)
  rejects project-owned Java sources.
- [install-native-archives.sh](../../.github/scripts/install-native-archives.sh)
  verifies manifest provenance and checksums before installation.
- [run-gradle-ci.sh](../../.github/scripts/run-gradle-ci.sh) retries one
  eligible pre-task Maven Central 429 and rejects task/compilation/mixed failures.
- [run-instrumented.sh](../../.github/scripts/run-instrumented.sh) waits for
  guest services, orchestrates both flavors, captures diagnostics, and retries
  attachment failures on a healthy guest. Empty nested suites and conflicting
  crash or installation messages in captured JUnit output rule out a retry.

## Instrumented test source

AndroidTest method names must not contain spaces or other characters rejected
by D8 prior to DEX version 040. Do not use backticked test names in
`app/src/androidTest`; use camelCase identifiers so API 29-compatible dexing
succeeds. JVM unit tests may keep backticked names because they are not dexed.
The common debug APK verifier parses instrumentation `targetPackage` from the
manifest XML tree because Build Tools 37 badging output does not report it.

## Test reports and emulator failures

The [report checker](../../scripts/check-test-reports.py) reads JVM results
under `app/build/test-results` and device results under
`app/build/outputs/androidTest-results`. Inspect the two trees separately.
Require evidence for both ANON and NERO. Compare nested suite totals with
the actual cases and failure elements. For device tests, require each flavor
directory to contain its device exit status and at least one `logcat-*.txt`
file, then scan those logs for sanitizer output. Missing logs fail closed even
when the XML summary claims success.

If the guest fails, identify the last completed stage in the
[instrumentation script](../../.github/scripts/run-instrumented.sh).

- **Before boot** check KVM availability and access, the emulator's software
  fallback settings and the selected image. Keep the bounded boot timeout.
- **After boot** distinguish adb transport loss, unavailable package services
  and a stopped `system_server` from an application crash. Check whether
  the test command started. Build the APKs before starting the guest and
  keep the runner action's script invocation on one line.
- **During attachment** preserve the original XML, exit codes and guest logs.
  Apply the existing attachment classifier before considering a retry.
  Assertion failures, crashes and sanitizer findings require investigation.
- **After execution** check the package, API level and ABI actually exercised.
  An x86_64 emulator result does not verify ARM execution. An APK manifest
  establishes the declared minimum SDK, not behavior on that device version.

## Wallet regression checklist

Choose the cases that exercise the changed boundary. Use synthetic data,
disposable profiles and controlled endpoints. Keep recovery files intact
whenever native close or credential rollback has an uncertain outcome.

| Boundary | Cases and expected behavior |
| --- | --- |
| Session and profile ownership | Delay verification, wallet opening, note writes and close across lock, profile switch and same-profile reopen. Stale callbacks must neither disclose secrets nor modify a replacement wallet. Failed close must prevent deletion. |
| PIN and secure fields | Simulate a failed preference commit after an in-memory update. The attempt must be recorded before verification. Check complete masking, submission, cancellation, recreation and clearing of text and undo history. |
| Backup and recovery | Check supported legacy formats, independent archive and wallet credentials, wrong inputs, malformed metadata, interrupted installation and failed close. Use private staging. Confirm identity after reopening, verify cleanup and preserve recoverable snapshots on failure. |
| Light wallet and Tor | Change profiles while a connection waits. Recheck consent, wallet ownership and the untrusted setting before login and after return or exception. Keep refresh stopped if trust cannot be confirmed. A late listener callback must not restore a revoked endpoint. |
| Payments and review | Check ambiguous URIs, duplicate arguments, missing or duplicate selected outputs, wrong accounts and overflow. Require an authoritative summary for the exact object being signed. A refresh or store failure after wallet acceptance must not prompt another broadcast. |
| Receiving and history | Repeated refreshes must not allocate addresses. Verify the account, subaddress index, count and successful store before showing a new address. Exercise null, empty and populated transfer lists with both Android Parcel readers. |
| QR and files | Release every camera frame exactly once, including error paths. Discard old frames when the payload changes. Reject stale or partial spend exports and bound in-memory QR reads while preserving explicit file export. |

## APK and release checks

Trace each artifact from the tested SHA and native manifest through the
unsigned build, the flavor-specific signing job and the combined inventory.
Inspect ZIP entries and ELF headers with the
[Debug APK checker](../../scripts/check-debug-apk.py). Match each
`libanonero.so` to its ABI. Check both ARM architectures in universal APKs
and only the selected architecture in each split. Compare the package ID,
version name, version code, minimum and target SDK, and debuggability with the
build configuration. The build job checks identity, version, minSdk and targetSdk;
the signing jobs repeat targetSdk and signed package checks. Mixed-flavor artifacts
include `anon-nero` in their name;
debug APK uploads run only after successful verification.

For signing failures, check the selected environment, eligibility of `main`,
approval state and public certificate fingerprint. Verify APK alignment,
signature schemes, distinct signer identities, checksums and byte equality
between each universal APK and its release and version aliases. Build Tools 37 labels the
first certificate as `V3.0 Signer:` or `Signer #1`; accept only reviewed signer
label formats and reject missing, duplicate or inconsistent digests. Keep signing credentials
inside their designated job. Confirm the remote tag still points to the
tested commit and compare the staged asset names and digests before publication.
Stop on discrepancies and preserve existing assets for review.

Use the [build and release guide](../build-and-release.md) and
[signing guide](../android-release-signing.md) for release procedures.
Treat compilation, device tests, signing and publication as separate outcomes.

## Missing APKs after a partial rerun

Compare the run ID, source SHA and successful producer attempt for each
download. The artifact name ends with the uploader's attempt. A rerun of one
signing job can consume an earlier successful build from the same run. The two
signed artifacts can also come from different attempts. Never substitute a
similarly named artifact from a different run. Missing outputs, expired
artifacts and digest failures block the release. Preserve the evidence and
request authorization for a fresh run if the original inputs are unavailable.

Check the public SHA-256 summary against the signed inventory, then verify the
prepared checksums and the uploaded release assets separately. An ELF type
failure means the library header did not identify a little-endian shared
object. Inspect the packaged library and ABI before investigating ZIP alignment.
Neither header checks nor 16 KiB alignment demonstrate successful device loading.

## Compiler warnings and diagnostic exports

For Kotlin unused-result diagnostics, identify the operation whose result was
discarded. Check cleanup failures explicitly, use iteration for side effects,
and make negative parser tests fail on unexpected successful decoding.
Compare the same Kotlin sources in both flavor logs before closing the finding.

For native warnings, group by source location and ABI before assigning
ownership. Inspect template instantiations and operand widths for shifts
in bc-ur. Check nullable call arguments in easylogging++ against the target
headers. Inspect the Boost component selection and linked archives before
deciding whether an unsuccessful variant affected the APK. Added patch code
must not leave dead accumulators behind commented-out guards or compare an
enum against an out-of-range constant; remove the dead code or cast to the
bounds type instead of suppressing the warning. Preserve the first diagnostic,
including successful builds. Never suppress these classes globally or edit the
pinned Monero checkout in place.

For a stale diagnostic export, inspect the generation at the tap, file creation
and chooser launch. Verify that a previous URI cannot read a new snapshot,
that clear removes the old file, and that write failure never opens a chooser.

## Maven Central throttling before Gradle tasks

Review the primary HTTP error in pre-task configuration resolution, including
the root classpath and project compile/lint classpaths. Stack traces repeat the
request and may separate it from the HTTP status by many lines. Only a Gradle
exit code of 1 with a configuration resolution failure, matching Maven Central
GET or HEAD requests and adjacent HTTP 429 responses is eligible for one retry.
A task marker, multiple build failures, mixed primary request errors or
interruption stops the wrapper. The first log remains in Actions output.

The single pause varies from 120 to 180 seconds because a one-minute wait can
still hit throttling and simultaneous runners can repeat the burst. This is
a bounded mitigation. If throttling persists, record both timestamps, check
the job's cache policy and keep the final failed exit. Preserve the release
cache isolation and the separate instrumentation retry policy.

### Native download integrity and draft review

On inventory failure compare the producer attempt with the download name,
the patch list in the checkout, and the archive entries against the manifest.
Inspect omitted hidden files or symlinks before changing staging. Preserve
digest verification. A successful producer does not validate extracted files.
The draft summary binds all uploaded files to one run. For `v2.4.0` confirm
that the protected annotated tag resolves to the dispatched `main` SHA and all
eleven remote files match the run inventory. The Python sync check also validates
the shared job allowlist, authorization dependencies, permissions, cache policy
and the release build/publish gates; run it before review. If staging fails, check the
remote draft by ID before any retry and never overwrite an existing asset.
A successful draft job leaves the release private. Follow the
[publication procedure](../build-and-release.md#verify-and-publish-the-same-draft)
only when owner authorization covers public distribution and CI, device
and draft checks pass. After an interrupted GitHub CLI promotion, read
back the same release ID and verify visibility, flags, tag and digests
before making another change.

### Unexpected failure annotation on a passing checker

Inspect the check run annotations and match each message to its step.
A negative fixture can emit a real Actions workflow command through its
child process. Capture fixture output, assert the specific rejection and
exit status, and verify no archive was installed. Preserve production
diagnostics and treat unexplained annotations as unresolved.

For UnusedResources after a validation change, trace the old and new error
paths across both flavors. Keep the actionable rejection reason in every
locale. Check the merged catalog and repeat both lint variants in CI.

A successful native job can still print a Boost.Histogram install selection
error. Compare the target properties with the pinned build.jam requirements.
Review static archive contents and JNI linkage separately on both ABIs.
See the [dependency review](../architecture/dependencies.md#boosthistogram-install-selection).

Distinguish an offline ADB boot probe from a failed instrumentation session.
Check boot completion, each app's exit file and XML case totals. Keep host
emulator memory warnings separate from guest process crashes. Track the
SDK manager deprecation and the Node Buffer warning in artifact download
steps independently of application warnings. Keep SDK license checks,
package versions and download digest enforcement when replacing tools.

## Account and native snapshot regressions

For an unexpected account-zero signature, compare the two byte arrays in the
private JNI declaration with the adapter parameters and check that wallet2
receives the reviewed address. Test a nonzero account with a disposable wallet.
Record only the pass/fail result. Never attach messages, addresses or signatures.

For a crash while copying history or outputs, inspect concurrent refreshes and
wrapper initialization before blaming a constructor signature. A copied vector
can still hold borrowed pointers. Check native close separately. Rebuild patched
archives from the pinned base and inspect both ABI logs for stale patches.

A stale pending transaction diagnostic on a fresh checkout can result from
matching upstream commit() instead of the added commitUR(). Check the method
boundaries before attributing the log to a patch. Keep fixtures for unchanged
upstream code, a stale UR body and a missing, duplicated or truncated method.
When Git reports missing intermediate blobs during three-way application,
inspect direct indexed application against the exact pinned source. A failed
hunk must stop the build.

### Native LWS diagnostics

Distinguish dependency warnings in epee HTTP authentication, OpenSSL APIs
and upstream blockchain sources from project JNI warnings. Compare the
resolved NDK, C++ dialect, API level and both ABI logs at the dispatched SHA.
Track SDK manager and Node action deprecations separately. A cancelled job
with no log supplies no compiler verdict. For an absent wire reader definition,
inspect the archive digest, extracted wire paths, diagnostic patch and wallet
object target before debugging JNI linkage. For a rejected scan, check server
registration, import approval, scan origin, provisioned range, matching heights
and the four fees supported by the pinned daemon. Never attach raw requests,
responses or addresses to diagnostics.

When investigating native provenance failures, compare the fixture in
`scripts/tests/test_native_inventory.py` with both the producer and installer.
Include the adapter, codec fixture, diagnostic patch and build script even
when synthetic archives contain only the minimum required files. Mutating
each source must break verification before installation.

### Emulator and Kotlin warnings

For emulator mapping messages, locate the first APK install and process start
in the captured guest log. A host emulator startup warning before installation
is separate from a sanitizer report in the wallet process. Inspect both
flavors and retain the original output before deciding whether a retry applies.

Inspect compiler output from both successful JVM tasks for unused expressions.
In the view-only payment preflight, return early for key image exchange and
reject any other action except explicit continuation before reading a balance.
An isolated `Unit` expression in a statement branch can trigger a warning.
Run the key image decision regressions and confirm both compiler logs are clean.

### Native dependency warnings

Review Linux as well as both Android native build logs. For Boost, check
the Histogram install alternatives even when B2 exits successfully. Check
the pinned libzmq configure option against its source and compare the
resolved target tools with the NDK sysroot. Inspect compiler and platform
files generated by Monero CMake. A host pkg-config executable must read
only target metadata when cross-compiling. For Bytewords, check both
non-void dispatchers under NDEBUG and verify that QR callers reject failure.
