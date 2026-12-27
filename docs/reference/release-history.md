# Release history and verification evidence

Use the [changelog](../../CHANGELOG.md) for user-visible changes. The table
below ties each published Android version to its source and build
records. A workflow can produce a private draft. The public release
pages establish availability separately.

| Public release | Date (UTC) | Android code | Tagged commit | Build records |
| --- | --- | ---: | --- | --- |
| [2.4.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.4.0) | 2026-12-26 | 12 | `5cbb91ac1fd9e991875b1f33e0d62dde21feaf2d` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/51982923878), [Release](https://github.com/daviduhden/ANONERO/actions/runs/51990237167) |
| [2.3.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.3.0) | 2026-12-23 | 11 | `6421684c689c8099069a24c422b46891e0cb1043` | [Release](https://github.com/daviduhden/ANONERO/actions/runs/51233020945) |
| [2.2.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.2.0) | 2026-12-21 | 10 | `bc6a7ec56763c086444530b8ab54c94c1fa490b7` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/50793937981), [Release](https://github.com/daviduhden/ANONERO/actions/runs/50802847267) |
| [2.1.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.1.0) | 2026-12-21 | 9 | `9ed98d04473933e1fca8d56600e0fba042468525` | [Tests](https://github.com/daviduhden/ANONERO/actions/runs/50771182944), [Release](https://github.com/daviduhden/ANONERO/actions/runs/50779619246) |
| [2.0.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.0.0) | 2026-12-21 | 8 | `f3a8af31bceadf577d278ae531f2c2d0ebeff3f5` | [Release](https://github.com/daviduhden/ANONERO/actions/runs/50703088699) |

## Compare download inventories

Versions 2.0.0 through 2.2.0 included eight APK names, `SHA256SUMS`
and a detached `SHA256SUMS.asc` signature. Versions 2.3.0 and 2.4.0
included ten APK names and `SHA256SUMS`. The two additional names
are aliases for the universal APKs. Use the
[signer record](../android-release-signing.md) for package verification.
Asset counts and checksums alone cannot identify the publisher.

## Scope of the results

- **2.4.0** passed 298 JVM and 41 API 35 instrumented cases per app.
  Those counts predate the expanded suite on main. The emulator and
  isolated codec fixture leave [device coverage](../development/validation.md#device-matrix) and
  [live server checks](../build-and-release.md#native-lws-verification)
  to separate validation.
- **2.3.0** followed [Tests 51225476517](https://github.com/daviduhden/ANONERO/actions/runs/51225476517)
  at `87d76922a365429809c418d9a147f87a8a2d2306`. Both apps passed JVM
  tests, lint without warnings, native builds, debug assembly and API 35
  instrumentation. Repository guidance check `51225480567`, CodeQL
  `51225476338`, Dependency Review `51226357384` and Automatic Dependency
  Submission `51225475873` passed. The Bouncy Castle dependency alert
  was resolved. The tagged revision added release-status documentation
  and passed the Release workflow.
- **2.2.0** and **2.1.0** passed the linked Tests and Release runs.
- **2.0.0** passed 167 JVM and 13 API 35 instrumented cases per app.

For later changes, repeat the [open checks](../development/validation.md#failure-and-recovery-scenarios) against the exact
revision, signer and device. An earlier success cannot establish upgrade
behavior, security or reliable network routing on a new build.

## Historical beta evidence

The historical beta commit `4c29edcb38a5c03513c0530e24c75beee4979021` produced
2.0.0-beta.2 with version code 6. The [release run](https://github.com/daviduhden/ANONERO/actions/runs/50650276124)
succeeded on its second attempt. Each flavor reported 155 JVM cases and
13 API 35 instrumented cases. The release inventory includes six versioned
APKs, two universal aliases and one checksum file.

## Historical pre-2.0.0 CI evidence

Revision `c556b5337967e2b5381390e5093241fb3b0ea125` passed
[Tests](https://github.com/daviduhden/ANONERO/actions/runs/50676144806)
and the [repository guidance check](https://github.com/daviduhden/ANONERO/actions/runs/50676141008)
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
