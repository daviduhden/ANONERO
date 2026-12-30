# Security policy

[Report a vulnerability privately](https://github.com/daviduhden/ANONERO/security/advisories/new).
If the direct link fails, open the repository's **Security and quality**
tab and choose **Report a vulnerability**. GitHub Private Vulnerability
Reporting is the project's only documented private channel.

Do not share vulnerability details, proof of concept code or attachments
in public issues, pull requests, comments or discussions. If a credential
was exposed, revoke or rotate it through its issuer immediately. Tell the
maintainer where the exposure occurred without reproducing the value.

## Supported versions

Only the latest [published release](https://github.com/daviduhden/ANONERO/releases)
receives security support. Older versions, debug, `stageNet` and local
builds have no separate support policy. Security fixes and releases use
`main`. Coordinate private fixes through the advisory before integrating
them into `main`. The [release record](../docs/reference/release-history.md)
maps public APK versions to source revisions.

## Scope

Report problems with ANON or NERO, including the following components.

- Kotlin, Compose, the JNI adapter, storage, backup encryption, PIN and
  Keystore handling, routing, LWS configuration, decoy and stealth features.
- Native build definitions and patches in `external-libs/`.
- Static checks, GitHub Actions, signing, release checks and documentation.

For problems caused by upstream behavior, contact the
[Monero project](https://github.com/monero-project/monero) for wallet2,
the relevant Android, Gradle or library maintainers for dependencies,
or GitHub for its platform and hosted runners. Alert ANONERO privately
when integration, a dependency update or a distributed build is involved.

If a report concerns a download, compare the
[APK and signing certificate](../docs/android-release-signing.md#check-the-signer-before-installing)
before installing. If it concerns a payment that may have left your
device, [check its status](../docs/user/troubleshooting.md#submission-was-interrupted)
before considering another submission. Keep the original wallet intact.

## Reporting a vulnerability

In the private advisory, include the following details.

- A summary and affected component or file.
- Version, commit, app, build type, Android version and device environment.
- Impact on funds, keys, anonymity or privacy, including possible links
  between activities and any metadata exposed.
- Steps or a minimal proof of concept using synthetic data, with a
  suggested mitigation if available.
- For a routing issue, identify the transport and whether the app used
  RPC or a light wallet server. Use a synthetic endpoint or omit the host.
  Explain any profile or service change without naming the wallet.
- Only relevant, redacted traces. Never include wallet files, seeds,
  passphrases, PINs, passwords, Keystore material, backups, node or
  proxy credentials or real addresses.

## Coordinated disclosure

Maintainers use the private advisory to assess the report, reproduce
the problem and coordinate a fix. The project promises no response
deadline, bug bounty or monetary reward. Keep the report and its
attachments private until an advisory is published or both parties
agree to disclosure.

## Assessment and remediation

For confirmed vulnerabilities, maintainers take these steps.

1. Open a draft GitHub Security Advisory. Use a temporary private fork
   when needed for discussion and remediation.
2. Identify affected versions or commits and prepare a fix with
   regression tests where possible.
3. Request a CVE through GitHub when appropriate. Include the fixed
   version in the advisory before publication.
4. Coordinate disclosure with the release containing the fix and
   update release notes or the changelog.
5. Credit the reporter when requested and accepted.

Keep vulnerability details out of CI logs and public documentation.

Published advisories are listed on the repository's [security advisories
page](https://github.com/daviduhden/ANONERO/security/advisories) and are published to
the GitHub Advisory Database where applicable.

## Dependency and supply-chain security

The [dependency inventory](../docs/architecture/dependencies.md)
identifies the version catalog, native archives and checksums, container
digest, Monero gitlink and pinned actions. The
[patch record](../external-libs/patches/README.md) distinguishes local
changes from upstream code. A declared version alone cannot establish
the resolved graph or what reached the APK.

Report a dependency issue privately if it affects the project, its
build or a distributed artifact. Identify the affected configuration or
ABI when possible. Check [repository security settings](../docs/development/github-security.md)
for Dependabot coverage, manual review and distribution protections.
