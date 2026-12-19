# CI-039 recurrence on bf1cf25

[Tests run 45691880945](https://github.com/daviduhden/ANONERO/actions/runs/45691880945)
tested `bf1cf25adb7969ffeebb26dab319593fbfe93819`. Android Lint for ANON and NERO
and preparation of the API 35 instrumented APKs failed in root classpath
resolution. In both jobs Maven Central returned HTTP 429 on the Kotlin Gradle
plugin 2.4.21 POM before the first task, on both the initial request sequence
and the single bounded retry. Neither job produced test or lint results.
The JVM, native archive and Debug APK jobs passed on independent runners.

The [earlier JVM job](https://github.com/daviduhden/ANONERO/actions/runs/45677086262/job/139427459051)
saved a Gradle cache two seconds after its failed configuration. The [lint
job](https://github.com/daviduhden/ANONERO/actions/runs/45691880945/job/139479241943)
and [instrumented job](https://github.com/daviduhden/ANONERO/actions/runs/45691880945/job/139499039439)
both restored that exact immutable entry. Even the successful runs that fetched
the plugin could not update it. The external rate limit caused the failures.
The incomplete cache kept otherwise reusable dependency requests on the network.

The four Gradle jobs in Tests now use the existing pinned setup-java action.
Its post-job save checks job success. The Gradle module cache has its own path
and the action separately caches the wrapper distribution. Only a dispatch on
the default branch testing its dispatched revision may write. setup-gradle
still validates wrapper integrity. The release generator strips the Tests
cache inputs and checks that Gradle caching stays disabled. No change to the
artifact repositories, pinned dependencies, retry count or device timeouts is
required. See the pinned [save implementation](https://github.com/actions/setup-java/blob/d1374f8ac74474200d16ef8ecee22c7ae7a51880/src/cleanup-java.ts).

The release synchronization regression checks removal of cache inputs and
rejects an unexpected cache policy. A future authorized Tests run must resolve
the dependencies and save the cache after success. A subsequent run with the
same inputs should restore it and complete both jobs. Cold runners, cache
eviction and dependency changes can still require Maven Central.

## APK-001 — Debug package ABI coverage

Both Debug packaging jobs previously accepted the first path matching
`lib/*/libanonero.so`. A universal APK missing one supported architecture
could therefore pass. A short-circuiting grep could also close unzip's output
before it finished under pipefail. Both jobs now read the ZIP directory and
check for exactly one adapter at each required path, with matching little-endian
ELF class, machine and shared-object type. CI mutations cover an absent ABI and
a mislabeled library. This checks packaging and leaves device linkage and
execution to their respective gates. The release-specific checks still verify
the split and universal packages separately.

Static inspection of the downloaded ANON and NERO Debug APKs from run
45691880945 passed the entry and ELF checks for both ABIs. That result belongs
to `bf1cf25`. The updated workflow and its regression module await execution.

The owner gate resolves the requested ref once with the pinned checkout action.
Each job consumes its commit output, including jobs that wait for native
artifacts. This keeps a branch move during the build from mixing an archive
and Kotlin/JNI sources from different revisions. With an empty input, the
gate uses the dispatch SHA. The cache write condition compares resolved SHAs.

At `b09f9dc`, [Tests 45706621403](https://github.com/daviduhden/ANONERO/actions/runs/45706621403)
completed the four Gradle jobs and packaged both adapters. The successful JVM
job saved a cache that assembly and instrumentation subsequently restored.
Reuse after eviction, changed dependency pins or a new rate limit still depends
on a successful fetch.

## CI-039 recurrence on 9734264

The [Android Lint job](https://github.com/daviduhden/ANONERO/actions/runs/45848781860/job/140009561945)
tested `9734264fd465817357847f9aafa73f3390948c33`. It restored the wrapper,
missed the module cache and received HTTP 429 on the Kotlin Gradle plugin
2.4.21 POM during root classpath resolution on both attempts. At 15:27 UTC
it exited before either flavor produced a lint XML report. The independent
[JVM job](https://github.com/daviduhden/ANONERO/actions/runs/45848781860/job/140009561952)
also missed the module cache, resolved the plugin and saved the module cache
at 15:32 UTC. The cause of the original cache miss is unknown.

Tests now schedules lint after the JVM job completes its cache save. This
lets lint reuse common classpath artifacts when a successful writer populates
a cold cache. Lint still runs after a JVM failure on an authorized,
uncancelled run. Release shares this ordering and keeps caching disabled.
The shared CI regression checks the ordering and independent verdict.
Validation requires an authorized cold-cache run with a successful save,
a corresponding restore, and lint XML from both flavors. Lint-only artifacts,
eviction and read-only dispatches can still require upstream access.

The last available pair of [lint reports on b09f9dc](https://github.com/daviduhden/ANONERO/actions/runs/45706621403/job/139533120768)
contains identical diagnostics: three Lifecycle modules requested 2.11.1, the
Compose BOM requested 2026.11.01 and four CameraX modules requested 1.7.0.
Commit `640ea2e` selected those exact versions. Both XMLs also flagged
editor acquisition in `Prefs.kt` and `SecureWipe.kt`. Commit `11c8b68`
routes wipe writes through `SharedPreferences.commitEdit` and documents the
scoped UseKtx exception there. The helper returns the synchronous disk-write
verdict needed by its callers. These changes address all ten historical sites
in source. The missing reports on `9734264` leave current lint results unknown.

## CI-039 recurrence on 6bc0920

[Tests run 50507978927](https://github.com/daviduhden/ANONERO/actions/runs/50507978927)
tested `6bc0920cc12fae4f508859e8c1d303f468b07fb7` after the Dependabot
PR #1/#2 merge. On the first attempt, owner authorization, JNI symbol contract,
Kotlin/C++ policy, JVM unit tests, localization, native archives, debug APK
assembly/linking and API 35 instrumentation all passed. Android Lint failed
after 1m13s during dependency resolution, before producing lint XML, because
Maven Central returned HTTP 429 while resolving test/tooling artifacts
(`org.hamcrest:hamcrest-library:1.3`, `kotlinx-coroutines-test:1.11.0`,
`error_prone_annotations:2.30.0`, and related entries). The Gradle task had
already started, so the bounded root-classpath retry wrapper intentionally did
not retry.

The failure was an external rate limit, not a source or merged-dependency
defect. The first attempt and its logs/artifacts were preserved. After an
authorized `gh run rerun --failed`, only Android Lint was rerun; it completed
in 4m7s and the Tests run finished green with all nine jobs passing. The
existing wrapper and cache policy remain unchanged: do not retry through the
wrapper after Gradle tasks start, and do not hide the diagnostic or relax Lint.
Future cold-cache or rate-limited lint runs can still require upstream access
or an explicit owner-authorized failed-job rerun.
