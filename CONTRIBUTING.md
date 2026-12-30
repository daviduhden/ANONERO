# Contributing

Read the [development guide](docs/development/README.md) and
[code of conduct](CODE_OF_CONDUCT.md). Keep each pull
request focused on one problem and include the steps to reproduce it with
synthetic data. Describe the expected behavior, the change, and the checks
you ran. Identify any device or network behavior that still needs validation.

Verify changes before submission. You are responsible for the correctness
of your contribution and any regressions, regardless of the tools you use.
There is no tool disclosure requirement.

## Choose where to contribute

| Change | Read first |
| --- | --- |
| A user guide or translation | [Wallet guides](docs/README.md#use-the-wallet) and [terminology](docs/reference/terminology.md) |
| Android screens and wallet sessions | [Compose UI](docs/architecture/design-system.md) and [lifecycle](docs/architecture/overview.md) |
| Wallet2 or JNI | [Native ownership](docs/architecture/jni-boundary.md) and [patch provenance](external-libs/patches/README.md) |
| A transport or light wallet change | [Routing policy](docs/architecture/network-transport.md) and [LWS protocol](docs/architecture/light-wallet-server.md) |
| Build inputs or packaging | [Dependencies](docs/architecture/dependencies.md) and [CI diagnostics](docs/development/ci.md) |

Keep instructions for a released app consistent with its tagged source.
Label development changes separately. Link to the owning guide for
commands, compatibility tables and version information. Check links
and headings after a move. Preserve license text and attribution.

## Get started

1. Read the [security model](docs/security/threat-model.md) for the affected
   wallet, profile and transport.
2. For code changes, [build a debug APK](docs/build-and-release.md#build-from-source)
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
- If a provider fails, keep the wallet offline. Require explicit consent
  before disclosing a view key to a light wallet server (LWS).
- Document residual anonymity, privacy, and security limits instead of claiming guarantees.
- Add or update tests and documentation when behavior or limits change.

Before changing sensitive behavior, describe the affected assets,
trust boundaries, failure cases, upgrade behavior, tests and rollback
plan. Identify what still needs device or network verification.
Static review and passing tests alone cannot establish anonymity or security.
