# Development guide

Start with the [contribution guide](../../CONTRIBUTING.md) and the
[security model](../security/threat-model.md). Identify which wallet flavor, profile,
and network path your change affects. A shared screen can run in ANON and
NERO, but only ANON can spend. Keep that distinction in both the UI and the
underlying wallet operation.

For your first checkout, [build a debug APK](../build-and-release.md#6-build-from-source-as-a-contributor),
[run the tests](#run-tests-locally), and [debug a disposable wallet](#debug-a-wallet-session).
To trace an operation, start with the [architecture diagram](../architecture/overview.md),
then follow the [JNI calls](../architecture/jni-boundary.md),
[network route](../architecture/network-transport.md) or
[light wallet client](../architecture/light-wallet-server.md).

## Repository layout

| Path | Contents |
| --- | --- |
| [`app/src/main/java/dev/uhden/`](../../app/src/main/java/dev/uhden) | Kotlin application, services, models, UI, and utilities |
| [`app/src/main/cpp/`](../../app/src/main/cpp) | C++ JNI adapter |
| [`app/src/main/res/`](../../app/src/main/res) | Strings, themes, drawables, and XML rules |
| [`app/src/test/`](../../app/src/test) | JVM tests |
| [`app/src/androidTest/`](../../app/src/androidTest) | Instrumented tests |
| [`external-libs/`](../../external-libs) | Pinned Monero submodule, patches, and native dependency build |
| [`scripts/`](../../scripts) | Static checks, report validation, and workflow maintenance |
| [`.github/workflows/`](../../.github/workflows) | Manual workflows for tests, release packaging and repository checks |
| [`docs/`](..) | Architecture, security, features, and distribution guides |

## Build requirements

The single `:app` module targets Android devices running Android 10 (API 29)
or later on `arm64-v8a` or `armeabi-v7a`. CI uses JDK 17 and the checked-in
Gradle wrapper. The wrapper properties pin the distribution checksum.
The app compiles the JNI adapter against static archives produced from
the pinned Monero submodule and patch series in `external-libs/`.

Use the [build instructions](../build-and-release.md#6-build-from-source-as-a-contributor)
for the commands and the [dependency guide](../architecture/dependencies.md)
to find the pins. Start with a clean checkout when changing Monero revisions.
The native preparation step applies patches inside the submodule and initializes
additional dependencies.

## Code conventions

### Kotlin

- Official Kotlin style; four-space indentation; explicit imports.
- Keep wallet2 calls off the main thread. Use `viewModelScope`, service scopes, or
  `Dispatchers.IO` as the surrounding code does.
- Preserve `CancellationException`; do not swallow it in a generic `catch`.
- Use `Timber` for logging. Do not add `android.util.Log` outside the existing `AnonLogTree`
  recursion fallback and Logs-screen severity constants.
- Do not log seeds, passphrases, PINs, wallet passwords, Keystore material, node
  credentials, or proxy credentials.
- Evaluate anonymity impact for every change: no tracking, telemetry, analytics, new
  persistent identifiers, transport bypass, or new correlation metadata. Document residual
  linkability and limits.
- Use string resources for user-visible text. Add every new string to all supported locales
  and preserve format placeholders.
- Comments explain *why*, contracts, invariants, or non-obvious failure behavior. Do not
  restate a line of code.
- Add KDoc to public/non-obvious APIs, especially state owners, services, native facades,
  migrations, and security-sensitive methods.

### Compose

- Hoist state out of composables; collect it from the ViewModel/`WalletState`.
- Keep composables free of wallet, Tor, and cryptographic logic.
- Use the existing routes, theme tokens, and reusable components.
- Keep `FLAG_SECURE` and the lock overlay intact.
- Do not put real wallet data in previews.

### C++/JNI

- Review the [JNI ownership rules](../architecture/jni-boundary.md#track-native-ownership).
- Use the existing scoped helpers; check and release every JNI resource.
- Never let a C++ exception cross the boundary.
- Keep Kotlin `external` declarations, JNI exports, and constructor signatures in sync.
- C++/JNI is the permanent native boundary; do not add another native runtime or FFI layer.

### Shell, Gradle, workflows

- Keep pins and checksums together.
- Do not add an unverified download or a mutable action tag.
- Keep workflow permissions minimal and release signing inside the protected environment.
- Do not add a cache to the publishing job.

## State, services, and threading

- `WalletState` is the UI-facing source of truth. Add flows there or in a screen ViewModel;
  do not create a parallel wallet cache.
- `WalletManager` owns one managed wallet. Use unmanaged wallets only for the decoy and
  backup copy. Retain ownership until native close succeeds. Never delete
  files or credentials while a managed or auxiliary wallet may still use them.
- `AnonWalletHandler` owns open/close, profile resolution, transport application, daemon, LWS, and wipe.
- `MoneroHandlerThread` receives callbacks on the calling wallet2 thread.
  JNI retains this listener without starting a separate JVM thread. Recheck
  the session and transport before reconnecting. Keep offline wallets offline.
- `AnonNeroService` keeps sync alive and publishes notifications; it does not own the wallet.
- `TransportController` (in `network/`) owns mode policy, proxy validation, VPN checks, and the node-network matrix. `TorService` owns only the embedded daemon.
- Security-sensitive operations must be serialized or guarded; a failed close/switch must
  not leave two profiles referenced at once.

## Persistence rules

- Use `AnonConfig.PREFS` (`anonPref`) for wallet preferences, hashes, and profile keys.
  The Koin qualifier is `WALLET_PREFERENCES`; the string `walletPref` is the qualifier,
  not the file name. `KeyStoreHelper` uses a separate `wallet` preferences file
  (`WALLET_PASS_PREFS_NAME`) for wrapped wallet secrets (`walletSecret-` entries).
- Use `commit = true` for security-relevant writes that must be durable before the next step.
- Put profile-dependent values behind `WalletProfileStore`.
- Add new cache files to the startup/wipe cleanup paths.
- Never write wallet files, keys, seeds, or decrypted backups outside app-private storage.
- Write v4 backups with an independent password. Keep the v1–v3 readers and
  the explicit v4 wallet credential type. A failed seed credential check must
  never trigger a PIN retry for a seed-keyed v4 copy.
- Do not change Keystore aliases, prefixes, PIN format, or profile file names casually.

## Common change recipes

### Add a screen

1. Add a serializable route in `ui/home/graph/routes/` or the onboarding graph.
2. Register it in `HomeGraph.kt`/`Home.kt` or `OnboardingGraph.kt`.
3. Add a ViewModel if the screen has state; register it in `di/AppModule.kt`.
4. Add strings to base, `es-rES`, `ru-rRU`, and `b+zh+Hans`.
5. Run `python3 scripts/check-i18n.py`.
6. Check lock/stealth/back behavior.

### Add a preference

1. Add a named constant in `util/Prefs.kt`.
2. Decide whether it is profile-dependent; if so, add a key mapping in
   `WalletProfileStore`.
3. Give it a default and a migration note.
4. Add it to the correct wipe/remove path.
5. Use `commit = true` if it is security-relevant.

### Add a native method

1. Trace a similar [JNI call](../architecture/jni-boundary.md#trace-a-call) and identify the owner of each argument and result.
2. Add the Kotlin `external` declaration and a safe wrapper.
3. Add the `Java_dev_uhden_*` export with the exact signature.
4. Update constructor signatures if a model is involved.
5. Run `python3 scripts/check-jni-contract.py`.
6. Require CI `native` and, for behavior, instrumented tests.

### Add a dependency

1. Add it to `gradle/libs.versions.toml`.
2. Review license, maintenance, transitive dependencies, and Android compatibility.
3. Do not add a direct dependency in `app/build.gradle.kts` without a catalog entry.
4. Record the reason and pending validation in `docs/architecture/dependencies.md`.
5. Do not add another native runtime or FFI layer; native code stays C++/JNI.

### Change a persisted format

Preserve a fixture, add the read path first, make the
migration idempotent and rollback-safe, and keep the old restore path until a deprecation
decision exists.

## Static validation

Run the checks relevant to the files you changed from the repository root.
The following commands inspect sources and configuration without building
the app. Use the repository settings for each linter.

```sh
python3 scripts/check-jni-contract.py
python3 scripts/check-i18n.py
python3 scripts/check-anonymity-boundaries.py
python3 scripts/check-native-diagnostics.py
python3 scripts/check-kotlin-cancellation.py
python3 scripts/sync-release-test-jobs.py --check
bash -n external-libs/build.sh
bash -n external-libs/patches/apply.sh
git ls-files -z '*.kt' '*.kts' | xargs -0 ktlint
clang-format --dry-run --Werror app/src/main/cpp/anonero.cpp app/src/main/cpp/anonero.h
ruff check scripts && ruff format --check scripts
git ls-files -z '*.sh' | xargs -0 shfmt -d -i 4 -ci
git ls-files -z '*.sh' | xargs -0 shellcheck -x
yamllint .github/workflows
actionlint .github/workflows/*.yml
zizmor .github/workflows
git diff --check
```

`check-i18n.py` also rejects unescaped Android string apostrophes and invalid string escape
sequences; a passing XML parse alone is not sufficient.

The release workflow embeds the test jobs. When editing shared jobs, change
`.github/workflows/test.yml` first, regenerate the marked section with
`python3 scripts/sync-release-test-jobs.py --write`, and review the diff in
both workflows. The `--check` option detects drift without writing files.

## Choosing tests

- Cover parsing, formatting, migrations, and archive rules in `app/src/test/`.
  For example, `SigningSummaryTest` checks the wallet2 review-summary parser.
- Add regression cases for static checks under `scripts/tests/`.
- Use instrumented tests for native behavior, UI rendering, permissions,
  lock transitions, and profile switching. Changes to live network routing,
  VPN transitions, DNS, IPv6, or LWS reconnection also need device checks
  with the relevant providers.
- Cover both flavors. Include a failure case for rejected credentials, a
  missing transport, or a stale wallet session whenever that case applies.
  Keep real wallet data out of fixtures and reports.

## Run tests locally

Use the repository root and the JDK and SDK from the
[build guide](../build-and-release.md#6-build-from-source-as-a-contributor).
For a short feedback loop, select one JVM test. Then check both flavors and
run the Python regression suite when changing the source checks.

```sh
./gradlew :app:testAnonDebugUnitTest --tests 'dev.uhden.model.SigningSummaryTest'
./gradlew --continue :app:testAnonDebugUnitTest :app:testNeroDebugUnitTest
./gradlew --continue :app:lintAnonDebug :app:lintNeroDebug
python3 -m unittest discover -s scripts/tests
```

Open the per-task HTML reports in `app/build/reports/tests/` and the lint
reports in `app/build/reports/`. A failed configuration or compilation step
can prevent a report from being generated. Check each command's exit status
and the report from the current invocation.

For connected tests, prepare both native archives first. Use a dedicated test
device running Android 10 or later with an ARM ABI supported by both apps.
Connect just that device, authorize debugging and confirm its entry in
`adb devices`. Installation and cleanup can replace existing debug app data.
Run each flavor separately with ABI splits disabled so Gradle can select one APK.

```sh
./gradlew -PanonDisableSplits=true :app:connectedAnonDebugAndroidTest
./gradlew -PanonDisableSplits=true :app:connectedNeroDebugAndroidTest
```

Inspect each flavor under `app/build/outputs/androidTest-results/`. For a
change to a wallet or network boundary, choose additional cases from the
[regression checklist](ci.md#wallet-regression-checklist). Record the
device API, ABI, variant and outcome. Keep raw device logs private.

## Debug a wallet session

1. Open the root project in Android Studio after building the native archives.
   Select `anonDebug` or `neroDebug` in Build Variants. **Debug uses mainnet.**
   Use a new disposable wallet without funds. For stagenet select `anonStageNet`
   or `neroStageNet` and configure a matching endpoint and transport.
2. Start the app with Debug on the dedicated device. For an unexpected UI
   state, break at the ViewModel action, then inspect the transition in
   `WalletState` and the corresponding `AnonWalletHandler` operation.
   Compare the active profile and account before and after a suspended call.
3. For a native failure, select the Dual debugger and set a breakpoint in the
   matching `Java_dev_uhden_*` export in `app/src/main/cpp/anonero.cpp`.
   Confirm Android Studio loaded `libanonero.so` for the installed ABI.
   The prebuilt archives can limit source-level stepping into wallet2.
   For a startup error, first [check JNI lookups](../architecture/jni-boundary.md#keep-kotlin-and-native-declarations-in-sync).
4. Repeat without breakpoints. Pausing a thread changes timeout and callback
   behavior. For route loss, check that the wallet remains offline until the
   selected route is available again. Never bypass proxy or TLS checks to
   make a failure disappear.

Debugger memory, logs and screenshots can expose secrets even on a locked
screen. Keep them out of issue reports. Share only redacted steps, exception
types and relevant source locations. Disconnect the debugger and revoke
debugging authorization when finished.

## Reading CI results

Keep development and releases on `main`. Use protected annotated `v<SemVer>` tags
for releases, including `v2.4.0` for Android version 2.4.0. Repository
workflows require manual dispatch and an owner authorization check. The [Tests workflow](../../.github/workflows/test.yml) runs JVM tests
and Android Lint for both flavors. Separate jobs check the JNI contract,
localization, and the Kotlin/C++ source layout. The native job builds the
archives. Assembly links the JNI library and checks the API 29 floor.
The optional instrumented job runs on API 35 with ARM translation. A
skipped job provides no device coverage.

Check the revision, exit status, and reports for both flavors. A passing
build alone cannot establish that the wallet behaves correctly on a device.
The [release workflow](../../.github/workflows/release.yml) requires successful
instrumentation before signing. Its `publish` input requests a private draft.
Public distribution uses GitHub CLI outside Actions after verification and
explicit owner authorization, which can be granted in advance. See
[build and release](../build-and-release.md) for the signing and publishing controls.

## Before submitting

Review the complete diff for unintended changes, sensitive data, and
compatibility with existing wallets. Explain what information a change
reveals, whether it can link profiles or sessions, and how the design limits
that exposure without risking funds. Include the checks performed and any
remaining device or CI requirements. Keep commits focused and update the
relevant guides and examples whenever a contract changes.
