# Release evidence

## 2.4.0 candidate

[Tests](https://github.com/daviduhden/ANONERO/actions/runs/51982923878)
and [release staging](https://github.com/daviduhden/ANONERO/actions/runs/51990237167)
completed on `5cbb91ac1fd9e991875b1f33e0d62dde21feaf2d`. Each app passed
298 JVM and 41 instrumented cases. The signed inventory included ten APK
names and a checksum file. This records build and staging evidence only.
The emulator and isolated codec checks do not cover the
[physical device matrix](ROADMAP.md) or
[live server checks](docs/build-and-release.md#native-lws-verification).
See [remaining distribution checks](TODO.md).

## 2.3.0

[Version 2.3.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.3.0) shipped from `6421684c689c8099069a24c422b46891e0cb1043` after [Release run 51233020945](https://github.com/daviduhden/ANONERO/actions/runs/51233020945).

The 2.3.0 candidate includes NERO unsigned pay-to-many support, single-send
owner binding, fail-closed corrupt-preference reads, serialized Tor recovery
with confirmed stop and endpoint validation, profile-scoped
transport/active-node settings, route-identity reconnects, VPN registration
retry, external-provider editor coherence, backup version/node validation,
lock-overlay/modal isolation, off-main refresh work, LWS
IPv6/typed-consent/remote-proxy TLS hardening, node selection/setup validation
and rollback fixes, ANON/NERO QR/UR and payment-ID interoperability hardening,
cancellation-safe diagnostic cleanup, a `dev.uhden` Kotlin/JNI namespace move,
expanded synthetic test coverage and stronger static checks. Owner-authorized
Tests run `51225476517` passed at `87d76922a365429809c418d9a147f87a8a2d2306`
with JVM tests, zero lint warnings, native/JNI archive build, debug APK
assembly and API 35 instrumented tests green for ANON and NERO; repository guidance check `51225480567`, CodeQL run `51225476338`, Dependency Review run
`51226357384` and Automatic Dependency Submission run `51225475873` also
succeeded, and the Bouncy Castle dependency alert is fixed. The final `v2.3.0`
tag commit carries only this release-status documentation update and is
validated by the Release workflow before draft staging; the
[device matrix](ROADMAP.md) and [open checks](TODO.md) remain separate
requirements. No historical report substitutes for the
updated JNI signature, namespace, patch-series, signing, or physical-device
evidence.

## 2.2.0 baseline

The repository tag `v2.2.0` points to `bc6a7ec` with version code 10. Recorded
CI results for that committed baseline are Tests run `50793937981` and Release
run `50802847267`; both passed before the changes listed above. Those runs do
not establish publication or physical-device and upgrade behavior, and they do
not cover the later changes. Confirm current release visibility and assets
from GitHub Releases and the authorized Release run before describing 2.2.0 as
published.

## 2.0.0 baseline

[ANONERO 2.0.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.0.0) used version code 8 at `f3a8af31bceadf577d278ae531f2c2d0ebeff3f5`.
The [production workflow](https://github.com/daviduhden/ANONERO/actions/runs/50703088699) passed 167 JVM and 13 API 35 instrumented tests per application.

## 2.1.0 validation

[ANONERO 2.1.0](https://github.com/daviduhden/ANONERO/releases/tag/v2.1.0)
used version code 9 at `9ed98d04473933e1fca8d56600e0fba042468525`.
[Tests](https://github.com/daviduhden/ANONERO/actions/runs/50771182944) and
[production packaging](https://github.com/daviduhden/ANONERO/actions/runs/50779619246)
passed. The release includes six versioned APKs, two aliases, SHA256SUMS and its
detached signature. Physical device and upgrade checks require separate evidence.

## Historical beta evidence

The historical beta commit `4c29edcb38a5c03513c0530e24c75beee4979021` produced
2.0.0-beta.2
with version code 6. The [release run](https://github.com/daviduhden/ANONERO/actions/runs/50650276124)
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
