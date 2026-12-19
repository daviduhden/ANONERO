# Security Policy

## Supported versions

ANONERO currently maintains a single development line on `main`. There are no
maintained release branches. Security fixes are prepared for `main` and shipped in the
next published release; only the latest release published on the [GitHub Releases
page](https://github.com/daviduhden/ANONERO/releases) is supported for security fixes.
Older releases, debug builds, `stageNet` builds, and locally built APKs are not
separately supported.

If no release has been published yet, security fixes apply to the current `main`
branch.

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
channel. Private vulnerability reporting is enabled for this repository. If you cannot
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

The maintainer will use the private advisory to assess the report, reproduce the issue,
and coordinate a fix. No fixed response or resolution deadline, bug bounty, or monetary
reward is promised. Information will remain private until the maintainer publishes a
security advisory or mutually agrees to disclosure with the reporter. Please keep the
report and any attachments private until then.

## Assessment and remediation

For a confirmed vulnerability, the maintainer will:

1. keep the discussion and fix in a draft GitHub Security Advisory and, when needed, a
   temporary private fork;
2. identify affected versions or commits, determine the fix, and add regression tests
   where possible;
3. request a CVE identification number from GitHub when a CVE is appropriate, and
   include the fixed version in the advisory before publishing;
4. coordinate publication with the release that contains the fix, updating the release
   notes or changelog where the project tracks them;
5. credit the reporter in the advisory if they request it and accept the credit.

Reports are handled through GitHub Security Advisories. Do not put vulnerability
details in public issues, pull requests, CI logs, or documentation. If a credential is
exposed, revoke or rotate it through its issuer immediately and tell the maintainer
which location was affected without reproducing the secret value.

Published advisories are listed on the repository's [security advisories
page](https://github.com/daviduhden/ANONERO/security/advisories) and are published to
the GitHub Advisory Database where applicable.

## Dependency and supply-chain security

ANONERO pins direct Android dependencies in `gradle/libs.versions.toml`, native source
and toolchain inputs by version and hash in `external-libs/build.sh`, the Monero source
by git submodule and patch series, and GitHub Actions by full commit SHA. GitHub
dependency graph, Dependabot alerts, Dependabot security updates, secret scanning, and
push protection are enabled. Dependabot version updates are configured in
`.github/dependabot.yml`.

Report a vulnerability in an ANONERO dependency privately if the issue affects this
project's usage, build, or release artifacts. Dependency updates must preserve the
version, hash, patch-series, and compatibility rules in `AGENTS.md` and
`external-libs/AGENTS.md`. See [docs/github-security.md](../docs/github-security.md) for
the repository's GitHub security configuration and administrative procedures.
