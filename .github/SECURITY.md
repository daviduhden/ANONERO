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
`main`. Keep fixes on this branch.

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

## Reporting a vulnerability

In the private advisory, include the following details.

- A summary and affected component or file.
- Version, commit, app, build type, Android version and device environment.
- Impact on funds, keys, anonymity or privacy, including possible links
  between activities and any metadata exposed.
- Steps or a minimal proof of concept using synthetic data, with a
  suggested mitigation if available.
- Only relevant, redacted traces. Never include wallet files, seeds,
  passphrases, PINs, passwords, Keystore material, backups, node or
  proxy credentials or real addresses.

## Coordinated disclosure

The private advisory is used to assess the report, reproduce the issue, and coordinate
a fix. No fixed response or resolution deadline, bug bounty, or monetary reward is
promised. Information is kept private until a security advisory is published or
disclosure is mutually agreed with the reporter. Please keep the report and any
attachments private until then.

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

ANONERO pins direct Android dependencies in `gradle/libs.versions.toml`, native source
and toolchain inputs by version and hash in `external-libs/build.sh`, the container base
image digest in `external-libs/Makefile` and `external-libs/Containerfile`, the Monero
source by git submodule and patch series, and GitHub Actions by full commit SHA.
Dependabot version updates are configured in `.github/dependabot.yml`.

Report a vulnerability in an ANONERO dependency privately if the issue affects this
project's usage, build, or release artifacts. Dependency updates must preserve the
[version and compatibility requirements](../docs/architecture/dependencies.md)
and [patch provenance](../external-libs/patches/README.md). See [docs/development/github-security.md](../docs/development/github-security.md) for
the repository's GitHub security configuration and administrative procedures.
