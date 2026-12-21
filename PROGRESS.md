# Release evidence

## Development after 2.1.0

Changes to native snapshots, input selection, transport preferences, clipboard
handling, account ownership and message signing have static review only.
The [device matrix](ROADMAP.md) and [open checks](TODO.md) apply to this work.
No historical report validates the updated JNI signature or patch set.

## Published baseline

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
and [Agent Knowledge Validation](https://github.com/daviduhden/ANONERO/actions/runs/50676141008)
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
