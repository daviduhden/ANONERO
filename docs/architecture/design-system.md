# Compose UI and navigation

ANON and NERO share one activity and Compose components. Flavor resources
identify the app. A view-only wallet can prepare an unsigned payment,
so the presence of a send form does not imply signing authority. Keep
the role check in the wallet operation as well as the screen.

This page describes the 2.5.2 source tree, including the wallet dashboard,
separate history tab and OLED preference. Source structure alone gives no
evidence of runtime layout, contrast or screen reader behavior.

## Navigation and state

[MainActivity](../../app/src/main/java/dev/uhden/ui/MainActivity.kt)
owns the root controller. The lock overlay normally covers either graph
while a wallet or session is open. A lock requested before a persisted
wallet exists is briefly published, removes onboarding fields and
dialogs from composition, clears focus, IME and ViewModel/route state,
and is dismissed to the welcome step rather than remaining as a PIN gate
over setup fields. Keep its full-screen pointer guard behind the unlock
surface as a sibling so gaps stay blocked without canceling keypad
gestures on touch movement. The PIN route opens an existing wallet. An overlay unlock must
also account for the [native session state](overview.md#ownership-during-refresh-lock-and-close).

```mermaid
flowchart TD
    Start[Wallet discovery] -->|No wallet found| Setup[Create, restore or import]
    Start -->|Wallet found| Gate[PIN or retained session]
    Setup -->|New ANON wallet| Seed[Record recovery words]
    Seed -->|Acknowledged| Home[Wallet controller]
    Setup -->|Restore or import succeeds| Home
    Gate -->|Authorized| Home
    Home --> W[Wallet]
    Home --> H[Transactions]
    Home --> A[Accounts]
    Home --> S[Settings]
    W --> R[Receive and subaddresses]
    W --> P[Send or prepare payment]
    P --> V[Review]
    H --> D[Transaction details]
    W --> D
```

[Home](../../app/src/main/java/dev/uhden/ui/home/Home.kt) owns the inner
controller. [BottomNavigationItem](../../app/src/main/java/dev/uhden/ui/home/BottomNavigationItem.kt)
maps each tab to one typed destination. The historical name
`TransactionsRoute` opens the wallet overview. `WalletHistoryRoute`
opens the same screen in history mode. Selecting a different tab pops
back to the overview and uses single-top navigation. There is no
independent saved stack per tab. Review and other nested screens hide
the tab bar. Back behavior belongs to the active operation.

| State | Owner and lifetime |
| --- | --- |
| Wallet, profile, account and refresh | Service and wallet owners. Read current state again after a wait or a provider callback. |
| Form text, search and temporary reveals | Keep sensitive values in memory. Drop them on owner change or lock. A lost draft must never trigger automatic submission. |
| Payment requests, transaction IDs and subaddresses | [ProcessRoutePayloads](../../app/src/main/java/dev/uhden/ui/home/graph/routes/HomeRoutes.kt) maps random route tokens to in-process data. The restore URI occupies a separate in-memory slot. |
| Theme and language | App preferences. Changing either must preserve the same authorization boundary. |

Treat an absent payload as expired. Never put a seed, PIN, private key,
recipient or review summary into a route, saved instance bundle or
preview. A token does not authenticate a wallet or identify a native
transaction. Recheck the current operation before irreversible work.

### Observing a screen

[Transactions](../../app/src/main/java/dev/uhden/ui/home/Transactions.kt)
collects history and status flows with `collectAsStateWithLifecycle`.
Other values, including the lock flag and account owner, use
`collectAsState` while the observer remains in the composition. The
[payment review](../../app/src/main/java/dev/uhden/ui/home/spend/ReviewTransaction.kt)
observes LiveData with `observeAsState`. Use a
[lifecycle-aware observer](https://developer.android.com/develop/ui/compose/state)
for new screen state. Give the first frame an explicit loading or
unavailable value if the owner has no current result. Treat zero as
a real amount.

A screen can stop observing while the service continues to sync.
Resuming collection cannot establish that the account, draft or
session is still current. Validate the owner where the operation runs.
See the [draft lifetime](jni-boundary.md#review-and-sign-the-same-transaction)
before changing what survives navigation or lock.

## Shared visual language

The entry point is [AnonNeroTheme](../../app/src/main/java/dev/uhden/ui/theme/Theme.kt).
It uses Material 3 `MaterialTheme` with local color, typography and shape
choices. [ThemeStore](../../app/src/main/java/dev/uhden/ui/theme/ThemeMode.kt)
persists Dark, Light, OLED or System. Missing and unknown values select
Dark. System follows Android's night setting. OLED uses black base
surfaces. Keep text, icon and system bar contrast legible in each mode.

| Decision | Reference | How to use it |
| --- | --- | --- |
| Identity and marks | [Brand manual](../../branding/guidelines.md), [`BrandMark`](../../app/src/main/java/dev/uhden/ui/components/BrandMark.kt) and [provenance](../../branding/licenses/provenance.md) | Keep ANONERO, ANON and NERO marks distinct by glyph, use flavor resources for app marks and never place a white mark directly on a light surface. |
| Emphasis | [Color roles](../../app/src/main/java/dev/uhden/ui/theme/Color.kt) and theme schemes | Reserve orange for primary emphasis; use `LocalWalletColors` success/warning/information roles only with text or labeled icons. Keep OLED pure black. |
| Amounts and prose | [Typography](../../app/src/main/java/dev/uhden/ui/theme/Type.kt) and `WalletType` | Use bundled Roboto Mono for aligned numeric headings/identifiers and platform fallback for prose. All 15 Material roles are defined; format atomic amounts without floating point. |
| Spacing and shapes | [`WalletLayout`](../../app/src/main/java/dev/uhden/ui/theme/WalletLayout.kt), [`WalletShapes` and `BrandShapes`](../../app/src/main/java/dev/uhden/ui/theme/Shape.kt) | Use the gap, gutter and section tokens for 8, 16 and 24 dp and expressive shape roles for new surfaces; prefer shared tokens to per-screen literals. |
| Motion | [`WalletMotion`](../../app/src/main/java/dev/uhden/ui/theme/WalletMotion.kt) | Use shared timings for navigation/status transitions; system duration scale remains authoritative. |
| Width and touch | [walletContentWidth](../../app/src/main/java/dev/uhden/ui/components/WalletContent.kt) and `WalletLayout.touch` | Limit a reading column to 680 dp. Keep interaction targets at least 48 dp and let labels increase the row height. |
| Settings | [SettingsComponents](../../app/src/main/java/dev/uhden/ui/components/SettingsComponents.kt) | One switch or radio action per row. Keep the child control passive when the entire row handles interaction. |
| Progress | [WalletProgressIndicator](../../app/src/main/java/dev/uhden/ui/components/WalletProgressIndicator.kt) | Separate loading from known remaining blocks. Suppress the indicator while offline or locked. A working transport alone says nothing about scan completion. |
| QR codes | [Encoder and geometry](../../app/src/main/java/dev/uhden/ui/components/qr/QrEncoder.kt) | Preserve square, integer-sized modules, black on white and four clear modules on each edge. Do not divide a code between panes. |

The [wallet overview](../../app/src/main/java/dev/uhden/ui/home/WalletOverview.kt)
uses the current account and separates available and total funds. An
inconsistent pair cannot establish a locked balance. The
[history model](../../app/src/main/java/dev/uhden/ui/home/HistoryPresentation.kt)
keeps failed, pending, confirming, confirmed and unknown states separate.
A receipt can be confirmed while its outputs remain locked. Filters
apply to one account. The in-memory search checks transaction IDs,
notes, labels and recipient addresses. Address matches are case-sensitive.
The filter skips amount and key fields. Even with amounts masked, a
note or label can match text a user typed into it.

## Accessibility and window changes

- Localize visible and spoken labels in the four resource catalogs.
  Explain an icon-only action once. Group related status text, units and
  actions. Mask values in accessibility semantics as well as visual text.
- Allow vertical scrolling and keyboard navigation. Leave the focused
  field and the action to dismiss or correct it reachable with the IME
  open. Test long translations, large fonts and reduced motion.
- Keep confirmation data stable during a resize. A wider window cannot
  authorize revealing extra details. Preserve a safe selection when its
  owner is unchanged. Expire sensitive forms when that owner is lost.
- Review action text, focus order and actual touch bounds on each screen.
  A shared minimum or role does not cover custom controls automatically.

The [manifest](../../app/src/main/AndroidManifest.xml) requests portrait.
The current controller uses bottom navigation. A constrained column
and wrapping controls do not provide a navigation rail, list-detail
panes or hinge avoidance. The theme exposes an explicit API 31+
`dynamicColor` parameter and high-contrast schemes, but no settings UI
wires them today so the project palette and OLED black remain the
default. Material 3 Expressive component APIs require verification in
authorized CI before adoption; shared motion tokens do not depend on
experimental theme APIs.

The visual system is maintained under [`branding/`](../../branding/README.md):
the SVG masters and `generate_assets.py` produce Android vectors, splash
and notification silhouettes, palette/type specimens and local social
assets. The manual defines the shared portal geometry, ANON `A` and NERO
`N` glyphs, clearance, palette, typography and licensing rules. Launcher
identity stays static per package; [Stealth Mode](../security/threat-model.md#local-anonymity-stealth-decoy-and-duress)
redacts notification text and uses a neutral small icon, but does not
hide package or launcher identity.

When extending these layouts, use
[Android window size classes](https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes)
for the current window. Evaluate height as well as width. Preserve
one destination model, keep QR codes and confirmation fields clear of
folds and honor the system's motion preferences. Use the
[device matrix](../development/validation.md#device-matrix)
to distinguish expected behavior from results on particular devices.
