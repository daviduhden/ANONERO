# Release evidence

## Published baseline

The historical beta commit `4c29edcb38a5c03513c0530e24c75beee4979021` produced
2.0.0-beta.2
with version code 6. The [release run](https://github.com/daviduhden/ANONERO/actions/runs/50650276124)
succeeded on its second attempt. Each flavor reported 155 JVM cases and
13 API 35 instrumented cases. The release inventory includes six versioned
APKs, two universal aliases and one checksum file.

## Candidate under review

The working tree targets 2.0.0, code 8. Its [changes](CHANGELOG.md)
include new tests and release checks. No CI run, device evidence, signed
artifact or update result from beta.2 qualifies this candidate. See the
[remaining gates](TODO.md) and [validation plan](ROADMAP.md).

The three deployment environments currently admit only `main`. The branch
check in the release workflow also requires `main`. The active `v*` ruleset
covers `v2.0.0`. Verify the annotated tag and commit before signing.
The public environment fingerprints match the signing guide. Secret names
alone cannot verify custody or prove a successful signing operation.

## Candidate CI evidence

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
