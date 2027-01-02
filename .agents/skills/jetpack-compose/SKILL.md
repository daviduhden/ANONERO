---
name: jetpack-compose
description: "Use for ANONERO Compose screens, navigation, dialogs, state collection, Material themes, accessibility, responsive layouts and UI review. Include the matching wallet or service procedure for operations behind a control."
---

# Jetpack Compose UI

## When to use

Use this procedure for a changed screen, route, state transition,
notification entry point, preview or shared component. Pair it with
[Kotlin](../android-kotlin/SKILL.md) for lifetimes,
[wallet privacy](../wallet-privacy/SKILL.md) for disclosure and lock,
[Monero wallet](../monero-wallet/SKILL.md) for financial actions and
[localization](../localization/SKILL.md) for visible and spoken text.

## Read first

Read [AGENTS.md](../../../AGENTS.md), [app/AGENTS.md](../../../app/AGENTS.md),
the [design system](../../../docs/architecture/design-system.md) and
[wallet safeguards](../../wallet-safety.md). Check the
[task register](../../TASKS.md) for partial UI changes, missing strings
and unresolved payment review checks. Compare published instructions
against the release tag. The development tree can have different UI
and cannot serve as evidence of released controls.

Start under `app/src/main/java/dev/uhden/ui/`.

- `MainActivity.kt` owns the root navigation controller and lock overlay.
  `onboard/graph/OnboardingGraph.kt` handles setup. For an existing
  wallet, `home/graph/HomeGraph.kt` chooses between a PIN route and
  the retained wallet session.
- `home/Home.kt` owns the inner controller. Check
  `home/BottomNavigationItem.kt` and `home/graph/routes/HomeRoutes.kt`.
  `TransactionsRoute` opens the overview. `WalletHistoryRoute` opens
  history. Check the actual pop and single-top behavior on tab changes.
- `components/` holds shared controls, QR rendering and scanning.
  `theme/` defines color, type, shape and spacing. Read the component
  and its callers before applying a change across screens.

## Invariants

Keep `FLAG_SECURE` on the activity. Ensure dialogs and sheets that
display sensitive data also use `SecureFlagPolicy.SecureOn`. Do not
put secrets, recipients, amounts, private labels or QR payloads into
navigation arguments, saved state, logs, test tags, error text or
previews. Use synthetic data for previews and fixtures. Inspect
semantics when hiding data. A mask alone cannot protect the underlying
screen, semantics or confirmation action.

Keep the activity's full and partial occlusion checks on API 29 and
later. A covered move or release must cancel any press already sent
to Compose. Only a fresh, unobscured press may start a new gesture.
Preserve overlay hiding on API 31 and later. Check new dialog windows
separately because they can receive their own touch events.

Follow the [screen observation rules](../../../docs/architecture/design-system.md#observing-a-screen).
Check the Koin owner and lifecycle at each `koinViewModel` and
`koinInject` call. Inspect any use of `collectAsState` during lock,
backgrounding and resumption. Avoid detached observers, stale
LiveData reads in callbacks and duplicate copies of wallet state.
Keep policy, storage, native calls and wallet mutation in the owning
service or ViewModel. Revalidate each callback after a wait.

## Procedure

1. Trace the entry route, visible action, account and flavor. Identify
   the owner of the input, asynchronous job and terminal result. Use
   existing Koin bindings. Check every shortcut and alternate entry.
2. Document what survives rotation, lock, backgrounding and process
   death. Use process-memory route tokens via `ProcessRoutePayloads`.
   Treat a missing token or restore URI as expired. Invalidate sensitive
   payloads on explicit exit, completion, lock and owner change. Routine
   composition disposal can also occur during recreation.
3. Guard work before dispatch. Check immutable inputs, list length and
   order, wallet, profile, account and lock again before mutation and
   publication. Drop stale results after edits. Capture the particular
   note and receipt before writing. Surface failures in localized state.
4. Provide separate loading, empty, unavailable, stale, failure, retry
   and completion states where applicable. Keep progress truthful.
   Do not infer completion from an absent value, a ready route or a
   coroutine returning. Retry only when the operation is safe to repeat.
5. Define Back and cancellation for each step. Consume Back during
   irreversible work. Preserve recovery after partial failure. Prevent
   duplicate launches, callbacks and navigation. Verify that returning
   to a completed flow cannot resubmit.
6. Review keyboard, touch, screen reader and switch access with all
   localized labels. Use the existing visual system. Inspect source and
   regression coverage before requesting runtime evidence.

## Static checks

```sh
ui=app/src/main/java/dev/uhden/ui
rg -n 'rememberSaveable|rememberTextFieldState|onDispose' "$ui"
rg -n 'BackHandler|DialogProperties|ModalBottomSheet|FLAG_SECURE' "$ui"
rg -n 'contentDescription|stateDescription|liveRegion|semantics' "$ui"
rg -n 'Text\(|toastState\.show|showSnackbar|@Preview' "$ui"
python3 scripts/check-i18n.py
```

Check decorative exceptions, screen transitions and in-flight work by
hand. The catalog guard cannot establish runtime layout, contrast,
focus order or the safety of a delayed callback.

## Visual system, states and localization

Use `AnonNeroTheme` and the complete Material 3 color scheme. Pair
surface and foreground roles. Avoid default purple surfaces and
secondary-colored dialog backgrounds. Check light, dark, OLED, system
night changes and edge-to-edge bars. Use body styles for prose, title
styles for headings and Roboto Mono for aligned amounts and identifiers.
Check contrast in all states including disabled and error content.

Use `WalletLayout` tokens and `walletContentWidth()` for a centered
reading column. Apply host scaffold padding and insets once. Keep forms
scrollable with the IME open. Let action rows wrap and targets grow
beyond the 48 dp minimum. The manifest requests portrait. Check short
windows, large displays and resizing. Never assume a fixed orientation
or infer hinge avoidance, a navigation rail, dual panes, dynamic color
or Expressive motion from a width cap. For adaptive changes, keep the
same destination and owner, respect reduced motion and keep confirmation
fields and QR codes on a single unobstructed surface.

Use `CenteredAlertDialog` for standard notices and confirmations.
Preserve the caller's dialog properties, enabled state and destructive
styling. Keep dismiss before confirm in the centered action slot.
Use explicit hidden and expanded sheet anchors where partial expansion
is disallowed. Keep the two ANON restore choices in one centered,
scrollable column. NERO goes directly to view credential import.
Center standalone network actions without moving toolbar controls.

- Use one accessible toggle or radio action per settings row. Give the
  row its role and make the child control passive. Label actionable
  icons once. Document decorative null descriptions. Use `a11y_back`
  for Back. Provide an accessible alternative for gesture-only actions.
- Announce errors through a live region. Expose status with text or
  labeled icons, including connection indicators. Place validation
  beside the incorrect field. Do not rely on color, vibration or a
  disabled button alone. If using `ShakeController.shake(view)`,
  assign `shakeConfig` before haptics.
- Check `onboard/PinPad.kt` from setup and unlock. Expose button roles.
  Distinguish backspace from long-press clear. Draw dots by count with
  `repeat`. Announce length only. Hide shortcuts in both layout and
  semantics while throttled or before the minimum length.
- Follow the [branding skill](../branding/SKILL.md), `branding/guidelines.md`
  and shared theme tokens for marks, colors, typography and shapes.
- Use localized titles, placeholders, dates, counts and fallback labels.
  Keep generic descriptions for QR codes and camera previews. Never
  include encoded content or private input in accessibility labels.

## Lifecycle and UI state checks

- `MainActivity` passes the saved bundle to Android only when a live
  nonconfiguration owner was retained. A fresh process must restart
  wallet discovery and authentication. Never reconstruct a wallet
  action from restored identifiers.
- Distinguish opening a wallet from unlocking a background session.
  Keep the full overlay until restoration or fresh open succeeds.
  Block Back and pointer hits, remove covered semantics and dismiss
  sheets and dialogs above it. Keep the lock pointer guard as a
  full-screen sibling behind unlock controls, never an ancestor that
  consumes `PointerEventPass.Final` changes across the keypad; an
  ancestor guard cancels descendant taps when a touch emits movement.
  Cover jittered touches and blocked gaps in an instrumented test.
  Clear sensitive forms, pending consent and prepared exports. A stale
  event cannot authorize a new session.
- Track app-initiated external activities and permission prompts.
  Bound prompt guards and clear them on completion, failure and resume.
  A picker can return after a lock or owner change. Recheck before
  using its result. Bind log exports to generation and session, including
  onboarding when no wallet is open.
- Use composition-local `remember { TextFieldState() }` with explicit
  `TextObfuscationMode.Hidden` for passphrases. Preserve password IME
  options when changing the action. Clear text and undo history.
  Recheck the submitted value and owner before revealing a result.
  A keyboard action must never bypass destructive confirmation.
- Keep the version 1 backup warning in `RestorePreview` before PIN
  entry. Discard its one-use approval on cancel, Back from PIN, lock,
  document replacement or disposal. Returning to the preview from PIN
  still needs the legacy passphrase. Check the warning and both actions
  in all four languages.
- Keep incomplete seed confirmation blocked with a visible retry.
  Retain an unacknowledged seed in memory across recreation and
  reauthenticate after a lock. Latch decoy, duress, restore and wipe
  submissions before dispatch. Prevent outside dismissal of credential
  dialogs during recovery. Complete onboarding through the intended
  `HomeScreenRoute()` only for the authorized wallet.
- Block Back during node setup writes. Clear credentials on endpoint
  changes. An empty host for offline setup removes active node keys.
  Roll back node key presence and values on failure. For LWS, a failed
  write leaves editable endpoint fields without valid session consent.
  Show repair and block both backends. See
  [network policy](../../../docs/architecture/network-transport.md).

## State and accessibility pitfalls

- `home/Receive.kt` keeps an in-memory selection index for the current
  owner. Obtain the actual address and label from `WalletState`. Issue
  once on entry or by explicit request. Preserve a same-owner selection
  over lock and rotation. Clear amount and temporary reveals on lock.
  Never persist an address to avoid reissuing. Bind receipt lookups to
  the transaction's account, subaddress and original wallet before IO
  and publication.
- With CameraX, release the exact bound use cases. Check permission,
  dismissal, denial, unavailable settings and return from settings.
  Ignore late callbacks after disposal. Close each image proxy in
  `finally`, including early format failures. Analyze off Main. Dispatch
  UI changes on Main. Do not persist camera frames or permission prompts.
- Bind animated QR frames and producers to the payload and encoder
  parameters. Preserve UTF-8, black-on-white integer modules and a
  four-module quiet zone. Reject oversize codes without showing a stale
  matrix. Leave an explicit finish path if file fallback is available.
  Clear artifacts on lock, owner change and completion. Keep the
  single-transaction import limit visible. Never direct NERO to backup
  export or either app to relay an imported signed file.

## Payment review and accessibility

1. `home/PaymentDraft.kt` binds Send and Pay to Many to a navigation
   entry's ViewModel. Preserve a valid form behind Review. Discard it
   on lock or account change even while offscreen. Never save payment
   data in an Android bundle. Recheck sweep after amount edits, exact
   atomic values, balance, recipient order and each explicitly selected
   output. Unresolved selection must never imply an account sweep.
2. Bind NERO's key image preflight to that request. Require a current
   approved full node for import. Check the updated state before
   resubmitting for review. Keep the same ownership checks for multiple
   recipients. Show offline and invalid balance conditions inline.
3. In `home/spend/ReviewTransaction.kt`, check
   `ReviewModel.reviewDestinations`. For imported unsigned data use
   wallet2 rows or its nonblank raw confirmation exclusively. Reject
   multiple transactions. For pending payments verify exact rows,
   amount, fees, payment ID and owner. Equal totals cannot verify
   recipients. Bind the native object at creation through review and
   submission. Flag any gap explicitly.
4. Keep approval after all details in the scrolling list. Require a
   visible, unlocked review. Reserve broadcast before dispatch and
   separate acceptance from cleanup failure. Treat interrupted outcomes
   as uncertain. Never offer an automatic resend.

## Message signatures and wallet identity

Match the message and displayed active account address before PIN
entry, after authentication and before publication. Sign only in ANON.
Pass the displayed address to wallet2 and never retry with a default
address. Verify the resulting signature against that address and exact
UTF-8 message before offering copy through `SecureClipboard`. Preserve
the wallet2 format. Update Kotlin and JNI together for signature changes.
Allow verification in both apps and across accounts. Invalidate inputs,
PIN dialogs and results on lock or owner change. Clear stale results
when either input changes. A shared signature cannot be recalled.

## Completion criteria

Review `PaymentDraftTest`, `ReviewDestinationsTest`,
`ReceiveRequestTest`, `CenteredAlertDialogTest`, `QrEncoderTest`,
`QrCameraDeliveryTest` and `AnimatedQrCodeSessionTest` when affected.
Preserve animation test clock and production delays. Check both products
for orphaned resources, dead callbacks and unused branches. Report
unresolved controls, identity checks or missing resources before
distribution. Keep review requests process-local, clear them on lock,
and verify camera result delivery before dismissal. Keep the previous
compatible recovery path available if a rollback is needed.

In authorized CI and on disposable devices, check 320 dp width, short
landscape windows, 200% font scale, long translations, TalkBack,
rotation, lock during submission, activity recreation and process
death. Verify signature round trips for non-BMP text, mismatches,
wallet2 refusal and clipboard failures. Check dialog button centers
with wrapping Spanish and Russian labels. Keep results separate from
the [validation plan](../../../docs/development/validation.md).

## Maintenance & Continuous Learning

For each changed route, record what survives recreation, what lock must
discard and how users receive a safe result. Reconcile navigation,
theme and layout facts with the design system and apply the
[documentation procedure](../documentation/SKILL.md).
