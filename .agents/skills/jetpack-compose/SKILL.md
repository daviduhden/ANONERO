---
name: jetpack-compose
description: "Use when changing ANONERO's Jetpack Compose UI: screens, navigation graphs, state collection, theming, reusable components, accessibility, or localized strings. Not for wallet, native, or service logic."
---

# Jetpack Compose UI

## When to use

- Adding or changing a Compose screen, component, dialog, bottom sheet, navigation
  route, or theme token.
- Fixing state collection, recomposition, back handling, accessibility, or layout.
- Adding or changing user-visible text and translations.

Do not use for wallet state, Tor/LWS, JNI, or cryptographic changes.

## Read first

- `AGENTS.md`
- `app/AGENTS.md`
- `app/src/main/java/dev/uhden/ui/MainActivity.kt`
- `app/src/main/java/dev/uhden/ui/home/graph/HomeGraph.kt`
- `app/src/main/java/dev/uhden/ui/onboard/graph/OnboardingGraph.kt`
- `app/src/main/java/dev/uhden/ui/home/graph/routes/HomeRoutes.kt`
- `app/src/main/java/dev/uhden/ui/components/`
- `app/src/main/java/dev/uhden/ui/theme/`
- `scripts/check-i18n.py`

## Invariants

- `MainActivity` sets `FLAG_SECURE` for the whole window. Do not remove it, bypass it,
  or create a screen that renders wallet data outside that window.
- The lock screen overlay must stay above content until wallet background sync has
  exited. Do not dismiss it optimistically on PIN entry.
- All user-visible text comes from resources. Supported locales are base, `es-rES`,
  `ru-rRU`, and `b+zh+Hans`. Placeholders and plural quantities must match.
- Do not put seeds, passphrases, PINs, wallet passwords, or full sensitive data in
  previews, `contentDescription`, test tags, or error text.
- Keep navigation type-safe: use the existing serializable route classes in
  `ui/home/graph/routes/` and `ui/onboard/graph/`.
- State is hoisted. Composables render state and emit events; wallet and policy logic
  stay in ViewModels/services.
- Do not create a second source of truth with `remember { mutableStateOf(...) }` for
  data already exposed by `WalletState`.
- Use theme tokens and existing components; do not hardcode colors or one-off
  typography unless the design system genuinely lacks a token.
- Accessibility: actionable icons need a meaningful `contentDescription`; decorative
  images may use `null` with a comment; touch targets should meet Material guidance.

## Procedure

1. **Locate the route and graph.** Find the existing route in `HomeRoutes.kt`,
   `HomeGraph.kt` or `OnboardingGraph.kt`. Reuse the route pattern.
2. **Identify the ViewModel.** Use `koinViewModel`/`koinInject` as the surrounding
   screens do. Do not instantiate a repository or wallet directly in a composable.
3. **Collect state correctly.** Use `collectAsState` or `asLiveData().observeAsState`
   consistent with the screen. Keep `remember` only for ephemeral UI state (dialog
   visibility, text field buffer).
4. **Add resources.** Add the base string to `values/strings.xml` or
   `values/strings_i18n.xml`, then all supported locales (`es-rES`, `ru-rRU`,
   `b+zh+Hans`).
   Use placeholders instead of string concatenation and `plurals` for dynamic counts
   (Spanish requires `one`/`many`/`other`, Russian `one`/`few`/`many`/`other`, Chinese
   `other`). Complete sentences must be localized as whole templates, never concatenated
   from translated fragments. Keep technical/product terms consistent across locales:
   Spanish `monedero`, `frase de paso`, `modo discreto`; Russian `подадрес`,
   `PIN принуждения`, `seed-фраза`; Chinese `查看密钥`, `密钥映像`, `明网`,
   `代币控制`. Do not translate identifiers, protocol tokens, or backup formats.
5. **Handle lifecycle/back.** Use `BackHandler` where the screen owns a destructive or
   multi-step flow. Do not leave a completed transaction screen one tap away from
   re-sending.
6. **Secure dialogs.** Use `DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)`
   for secret-entry dialogs, as `SecureWipe.kt` does.
7. **Preview safely.** Previews must not include real addresses, balances, seeds, or
   decoy state. Use synthetic values.
8. **Static validation.** Run `python3 scripts/check-i18n.py`. The guard checks locale
   key/plural parity, required plural quantities, placeholder counts and format
   syntax, possible unchanged English prose, unresolved `R.string`/`@string`
   references, and hardcoded prose in Compose/notification/XML literals (including
   multiline and interpolated labels). Unsupported locale resource directories fail.
   Do not run Compose or an emulator locally.

## Static checks

```sh
python3 scripts/check-i18n.py
grep -rn 'Text("' app/src/main/java/dev/uhden/ui
grep -rn 'contentDescription = "' app/src/main/java/dev/uhden/ui
grep -rn 'contentDescription = null' app/src/main/java/dev/uhden/ui
grep -rn 'toastState.show("' app/src/main/java/dev/uhden/ui
grep -rn "FLAG_SECURE" app/src/main/java
```

Review any `contentDescription = null` to confirm the element is decorative.

## Visual system, states and localization

Define the complete Material scheme in `ui/theme/Theme.kt`; do not leave baseline
purple surfaces or use `secondary` as a dialog background. Keep `surfaceContainer*`,
`onSurfaceVariant` and `outline` neutral and contrast-checked in light and dark. Use
`CenteredAlertDialog` for dialogs so IME insets and bounded scrolling are shared;
sensitive bottom sheets must set `ModalBottomSheetProperties(securePolicy =
SecureFlagPolicy.SecureOn)`. Use the passed scaffold modifier/padding in screens
that are hosted by bottom navigation; apply `imePadding()` and scroll to forms.

Every data screen must expose explicit loading, empty, failure and retry states;
never derive "loading" only from a null value or leave a blank body under an empty
title. Give fields and top bars localized titles/labels, announce PIN/validation
errors with a live region, distinguish backspace from long-press clear, and mark
selected option rows with `selectable(role = Role.RadioButton)` plus a passive
radio control. Replace hidden gesture-only actions with a visible control or an
accessibility action. Give daemon/connection dots a status `contentDescription` and
use text/icon feedback for status, not color alone. PIN keypad cells need button role;
sweep and amount errors belong in the amount/mode controls, not only behind a
disabled button. Restore/error screens must consume Back while busy and return to
the prior step; onboarding completion navigates directly to `HomeScreenRoute()`,
while route payloads are removed on explicit back/completion rather than composition
disposal. Keep Spanish (`monedero`, `frase de paso`, `modo discreto`), Russian
(`подадрес`, `PIN принуждения`, `seed-фраза`) and Chinese (`查看密钥`, `密钥映像`,
`明网`, `代币控制`) terminology consistent and avoid concatenating translated
sentence fragments into titles. Use 24-hour log timestamps and plural resources for
dynamic counts. Render default subaddress/account labels and dates/times from resources
or locale-aware formatters rather than persisting English or fixed-order dates;
compose multi-part messages from one formatted template; map import/parse failures to
typed resource IDs instead of displaying `Throwable.message`. Add generic accessibility
descriptions to QR canvases and the camera preview, and a digit-count state description
to PIN dot rows; never put payloads or PIN values in semantics. Verify long translations,
320 dp width, 200% font scale and TalkBack on device, plus landscape for non-locked
Compose dialogs/previews where applicable; static checks cannot
prove layout or contrast.

## Lifecycle and UI state checks

- A `ShakeController.shake(view)` convenience overload must assign `shakeConfig` before
  haptics so `Modifier.shake` actually animates. Do not leave discarded configuration or
  unreachable dialog branches and dead callbacks in screens, and remove any string
  resources that become orphaned so both flavors stay at zero lint warnings.
- Prefer collected Compose state over a ViewModel LiveData `.value` read inside a callback.
  For receive addresses, save the selected subaddress fields with `rememberSaveable` keyed by
  account and retain them across lock/unlock instead of issuing on every effect restart.
- Onboarding node setup must consume system Back while saving, roll back only keys that
  existed before the attempt, and clear saved host credentials on explicit empty-host
  submission. LWS failure rollback restores host, port, TLS and enabled state together.
- Decoy creation and duress changes need a synchronous latch before launching IO. Keep an
  unacknowledged decoy seed in a ViewModel across lock/configuration changes and display it
  only after PIN verification.

## Completion criteria

- [ ] Route/graph wiring is consistent with existing navigation.
- [ ] State comes from the existing owner; no duplicated wallet state.
- [ ] All text and placeholders exist in every supported locale.
- [ ] Accessibility labels are meaningful.
- [ ] `FLAG_SECURE` and lock-screen behavior are intact.
- [ ] Destructive/completed flows cannot be re-triggered by back navigation.
- [ ] No secret or real wallet data in previews.
- [ ] `check-i18n.py` passes; rendering remains unverified until CI/device testing.


Guard asynchronous validation with immutable input snapshots, including list shape and
content. Indexing an older validation list after adding/removing a row is unsafe. Snapshot
inputs again at submission, block repeated mutations and clear signature/verification
results when inputs change. On account/output action failures show localized feedback;
catch disposal cleanup refusals without crashing the UI. Updated back buttons use a11y_back.

Derive send readiness from the validated recipient and current balance, spend mode, and coin selection. Keep an unresolved explicit selection distinct from an empty selection, and bind NERO preflight to the same request as review. Pay-to-many follows the same view-only key-image QR loop as single Send and recaptures the displayed owner before review; removing the old view-only warning must not remove the key-image preflight or the unique pending-wrapper check.

Close each CameraX image proxy in a `finally` block that covers format checks, image
access and detection callbacks. Keep decoded payloads out of diagnostics. In receipt
details, use the transaction's own account and subaddress indices. Validate the
history entry against the current wallet session before resolving addresses and
again before publishing results from the IO dispatcher.

Capture the receipt and note text before launching a write. Carry its original wallet
and profile to WalletState and surface rejected or unpersisted edits. For animated UR
output, key both the stored frame and its coroutine to the actual payload and encoder
parameters. A fixed-key or detached producer can redisplay a superseded export.

App-initiated document pickers and permission prompts must not be mistaken for the user
leaving the app. Track in-flight external activities and clear the guard on activity
completion; bound permission prompt guards with a timeout and clear them on resume so a
permanently denied request cannot bypass background locking. Deliver successful picker
callbacks only after the lock/session guard clears. Keep Send and Pay-to-Many drafts in
saveable state so returning from Review restores the form, clear them on lock/account
changes, and show offline or view-only balance validation inline instead of deferring it
to construction. Enable the close/finish CTA for signed and unsigned QR exports when a
file fallback exists even if animated QR encoding failed.

## Maintenance & Continuous Learning

When this subsystem changes, reconcile this procedure with the implementation and
record reusable constraints, root causes and remaining verification limits. Check the
closest AGENTS.md and the skills index for stale guidance. Run the read-only
`python3 scripts/validate-agent-knowledge.py --scope worktree` before review; inspect
AK004 warnings for relevance and run regression tests only in authorized CI.

For camera-backed AndroidView instances, dispose the exact bound use cases
and reject results posted by previous compositions. Camera provider completion
and callbacks can arrive after dismissal or permission loss. Keep image and UR
processing on the analysis worker and deliver UI and navigation actions on
the main thread. Test Compose rule migrations with the production effect delays
and the explicit test clock used by animated QR regressions.

Use a composition-local `remember { TextFieldState() }` and explicit
`TextObfuscationMode.Hidden` for passphrases. The saveable field-state factory
can restore the secret across recreation, and the default obfuscation mode
can reveal the last character. Preserve password IME options when overriding
the action. With asynchronous verification, compare the submitted text and
session again before publishing the result. For modal sheets that previously
skipped partial expansion, specify both enabled anchors and start hidden.
When clearing a secure field, also clear its undo history. Foundation records
programmatic edits, including clearing the text.

## Payment review and accessibility

A stale route can name different recipients with the same total as an imported
payment. In ReviewModel.reviewDestinations, give wallet2 rows or its nonblank
raw confirmation exclusive precedence. For pending payments reject incomplete
rows and inconsistent totals. Matching totals alone cannot authenticate a
pending recipient. Keep confirmation after all review rows in the scrollable
list. Check ReviewDestinationsTest in CI, then verify both flavors with long
addresses, maximum font size and TalkBack; check landscape in non-locked previews/dialogs.

Expose one switch state and action per settings row. Give icon buttons localized
labels without wallet data. Draw PIN dots from the length with repeat. Mapping
digits to composable calls allocates an unused list of Unit. Check both PIN
entry paths after editing the shared pattern, including removal and reset.

Keep camera permission recovery available before and after the first request.
A missing rationale can also mean Android will refuse to show another prompt.
Check dismissal without a decoded frame, denial, blocked settings access and
permission grant on return. Avoid persisting the request state or camera data.

Check unused resources in both flavors and all translations. Keep unsigned
import errors explicit about the single-transaction limit. Never suggest
backup export in NERO. For QR encoder changes require UTF-8 round trips and
oversize rejection without rendering a previous matrix.

The full-screen lock overlay must block Back and full-screen pointer hits and hide
the underlying subtree from semantics; render lock shortcut actions only when the PIN
is long enough and throttling is inactive. Close dialogs/sheets and clear drafts on
lock in every screen that opens one. Seed confirmation next stays disabled when loading
failed or the seed is empty, with an explicit retry. Restore password dialogs reject
outside dismissal and concurrent submits. QR exchange clears the prepared artifact on
lock or session change before preparing again. Log sharing must work during onboarding
without a managed wallet while still binding to generation/profile/session.

For the ANON restore chooser, keep both actions in one centered column.
Material alert action slots align to the trailing edge and can rearrange
buttons as width changes. Check both button centers against the dialog,
including wrapped Spanish and Russian labels. Keep the content scrollable
with large text; MainActivity is portrait-locked, so exercise landscape only in non-locked
Compose previews/dialogs where applicable. NERO goes directly to key restoration.

Use CenteredAlertDialog for standard confirmations and notices. It centers
each row in one action slot, with dismissal before confirmation. Preserve
the caller's DialogProperties, enabled state and destructive action styling.
Run CenteredAlertDialogTest in CI for single, paired and wrapped actions.
Center standalone network actions within the available width. Keep toolbar
navigation and list controls aligned with their own context.

## Message signatures and wallet identity

An observer could link a pseudonymous account to the primary wallet if a
message signed under the primary key appeared beneath another address.
Pass the displayed active account address explicitly to wallet2. Never retry
a rejected request without that address. Restrict signing to ANON and keep
verification available across accounts and flavors. Capture the message
and displayed address before requesting the PIN. Require the authenticated
wallet, profile, account and unlocked state before native work and again
before publication. Verify wallet2 output against the exact displayed address
and message before offering it for copying. Use only the sensitive clipboard
helper. Do not retain inputs, PIN dialogs or results across a lock or owner
change. Preserve exact UTF-8 bytes and the wallet2 signature format. Update
the JNI declaration and its C++ adapter together when adding the address.

Check owner and input changes during PIN confirmation and native callbacks,
invalid text, refusal by wallet2, clipboard failures and lock during copy.
CI must exercise both flavors and verify round trips with non-BMP text on
a disposable wallet. These checks cannot revoke an already shared signature
or interrupt an in-flight native operation. Block distribution if account
identity cannot be confirmed. Revert the affected UI together with its tests
and revalidate before resuming distribution.
