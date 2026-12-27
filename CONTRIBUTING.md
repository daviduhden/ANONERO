# Contributing

Start with the [development guide](docs/development/README.md). Keep each pull
request focused on one problem and include the steps to reproduce it with
synthetic data. Describe the expected behavior, the change, and the checks
you ran. Identify any device or network behavior that still needs validation.

Verify changes before submission. You are responsible for the correctness
of your contribution and any regressions, regardless of the tools you use.
There is no tool disclosure requirement.

## Security reports

Do not report security vulnerabilities in public issues, pull requests, discussions, or
comments. Use GitHub Private Vulnerability Reporting at
<https://github.com/daviduhden/ANONERO/security/advisories/new>. See [`.github/SECURITY.md`](.github/SECURITY.md)
for supported versions, scope, report contents, coordinated disclosure, and the
dependency policy.

Never include recovery seeds, passphrases, PINs, wallet files, keystores, API tokens, or
real addresses in a report, issue, commit, test fixture, log, or CI artifact. Revoke any
exposed credential with its issuer before discussing the affected location.

## Secrets and credentials

Do not commit keystores, signing properties, `.env` files, private keys, tokens, or
credentials. Use GitHub Actions secrets and variables only in the matching protected
environment, keep `.gitignore` and `external-libs/.dockerignore` exclusions intact, and
redact node or proxy credentials from logs and reports.

## Design expectations

ANONERO is an anonymity-focused Monero wallet. **Anonymity is the primary product goal**;
privacy and security are required supporting pillars. When proposing a change:

- explain how it affects linkability, metadata exposure, and trust in remote services;
- do not add tracking, persistent identifiers, analytics, or network paths outside the
  selected transport;
- preserve fail-closed transport behavior and the LWS consent/trust rules;
- document residual anonymity, privacy, and security limits instead of claiming guarantees;
- add or update tests and documentation when behavior or guarantees change.

Before changing sensitive behavior, identify the affected assets and trust
boundaries in the [threat model](docs/security/threat-model.md). Describe failure
cases, upgrade behavior, tests and a rollback plan. Use the
[build guide](docs/build-and-release.md) for a local development build and
the [test guide](docs/development/README.md#choosing-tests) to choose coverage.
Keep private diagnostics out of the pull request.

A static review or a passing test suite is not proof of anonymity or security.
