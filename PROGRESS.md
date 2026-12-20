# Release evidence

## Published baseline

The beta branch at `4c29edcb38a5c03513c0530e24c75beee4979021` produced
[2.0.0-beta.2](https://github.com/daviduhden/ANONERO/releases/tag/v2.0.0-beta.2)
with version code 6. The [release run](https://github.com/daviduhden/ANONERO/actions/runs/50650276124)
succeeded on its second attempt. Each flavor reported 155 JVM cases and
13 API 35 instrumented cases. The release inventory includes six versioned
APKs, two universal aliases and one checksum file.

## Candidate under review

The working tree targets 2.0.0-beta.3, code 7. Its [changes](CHANGELOG.md)
include new tests and release checks. No CI run, device evidence, signed
artifact or update result from beta.2 qualifies this candidate. See the
[remaining gates](TODO.md) and [validation plan](ROADMAP.md).

The three deployment environments currently admit only `main`. The branch
check in the release workflow requires `2.0.0-beta`. There is no eligible
release ref until explicitly authorized policy changes and tag preparation.
The public environment fingerprints match the signing guide. Secret names
alone cannot verify custody or prove a successful signing operation.
