# Contributing

Read the [development guide](docs/development/README.md) and
[code of conduct](CODE_OF_CONDUCT.md). Keep each pull
request focused on one problem and include the steps to reproduce it with
synthetic data. Describe the expected behavior, the change, and the checks
you ran. Identify any device or network behavior that still needs validation.

Verify changes before submission. You are responsible for the correctness
of your contribution and any regressions, regardless of the tools you use.
There is no tool disclosure requirement.

## Get started

1. Read the [security model](docs/security/threat-model.md) for the affected
   wallet, profile and transport.
2. [Build a debug APK](docs/build-and-release.md#build-from-source)
   in a fresh checkout. Use a disposable wallet without funds.
3. Choose [regression tests](docs/development/README.md#choosing-tests)
   and [static checks](docs/development/README.md#static-validation). Review
   both ANON and NERO whenever they share the changed code.

## Security reports

[Report vulnerabilities privately](https://github.com/daviduhden/ANONERO/security/advisories/new).
Keep details out of public issues, comments, discussions and pull requests.
The [security policy](.github/SECURITY.md) explains scope, supported
versions and coordinated disclosure.

Keep recovery seeds, passphrases, PINs, wallet files, real addresses, node
and proxy credentials, keystores and tokens out of reports, fixtures, logs
and artifacts. Revoke exposed credentials through their issuer immediately.
Keep signing properties and `.env` files out of commits. Preserve the
`.gitignore` and `external-libs/.dockerignore` exclusions. Use signing
secrets only in the [matching protected environment](docs/android-release-signing.md#key-custody).

## Design expectations

**Protect anonymity first.** Review privacy and security before submitting a change.

- Explain how it affects linkability, metadata exposure, and trust in remote services.
- Do not add tracking, persistent identifiers, analytics, or network paths outside the
  selected transport.
- Preserve fail-closed transport behavior and the LWS consent/trust rules.
- Document residual anonymity, privacy, and security limits instead of claiming guarantees.
- Add or update tests and documentation when behavior or guarantees change.

Before changing sensitive behavior, describe the affected assets,
trust boundaries, failure cases, upgrade behavior, tests and rollback
plan. Identify what still needs device or network verification.
Static review and passing tests alone cannot establish anonymity or security.
