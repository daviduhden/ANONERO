# ANONERO

Anonymity-focused Monero wallet for Android, with a full wallet flavor (ANON) and a
view-only flavor (NERO).

ANONERO is an Android/Kotlin application with a Jetpack Compose UI and a C++/JNI adapter
over the official Monero `wallet2` engine. The native wallet archives are built separately
from the pinned Monero sources and dependency inputs under `external-libs/`.

## Design priorities

ANONERO is organized around one primary goal: reducing the linkability of the user's
wallet activity and network identity. Privacy and security are essential pillars of that
goal, not substitutes for it.

1. **Anonymity.** Reduce identifiable information, observable metadata, activity
   correlation, and unnecessary trust in third parties. Network anonymity does not imply
   transaction privacy, and neither is a guarantee.
2. **Privacy.** Protect wallet data and metadata from unnecessary disclosure: addresses,
   amounts, notes, transaction history, logs, clipboard, notifications, and network
   destinations.
3. **Security.** Protect funds, keys, backups, software integrity, and communications.
   A secure wallet can still be non-anonymous; security is a prerequisite, not a
   replacement for anonymity.

Monero provides ring signatures, stealth addresses, and confidential amounts. ANONERO
adds explicit transport control, Tor by default, no intentional subaddress reuse, LWS
consent and trust boundaries, airgapped signing flows, and local-exposure controls. None
of these properties is absolute: a compromised device, a malicious remote service, traffic
correlation, or user behavior can still deanonymize activity. See
[`docs/security-model.md`](docs/security-model.md).

## Documentation

| Document | Contents |
| --- | --- |
| [`docs/architecture/overview.md`](docs/architecture/overview.md) | Modules, state flow, wallet lifecycle, persistence, transports, native boundary |
| [`docs/architecture/network-transport.md`](docs/architecture/network-transport.md) | Transport modes, proxy policy, node selection, VPN/I2P limits |
| [`docs/architecture/jni-boundary.md`](docs/architecture/jni-boundary.md) | Kotlin/C++/wallet2 contracts, handles, callbacks, errors |
| [`docs/security-model.md`](docs/security-model.md) | Anonymity, privacy, and security model: adversaries, trust boundaries, invariants, limits |
| [`docs/features.md`](docs/features.md) | Implemented wallet features, anonymity/privacy/security contribution, and limitations |
| [`docs/development.md`](docs/development.md) | Repository layout, conventions, static checks, extension recipes |
| [`docs/build-and-release.md`](docs/build-and-release.md) | Gradle, native build, CI, signing, release |
| [`docs/development-iteration-modernization.md`](docs/development-iteration-modernization.md) | Recent changes and pending CI and device checks |
| [`docs/architecture/repository-state.md`](docs/architecture/repository-state.md) | Audited state, evidence, decisions, blockers |
| [`docs/architecture/dependencies.md`](docs/architecture/dependencies.md) | Dependency inventory and update record |
| [`docs/github-security.md`](docs/github-security.md) | GitHub security integration state, local configuration, and administrative procedures |
| [`.github/SECURITY.md`](.github/SECURITY.md) | Security policy, private vulnerability reporting, and coordinated disclosure |
| [`PROGRESS.md`](PROGRESS.md), [`ROADMAP.md`](ROADMAP.md), [`TODO.md`](TODO.md) | Current progress, priorities, and actionable work |

Agent-specific instructions live in [`AGENTS.md`](AGENTS.md) and `.agents/skills/`.

## Requirements

- Android 10 (API 29) or later.
- Builds from this source cannot be installed or updated on Android 9 or earlier.
- Supported ABIs: `arm64-v8a` and `armeabi-v7a`. There is no `x86_64` native target.

## Security

Report vulnerabilities privately through GitHub Private Vulnerability Reporting at
<https://github.com/daviduhden/ANONERO/security/advisories/new>. Do not open a public
issue for a security problem. See [`.github/SECURITY.md`](.github/SECURITY.md) for
supported versions, scope, report contents, and coordinated disclosure. Never include
seeds, passphrases, PINs, wallet files, keystores, or real addresses in a public report.

GitHub security features and administrative steps are documented in
[`docs/github-security.md`](docs/github-security.md).

## Download

Signed APKs are published on the project’s GitHub Releases page. The release workflow
builds ANONERO and NERO in three APK variants each (arm64-v8a, armeabi-v7a, universal),
signs them with the protected release key, and publishes `SHA256SUMS`.

Do not use APKs from an untrusted mirror. Verify the checksum and signature when distributing
or installing outside the official release page.

## Main features

- Monero only, with Polyseed and legacy seed restore.
- Explicit transport policy: embedded Tor by default, external Tor (Orbot/InviZible), external I2P (i2pd, InviZible, or the official I2P for Android app), system VPN, or a custom SOCKS5 proxy. Tor/I2P/custom fail closed; system VPN is clearnet-only and never falls back. VPN and clearnet custom-proxy use are not equivalent to onion/I2P anonymity.
- Optional Monero Light Wallet Server (LWS) over the selected transport, with a matching
  destination network and TLS required for non-loopback clearnet.
- Passphrase encryption on seeds.
- No intentional subaddress reuse.
- Encrypted v4 backups with a separate password and v1–v3 restore compatibility.
  Use a unique password of at least 12 characters. Store it separately from your seed
  passphrase. You need both to restore, plus the original PIN for a PIN-keyed copy.
  Older apps cannot restore v4. Keep your previous backup until recovery is verified.
- UTXO management: freeze/thaw and coin control.
- Airgapped unsigned/signed transaction and key-image/output exchange over QR/UR.
- Multiple Monero accounts and subaddresses.
- Pay to many.
- Message signing and verification.
- Stealth mode: redacted notifications, hidden amounts, optional auto-lock, no persisted logs.
- Separate decoy wallet with an optional duress PIN.
- Secure wipe of the active profile.
- No analytics, telemetry, crash-reporting SDK, remote config, or tracking identifiers.
- English, Spanish (Spain), Russian, and Simplified Chinese UI with an in-app language selector.

## Architecture at a glance

```mermaid
flowchart LR
    UI["Compose UI"] --> VM["ViewModels"]
    VM --> State["WalletState"]
    State --> Handler["AnonWalletHandler"]
    Handler --> Wallet["Wallet / WalletManager"]
    Wallet --> JNI["C++ JNI adapter"]
    JNI --> W2["Monero wallet2 static archives"]
    Handler --> Transport["TransportController"]
    Transport --> Tor["TorService (default)"]
    Transport -. SOCKS5 / VPN .-> W2
```

`WalletState` is the UI-facing source of truth. `AnonWalletHandler` opens/closes the wallet,
resolves the profile, applies the proxy, configures the daemon/LWS, and wipes. One managed
wallet exists per process; the decoy and backup re-keying use explicitly unmanaged wallets.
See the architecture document for the complete flow.

## Build from source

The build has two parts:

1. **Native archives.** `external-libs/` builds official Monero `v0.18.5.4` plus the pinned
   ANONERO wallet-API patch series, and the required dependencies, in a reproducible
   container. The Monero source is a pinned submodule; changes are applied as patches, not
   as edits to the submodule.
2. **Android APK.** Gradle compiles the Kotlin app and the C++ JNI adapter, then packages
   the prebuilt archives into the `anon` or `nero` flavor.

```sh
git clone --recurse-submodules https://github.com/daviduhden/ANONERO.git
cd ANONERO

cd external-libs
sudo make android     # arm64-v8a + armeabi-v7a
sudo make linux       # optional desktop libanonero.so
sudo make             # all targets
```

If the repository was cloned without submodules, run
`git submodule update --init --recursive` before building.

`sudo` is only needed because the build drives Docker or Podman. Use `CONTAINER=podman` for a
rootless Podman setup. The first build downloads several hundred megabytes; parallelism
defaults to `nproc` and can be overridden with `make NPROC=4`.

Open the repository in Android Studio and build the `anon` or `nero` flavor. The Android
build consumes `external-libs/arm64-v8a` and `external-libs/armeabi-v7a`.

**Current checkout note:** the pinned ANONERO patch series is present under
`external-libs/patches/` and applies cleanly to the pinned commit, but the Monero submodule
is uninitialized locally; CI builds the native archives, both debug APKs, and runs the
API 35 smoke tests. See [`external-libs/patches/README.md`](external-libs/patches/README.md) and
[`docs/architecture/repository-state.md`](docs/architecture/repository-state.md).

For the full build/release pipeline, including CI jobs, signing, and artifact checks, see
[`docs/build-and-release.md`](docs/build-and-release.md).

## Anonymity, privacy, security, and limitations

- Anonymity depends on the selected transport, the remote services, the device, and user
  behavior. Tor hides the network path, not transaction amounts, timing, or sync patterns.
  I2P and VPN have different trust models; a VPN flag does not prove per-app routing or
  leak protection.
- LWS sees the public address and view key and is treated as untrusted. It is optional and
  is not a full node; its destination must match the selected transport and non-loopback
  clearnet requires TLS.
- The decoy wallet is separation of wallet files and secrets, **not** plausible deniability
  and not network anonymity.
- Stealth mode reduces casual local exposure; it is not anonymity and does not defeat root,
  accessibility services, or screen capture.
- The recovery seed and passphrase are the ultimate recovery path. Back them up offline.
- The wallet password is a random secret wrapped by Android Keystore; the PIN gates access
  to it. A Keystore reset or device change can make the device-local wallet unreadable.
- Existing backups include v1/v2 compatibility paths. Do not write new data with the legacy
  unauthenticated format.

Read [`docs/security-model.md`](docs/security-model.md) before changing key handling,
transactions, backups, Tor/LWS, profile isolation, logging, or any user-facing behavior
that can affect linkability.

## Project layout

| Path | Purpose |
| --- | --- |
| `app/` | Android application and JNI adapter |
| `external-libs/` | Pinned Monero and native dependency build |
| `scripts/` | Static JNI and localization checks |
| `.github/workflows/` | CI, signing, and release |
| `docs/` | Technical documentation |
| `.agents/` | Agent instructions and skills |
| `AGENTS.md` | Repository-wide contributor/agent contract |

## Development

Use [`docs/development.md`](docs/development.md) for conventions, state/threading rules,
persistence rules, static checks, and recipes for adding screens, preferences, native
methods, dependencies, or migrations.

Agent work must not compile, run tests, or execute workflows locally; CI is authoritative.
No commit or push is performed without explicit supervisor authorization.

## Disclaimer

Be sure to back up your wallet recovery seed AND passphrase. ANON enforces passphrase
encryption on all seeds. The maintainers are not responsible for lost or stolen funds.

## License and attribution

ANONERO is distributed under the Apache License 2.0. See [`LICENSE`](LICENSE) and
[`NOTICE`](NOTICE). The project includes code derived from Monerujo; the original copyright
and license notices apply to those portions.


### Continued source hardening (CI pending)

The current working tree adds retained ownership/retry for auxiliary wallets, atomic
JNI output/history snapshots and four model constructor checks, coherent multi-recipient
validation, guarded account/output actions and stale signature-result rejection. Legacy
proxy setup now uses the common transport editor. All repository workflows are
dispatch-only and owner-gated; release embeds the synchronized required suite. See
[iteration report](docs/development-iteration-2026-11.md) for evidence and limitations.
