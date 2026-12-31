# Release history and verification evidence

Use the [changelog](../../CHANGELOG.md) for user-visible changes. The table
below ties each published Android version to its source and build
records. The links identify the specific workflow attempts reviewed.
A workflow can produce a private draft. The public release pages
establish availability separately.

| Public release | Date (UTC) | Android code | Tagged commit | Build records |
| --- | --- | ---: | --- | --- |
| [2.5.2](https://github.com/daviduhden/ANONERO/releases/tag/v2.5.2) | 2026-12-31 | 15 | `90cd32649aeaf8aeff4d1835cd92b190cee3b7d8` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/52820771542/attempts/1), [Release](https://github.com/daviduhden/ANONERO/actions/runs/52831625394/attempts/1), [Verify](https://github.com/daviduhden/ANONERO/actions/runs/52873799852/attempts/1) |
| [2.5.1](https://github.com/daviduhden/ANONERO/releases/tag/v2.5.1) | 2026-12-30 | 14 | `3b76ada44d02fff303f60d263dcd985e35ee4b94` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/52775080948/attempts/1), [Release](https://github.com/daviduhden/ANONERO/actions/runs/52785891658/attempts/1), [Verify](https://github.com/daviduhden/ANONERO/actions/runs/52802743005/attempts/1) |
| [2.4.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.4.0) | 2026-12-26 | 12 | `5cbb91ac1fd9e991875b1f33e0d62dde21feaf2d` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/51982923878/attempts/1), [Release](https://github.com/daviduhden/ANONERO/actions/runs/51990237167/attempts/1) |
| [2.3.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.3.0) | 2026-12-23 | 11 | `6421684c689c8099069a24c422b46891e0cb1043` | [Release](https://github.com/daviduhden/ANONERO/actions/runs/51233020945/attempts/1) |
| [2.2.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.2.0) | 2026-12-21 | 10 | `bc6a7ec56763c086444530b8ab54c94c1fa490b7` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/50793937981/attempts/1), [Release](https://github.com/daviduhden/ANONERO/actions/runs/50802847267/attempts/1) |
| [2.1.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.1.0) | 2026-12-21 | 9 | `9ed98d04473933e1fca8d56600e0fba042468525` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/50771182944/attempts/1), [Release](https://github.com/daviduhden/ANONERO/actions/runs/50779619246/attempts/1) |
| [2.0.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.0.0) | 2026-12-21 | 8 | `f3a8af31bceadf577d278ae531f2c2d0ebeff3f5` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/50697979398/attempts/1), [Release](https://github.com/daviduhden/ANONERO/actions/runs/50703088699/attempts/1) |

## Compare download inventories

| Public versions | Files checked by the release workflow | Additional public file |
| --- | --- | --- |
| 2.0.0 through 2.2.0 | Eight APK names and `SHA256SUMS` | Detached signature `SHA256SUMS.asc` |
| 2.3.0 and 2.4.0 | Ten APK names and `SHA256SUMS` | None |
| 2.5.1 and 2.5.2 | Ten APK names and `SHA256SUMS` | Detached signature `SHA256SUMS.asc` |

The detached signatures were separate from the earlier nine-file
draft checks. The two additional APK names from 2.3.0 onward are
aliases of the universal APKs. See [draft verification](../build-and-release.md#verify-and-publish-the-same-draft)
for the current procedure. Use the
[signer record](../android-release-signing.md) for package verification.
Asset counts and checksums alone cannot identify the publisher.

## Scope of the results

- **2.5.2** passed all six JVM and lint variants, native archives and LWS
  codec exercise, assembly and API 35 instrumentation in
  [Release 52831625394](https://github.com/daviduhden/ANONERO/actions/runs/52831625394/attempts/1),
  with a separate successful [Tests 52820771542](https://github.com/daviduhden/ANONERO/actions/runs/52820771542/attempts/1).
  The signed release and detached checksum signature were verified publicly
  by [Verify 52873799852](https://github.com/daviduhden/ANONERO/actions/runs/52873799852/attempts/1).
  Publication occurred at explicit owner direction while the third-party
  notice inventory gaps recorded in [provenance](../../branding/licenses/provenance.md)
  remain open for remediation before the next release.
- **2.5.1** passed all six JVM variants, all six lint variants, native
  archives and LWS codec exercise, assembly and 48 API 35 instrumented
  cases per app in [Release 52785891658](https://github.com/daviduhden/ANONERO/actions/runs/52785891658/attempts/1).
  The signed release and detached checksum signature were verified
  publicly by [Verify 52802743005](https://github.com/daviduhden/ANONERO/actions/runs/52802743005/attempts/1).
  The 2.5.0 tag was never published as a stable release.
- **2.4.0** passed 298 JVM and 41 API 35 instrumented cases per app.
  Those counts predate the expanded suite on main. The emulator and
  isolated codec fixture leave [device coverage](../development/validation.md#device-matrix) and
  [live server checks](../build-and-release.md#native-lws-verification)
  to separate validation.
- **2.3.0** followed [Tests 51225476517](https://github.com/daviduhden/ANONERO/actions/runs/51225476517/attempts/1)
  at `87d76922a365429809c418d9a147f87a8a2d2306`. Both apps passed JVM
  tests, lint without warnings, native builds, debug assembly and API 35
  instrumentation. The [repository guidance check](https://github.com/daviduhden/ANONERO/actions/runs/51225480567/attempts/1),
  [CodeQL](https://github.com/daviduhden/ANONERO/actions/runs/51225476338/attempts/1),
  [Dependency Review](https://github.com/daviduhden/ANONERO/actions/runs/51226357384/attempts/1)
  and [Automatic Dependency Submission](https://github.com/daviduhden/ANONERO/actions/runs/51225475873/attempts/1)
  passed. The Bouncy Castle dependency alert
  was resolved. The tagged revision added release-status documentation
  and passed the Release workflow.
- **2.2.0** and **2.1.0** passed the linked Tests and Release runs.
- **2.0.0** passed 167 JVM and 13 API 35 instrumented cases per app.

For later changes, repeat the [open checks](../development/validation.md#failure-and-recovery-scenarios) against the exact
revision, signer and device. An earlier success cannot establish upgrade
behavior, security or reliable network routing on a new build.

## Historical beta evidence

The historical beta commit `4c29edcb38a5c03513c0530e24c75beee4979021` produced
2.0.0-beta.2 with version code 6. The [release run](https://github.com/daviduhden/ANONERO/actions/runs/50650276124/attempts/2)
succeeded on its second attempt. Each flavor reported 155 JVM cases and
13 API 35 instrumented cases. The release inventory includes six versioned
APKs, two universal aliases and one checksum file.

The [beta.3 source revision](https://github.com/daviduhden/ANONERO/commit/31492c16c827b9610746ca63ea8ce74106082a9f)
declared code 7. Include an installation of that candidate in upgrade
checks if it has the matching signer. A version declared in source
does not establish that it was distributed.

## Historical pre-2.0.0 CI evidence

Revision `c556b5337967e2b5381390e5093241fb3b0ea125` passed
[Tests](https://github.com/daviduhden/ANONERO/actions/runs/50676144806/attempts/1)
and the [repository guidance check](https://github.com/daviduhden/ANONERO/actions/runs/50676141008/attempts/1)
on the first attempt. Each app passed 165 JVM and 13 instrumented tests
on the API 35 emulator. Both debug APKs linked JNI. Native compilation
used Clang 21 for both ARM targets. Neither the bc-ur shift warning nor
the easylogging++ null argument warning recurred.

Both lint reports contained four library update notices and two unused
resources. A negative fixture emitted an erroneous failure annotation.
The native job reported a Boost.Histogram install selection diagnostic,
deprecated declarations and other dependency warnings. Follow-up changes
require a new run. These results cover no production signing, physical
device, in-place upgrade or stable release.
