# Development guide

Start with the [contribution guide](../../CONTRIBUTING.md) and the
[security model](../security/threat-model.md). Identify which wallet flavor, profile,
and network path your change affects. A shared screen can run in ANON and
NERO, but only ANON can spend. Keep that distinction in both the UI and the
underlying wallet operation.

For your first checkout, [build a debug APK](../build-and-release.md#build-from-source),
[run the tests](#run-tests-locally), and [debug a disposable wallet](#debug-a-wallet-session).
To trace an operation, start with the [architecture diagram](../architecture/overview.md),
then follow the [UI and navigation](../architecture/design-system.md),
[JNI calls](../architecture/jni-boundary.md),
[network route](../architecture/network-transport.md) or
[light wallet client](../architecture/light-wallet-server.md).

## Repository layout

| Path | Contents |
| --- | --- |
| [`app/build.gradle.kts`](../../app/build.gradle.kts) | Single Android module, flavor identities, variants and packaging |
| [`app/src/dev/uhden/`](../../app/src/dev/uhden/) | Flavor-specific resources and launcher branding |
| [`app/src/main/AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) | Common launcher, service, provider and permissions |
| [`app/src/main/java/dev/uhden/`](../../app/src/main/java/dev/uhden/) | Kotlin application, services, models, UI, and utilities |
| [`app/src/main/cpp/`](../../app/src/main/cpp/) | C++ JNI adapter |
| [`app/src/main/res/`](../../app/src/main/res/) | Strings, themes, drawables, and XML rules |
| [`app/src/test/`](../../app/src/test/) | JVM tests |
| [`app/src/androidTest/`](../../app/src/androidTest/) | Instrumented tests |
| [`external-libs/`](../../external-libs/) | Pinned upstream Monero submodule and native dependency build |
| [`external-libs/patches/`](../../external-libs/patches/README.md) | Local changes to wallet2 and container inputs, with origins and licenses |
| [`external-libs/lws/`](../../external-libs/lws/) | Local light-wallet adapter, wire integration and fixture |
| [`scripts/`](../../scripts/) | Static checks, report validation, and workflow maintenance |
| [`.github/workflows/`](../../.github/workflows/) | Manual workflows for tests, release packaging and repository checks |
| [`docs/`](../) | Architecture, security, features, and distribution guides |

## Build requirements

Use the [toolchain for this checkout](../architecture/dependencies.md#build-toolchain)
and the checked-in wrapper. The single `:app` module supports Android 10
(API 29) and later on `arm64-v8a` and `armeabi-v7a`. Building the APK links
the JNI adapter against [prebuilt wallet2 archives](../build-and-release.md#build-the-native-inputs).
JVM tests can run without those archives.

## Code conventions

### Kotlin

- Follow the Kotlin style in [`.editorconfig`](../../.editorconfig). Use four spaces and explicit imports.
- Launch work in the owning ViewModel or service scope. Move blocking
  wallet2 calls to `Dispatchers.IO`. A scope alone can run on the main thread.
- Preserve `CancellationException`. Do not swallow it in a generic `catch`.
- Use `Timber` for logging. Do not add `android.util.Log` outside the existing `AnonLogTree`
  recursion fallback and Logs-screen severity constants.
- Do not log seeds, passphrases, PINs, wallet passwords, Keystore material, node
  credentials, or proxy credentials.
- Review linkability on every change. Avoid tracking, telemetry, new
  persistent identifiers, transport bypass and extra correlation data.
  Document remaining limits.
- Use string resources for user-visible text. Update all supported
  locales and preserve format placeholders, including positional
  arguments and plurals.
- Comments explain *why*, contracts, invariants, or non-obvious failure behavior. Do not
  restate a line of code.
- Add KDoc to public/non-obvious APIs, especially state owners, services, native facades,
  migrations, and security-sensitive methods.

### Compose

- Hoist state out of composables. [Observe screen state](../architecture/design-system.md#observing-a-screen)
  from the ViewModel or `WalletState` with the screen's lifecycle.
- Keep wallet operations, Tor management and cryptography outside
  composables.
- Reuse the [route and component model](../architecture/design-system.md).
  Keep authorization checks with the operation, including for a callback
  that outlives its initiating screen.
- Keep `FLAG_SECURE` and the lock overlay intact.
- Do not put real wallet data in previews.

### C++/JNI

- Review the [JNI ownership rules](../architecture/jni-boundary.md#track-native-ownership).
- Use the existing scoped helpers. Check and release every JNI resource.
- Never let a C++ exception cross the boundary.
- Keep Kotlin `external` declarations, JNI exports, and constructor signatures in sync.
- C++/JNI is the permanent native boundary. Do not add another native runtime or FFI layer.

### Shell, Gradle, workflows

- Keep pins and checksums together.
- Do not add an unverified download or a mutable action tag.
- Keep workflow permissions minimal and release signing inside the protected environment.
- Do not add a cache to the publishing job.

## State, services, and threading

- `WalletState` is the UI-facing source of truth. Add flows there or in a screen ViewModel.
  Do not create a parallel wallet cache.
- `WalletManager` owns one managed wallet. Use unmanaged wallets only for the decoy and
  backup copy. Retain ownership until native close succeeds. Never delete
  files or credentials while a managed or auxiliary wallet may still use them.
- `AnonWalletHandler` coordinates wallet open and close, profile
  resolution, route changes, daemon and LWS setup, and wipe.
- `MoneroHandlerThread` receives callbacks on the calling wallet2 thread.
  JNI retains this listener without starting a separate JVM thread. Recheck
  the session and transport before reconnecting. Keep offline wallets offline.
- `AnonNeroService` keeps sync alive. It serializes notification updates
  on the main thread and retries failed stealth redaction on later updates.
- In `network/`, `TransportModels.kt` validates the proxy and route
  configuration. `NodeSelectionPolicy.kt` checks destinations, TLS and
  catalog ordering. `TransportController.kt` manages authorization and
  VPN observation. `TorService` owns the embedded daemon. See the
  [route matrix](../architecture/network-transport.md#choose-a-route).
- Security-sensitive operations must be serialized or guarded. A failed close/switch must
  not leave two profiles referenced at once.

## Persistence rules

- Identify the owner in the [storage map](../architecture/overview.md#what-survives-a-restart).
  The Koin qualifier, Android preference file, individual preference
  key and Keystore alias have separate roles.
- Use [`commitEdit`](../../app/src/main/java/dev/uhden/util/Prefs.kt) for
  security-sensitive writes. Check its Boolean result before proceeding.
  A failed disk write can still change the in-memory preference value.
- Use `WalletProfileStore` in [WalletProfiles.kt](../../app/src/main/java/dev/uhden/util/WalletProfiles.kt)
  for profile-dependent values. Check removal and in-place upgrades for
  both profiles. An editor default must never grant a connection.
  Read [LWS configuration](../architecture/network-transport.md#light-wallet-server)
  through the session-specific loader before login or reconnect.
- Add new cache files to the startup/wipe cleanup paths.
- Never write wallet files, keys, seeds, or decrypted backups outside app-private storage.
- Respect the [archive credential matrix](../security/threat-model.md#archive-authentication-and-credentials)
  and legacy readers. Never retry a PIN after a seed-keyed v4 failure.
- Do not change Keystore aliases, prefixes, PIN format, or profile file names casually.

## Common change recipes

### Add a screen

1. Identify the owner and the behavior after lock, profile switch and
   process recreation. Choose a typed route in the
   [wallet graph](../../app/src/main/java/dev/uhden/ui/home/graph/)
   or [onboarding graph](../../app/src/main/java/dev/uhden/ui/onboard/graph/).
   Only nonsensitive identifiers belong in serialized arguments.
2. Connect the destination in `HomeGraph.kt`, `Home.kt` or
   `OnboardingGraph.kt`. Follow an actual action to the new screen.
   Test Back, repeated taps and a missing process-local payload.
3. Hoist state to the smallest suitable owner. Use
   [AppModule.kt](../../app/src/main/java/dev/uhden/di/AppModule.kt)
   for injected dependencies. Avoid launching a payment or starting
   a service as a side effect of recomposition.
4. Add base US English, `es-rES`, `ru-rRU` and `b+zh+Hans` resources,
   including errors and spoken labels. Run `python3 scripts/check-i18n.py`.
5. Check lock and stealth behavior and the
   [window matrix](validation.md#window-and-accessibility-coverage).

### Add a preference

1. Add a named constant in `util/Prefs.kt`.
2. Decide whether it is profile-dependent. If so, add a key mapping in
   `WalletProfileStore`.
3. Give it a default and a migration note.
4. Add it to the correct wipe/remove path.
5. Follow the [persistence rules](#persistence-rules) and test a failed write.

### Add a native method

1. Trace a similar [JNI call](../architecture/jni-boundary.md#trace-a-call) and identify the owner of each argument and result.
2. Add the Kotlin `external` declaration and a safe wrapper.
3. Add the `Java_dev_uhden_*` export with the exact signature.
4. Update constructor signatures if a model is involved.
5. Run `python3 scripts/check-jni-contract.py`.
6. Check the CI jobs `jni-contract`, `native` and `assemble`. The
   native job exercises a Linux codec and builds Android archives.
   Assembly links the Android library and checks the ELF files in
   the APKs. Use instrumented tests and device checks for behavior
   on each supported ABI.

### Add a dependency

Review the need, license, maintainers, transitive graph and Android
compatibility first. Add Android dependencies through the
[version catalog](../../gradle/libs.versions.toml) and the app
configuration that consumes them. A catalog entry alone does not put
a library in the APK. For native sources, use the
[pin and patch process](../architecture/dependencies.md#native-libraries).
Keep C++ and JNI as the native boundary. Record the rationale, required
notices and verification in the [dependency guide](../architecture/dependencies.md).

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
ruff check scripts .github/scripts
ruff format --check scripts .github/scripts
git ls-files -z '*.sh' | xargs -0 shfmt -d -i 4 -ci
git ls-files -z '*.sh' | xargs -0 shellcheck -x
yamllint .github/workflows .github/dependabot.yml .github/ISSUE_TEMPLATE/config.yml
actionlint .github/workflows/*.yml
zizmor --offline .github/workflows
git diff --check
```

`check-i18n.py` also rejects unescaped Android string apostrophes and invalid string escape
sequences. A passing XML parse alone is not sufficient.

For shared workflow changes, follow the
[release suite synchronization procedure](../build-and-release.md#maintain-the-embedded-release-suite).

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
[build guide](../build-and-release.md#build-from-source).
Start with one JVM test and both debug variants. When changing source
checks, also run the Python regression suite.

```sh
./gradlew :app:testAnonDebugUnitTest --tests 'dev.uhden.model.SigningSummaryTest'
./gradlew --continue :app:testAnonDebugUnitTest :app:testNeroDebugUnitTest
./gradlew --continue :app:lintAnonDebug :app:lintNeroDebug
python3 -m unittest discover -s scripts/tests
```

If a JVM task is missing, [check build-type selection](ci.md#kotlin-resources-and-native-interfaces)
before interpreting any old reports in the output directory.

For the expanded [CI matrix](../build-and-release.md#manual-ci), check
that your revision includes the [six-variant setting](ci.md#kotlin-resources-and-native-interfaces).
The 2.4.0 tag ran the debug checks above; 2.5.1 and later run the extra
tasks, include stageNet and release for both apps.

```sh
./gradlew --continue :app:testAnonStageNetUnitTest :app:testNeroStageNetUnitTest \
  :app:testAnonReleaseUnitTest :app:testNeroReleaseUnitTest
./gradlew --continue :app:lintAnonStageNet :app:lintNeroStageNet \
  :app:lintAnonRelease :app:lintNeroRelease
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

Compare the exact revision and attempt with the
[required jobs](../build-and-release.md#manual-ci). Inspect all six JVM
and lint reports. Assembly also checks both ARM splits and the universal
APK for stageNet and release. Only the two debug variants run on the API 35
emulator. A skipped job provides no device coverage. Use the
[CI guide](ci.md) to trace missing reports and warnings.

## Before submitting

Review the complete diff for unintended changes, sensitive data, and
compatibility with existing wallets. Explain what information a change
reveals, whether it can link profiles or sessions, and how the design limits
that exposure without risking funds. Include the checks performed and any
remaining device or CI requirements. Keep commits focused and update the
relevant guides and examples whenever a contract changes.
