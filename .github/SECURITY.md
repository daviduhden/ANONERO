# Security Policy

## Supported versions

Security fixes are developed on `main`. Development and releases use `main`;
do not create release branches. Only the latest published
[release](https://github.com/daviduhden/ANONERO/releases) receives security
support. Older releases, debug builds, `stageNet` builds, and local builds have
no separate support policy.

## Scope

In scope:

- the ANONERO Android application (ANON full wallet and NERO view-only flavor);
- the project-owned C++ JNI adapter, Kotlin/Compose code, local storage, backup
  encryption, PIN/Keystore handling, transport routing, LWS configuration, and decoy
  or stealth features;
- the native build definitions and pinned patch series under `external-libs/`;
- the static checks, GitHub Actions workflows, signing/release checks, and
  documentation in this repository.

Out of scope unless the project's integration is the cause:

- vulnerabilities in the upstream Monero project or its `wallet2` engine; report those
  to the [Monero project](https://github.com/monero-project/monero);
- vulnerabilities in Android, Gradle, or a third-party library that affect ANONERO
  only through upstream default behavior; report those upstream, and tell the
  ANONERO maintainer when a dependency change is needed;
- GitHub platform or hosted-runner issues; report those to GitHub.

## Reporting a vulnerability

Use [GitHub Private Vulnerability Reporting](https://github.com/daviduhden/ANONERO/security/advisories/new)
for security vulnerabilities. This is the preferred and only documented private
channel. If you cannot
open the form, open the repository's **Security and quality** tab and select **Report a
vulnerability**.

Do not open a public issue, pull request, discussion, or comment with vulnerability
details, proof-of-concept code, secrets, or wallet data. Please avoid public disclosure
until the report has been assessed and a coordinated advisory or fix is ready.

A useful report includes:

- a concise summary and the affected component or file path;
- the affected version, commit, flavor (ANON or NERO), build type, and Android/device
  environment;
- the impact on funds, keys, anonymity, privacy, or security, including any linkability
  or metadata exposure;
- clear reproduction steps or a minimal proof of concept that does not contain real
  wallet data;
- relevant redacted logs or traces (never include seeds, passphrases, PINs, wallet
  passwords, Keystore material, backup contents, node credentials, or real addresses);
- any suggested fix or mitigation, if known.

The GitHub form also asks for a summary, details, proof of concept, and impact.
Reporting is private; the maintainer and reporter can discuss the issue in the draft
security advisory.

## Coordinated disclosure

The private advisory is used to assess the report, reproduce the issue, and coordinate
a fix. No fixed response or resolution deadline, bug bounty, or monetary reward is
promised. Information is kept private until a security advisory is published or
disclosure is mutually agreed with the reporter. Please keep the report and any
attachments private until then.

## Assessment and remediation

For a confirmed vulnerability, the remediation process uses:

1. a draft GitHub Security Advisory and, when needed, a temporary private fork for
   discussion and the fix;
2. identified affected versions or commits and a fix with regression tests where
   possible;
3. a GitHub CVE identification request when appropriate, with the fixed version included
   in the advisory before publishing;
4. publication coordinated with the release that contains the fix, updating release
   notes or changelog where the project tracks them;
5. reporter credit in the advisory when requested and accepted.

Reports are handled through GitHub Security Advisories. Do not put vulnerability
details in public issues, pull requests, CI logs, or documentation. If a credential is
exposed, revoke or rotate it through its issuer immediately and tell the maintainer
which location was affected without reproducing the secret value.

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
