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
   expired artifacts and missing reports explicitly. Redact wallet data,
   addresses, credentials, QR payloads and private endpoints.
4. Identify whether the failing component belongs to the application, the
   build configuration, an upstream dependency or the runner. Check other
   callers and both flavors for the same pattern. Add a focused regression
   and confirm the failing path runs on the corrected revision.

Use [Tests](../../.github/workflows/test.yml) for build and device evidence.
[Release](../../.github/workflows/release.yml) embeds the required checks
and adds packaging, signing and publication gates. Both workflows require
manual dispatch. Keep compilation and test execution in authorized CI.
See the [workflow instructions](../../.github/workflows/AGENTS.md) for
ownership, synchronization and permission requirements.

## Build and dependency resolution

| Symptom | What to check |
| --- | --- |
| Gradle fails before configuration | Confirm the wrapper JAR exists at the tested SHA and matches the wrapper validation policy. Inspect the first dependency resolution error before changing repositories or pins. |
| Maven returns HTTP 429 or an SDK download times out | Identify the URL, failing task and cache key. Distinguish root classpath resolution from a task already in progress. The [Gradle wrapper script](../../.github/scripts/run-gradle-ci.sh) limits retries to eligible failures. Preserve application and test failures. |
| A cache hit still causes downloads | Check which job saved the entry and whether it contained the required modules. Compare a cold run with a successful restore using the same inputs. Keep release dependency caches disabled. |
| Native sources or patches are missing | Compare the Monero gitlink, checked-out submodule SHA, patch inventory and checksums. Inspect the first rejected patch. Preserve the pinned source and exact application requirements. |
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

## Test reports and emulator failures

The [report checker](../../scripts/check-test-reports.py) reads JVM results
under `app/build/test-results` and device results under
`app/build/outputs/androidTest-results`. Inspect the two trees separately.
Require evidence for both ANON and NERO. Compare nested suite totals with
the actual cases and failure elements. For device tests, also inspect each
flavor's exit status and the captured logcat files. Treat sanitizer output
as a failure even if the XML summary claims success.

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
version name, version code, minimum SDK and debuggability with the build
configuration.

For signing failures, check the selected environment, branch eligibility,
approval state and public certificate fingerprint. Verify APK alignment,
signature schemes, distinct signer identities, checksums and byte equality
between each universal APK and its canonical alias. Keep signing credentials
inside their designated job. Confirm the remote tag still points to the
tested commit and compare the staged asset names and digests before publication.
Stop on discrepancies and preserve existing assets for review.

Use the [build and release guide](../build-and-release.md) and
[signing guide](../android-release-signing.md) for release procedures.
Treat compilation, device tests, signing and publication as separate outcomes.
