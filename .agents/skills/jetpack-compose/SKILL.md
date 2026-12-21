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
- `app/src/main/java/io/anonero/ui/MainActivity.kt`
- `app/src/main/java/io/anonero/ui/home/graph/HomeGraph.kt`
- `app/src/main/java/io/anonero/ui/onboard/graph/OnboardingGraph.kt`
- `app/src/main/java/io/anonero/ui/home/graph/routes/HomeRoutes.kt`
- `app/src/main/java/io/anonero/ui/components/`
- `app/src/main/java/io/anonero/ui/theme/`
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
   `values/strings_i18n.xml`, then all supported locales. Use placeholders instead of
   string concatenation.
5. **Handle lifecycle/back.** Use `BackHandler` where the screen owns a destructive or
   multi-step flow. Do not leave a completed transaction screen one tap away from
   re-sending.
6. **Secure dialogs.** Use `DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)`
   for secret-entry dialogs, as `SecureWipe.kt` does.
7. **Preview safely.** Previews must not include real addresses, balances, seeds, or
   decoy state. Use synthetic values.
8. **Static validation.** Run `python3 scripts/check-i18n.py`; inspect hardcoded text
   and accessibility labels. Do not run Compose or an emulator locally.

## Static checks

```sh
python3 scripts/check-i18n.py
grep -rn 'Text("' app/src/main/java/io/anonero/ui
grep -rn 'contentDescription = "' app/src/main/java/io/anonero/ui
grep -rn 'contentDescription = null' app/src/main/java/io/anonero/ui
grep -rn 'toastState.show("' app/src/main/java/io/anonero/ui
grep -rn "FLAG_SECURE" app/src/main/java
```

Review any `contentDescription = null` to confirm the element is decorative.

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

Derive send readiness from the validated recipient and current balance, spend mode, and coin selection. Keep an unresolved explicit selection distinct from an empty selection, and bind NERO preflight to the same request as review.

Close each CameraX image proxy in a `finally` block that covers format checks, image
access and detection callbacks. Keep decoded payloads out of diagnostics. In receipt
details, use the transaction's own account and subaddress indices. Validate the
history entry against the current wallet session before resolving addresses and
again before publishing results from the IO dispatcher.

Capture the receipt and note text before launching a write. Carry its original wallet
and profile to WalletState and surface rejected or unpersisted edits. For animated UR
output, key both the stored frame and its coroutine to the actual payload and encoder
parameters. A fixed-key or detached producer can redisplay a superseded export.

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
addresses, maximum font size, landscape orientation and TalkBack.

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

For the ANON restore chooser, keep both actions in one centered column.
Material alert action slots align to the trailing edge and can rearrange
buttons as width changes. Check both button centers against the dialog,
including wrapped Spanish and Russian labels. Keep the content scrollable
in landscape with large text. NERO goes directly to key restoration.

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
