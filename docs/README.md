# ANONERO documentation

## Use the wallet

- [Getting started](getting-started.md) covers installation, recovery, backups, and connection problems.
- [APK verification](android-release-signing.md) lists the trusted package names and signing fingerprints.
- [Features](features.md) explains what each app and profile can do.
- [Security model](security-model.md) explains who can observe wallet activity and where protections end.
- [Security policy](../.github/SECURITY.md) explains how to report a problem privately.

## Work on the code

Start with the [contribution guide](../CONTRIBUTING.md) and [development guide](development.md).

- [Agent coordination](../.agents/skills/agent-coordination/SKILL.md) covers prompt sequencing, subagent synchronization, ownership, and completion gates.
- [Architecture overview](architecture/overview.md) follows wallet operations through the app.
- [Kotlin and C++ boundary](architecture/jni-boundary.md) covers native ownership and callbacks.
- [Network transport](architecture/network-transport.md) covers routing and failure handling.
- [Dependencies](architecture/dependencies.md) and [native patches](../external-libs/patches/README.md) explain how to review upstream changes.

## Maintain the project

- [Build and release](build-and-release.md) covers build inputs, tests, and publication.
- [CI troubleshooting](ci/README.md) explains how to investigate a failed check.
- [GitHub security](github-security.md) covers repository settings and release access.
- [Signing key recovery](android-release-signing.md#recover-a-signing-key) is for release maintainers.
- [Instruction validation](agent-knowledge-validation.md) covers checks for repository guidance.

## Release readiness

Read the [candidate changes](../CHANGELOG.md), [baseline evidence](../PROGRESS.md),
[validation matrix](../ROADMAP.md) and [open gates](../TODO.md) together.

Read the [native LWS client guide](architecture/light-wallet-server.md) for wire compatibility, server requirements and the division between Android and wallet2.
