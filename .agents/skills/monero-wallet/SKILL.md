---
name: monero-wallet
description: "Use for wallet creation and recovery, account ownership, subaddresses, outputs, payment review, signing, key-image exchange, synchronization and wallet file lifetime in ANON and NERO."
---

# Monero wallet behavior

## When to use

Use this procedure for wallet2 operations and their Android callers.
Include labels, balances, history, notes, freezes, fees, message
signatures and background refresh. Pair it with the
[JNI procedure](../native-jni/SKILL.md) for native changes and the
[credentials procedure](../cryptographic-security/SKILL.md) for PIN,
backup and Keystore changes.

## Read first

Read the [root](../../../AGENTS.md) and [app](../../../app/AGENTS.md)
instructions. In [the Kotlin source tree](../../../app/src/main/java/dev/uhden/),
follow the relevant path.

- For creation and recovery, read `ui/onboard/OnboardViewModel.kt`,
  `model/WalletManager.kt`, `model/Wallet.kt` and `util/WalletProfiles.kt`.
- For synchronization and ownership, trace `services/WalletState.kt`,
  `services/AnonWalletHandler.kt` and `services/MoneroHandlerThread.kt`.
  Inspect `model/Coins.kt`, `CoinsInfo.kt`, `TransactionHistory.kt` and
  `TransactionInfo.kt` before changing snapshots.
- For payment intent, read `ui/home/Send.kt`, `PayToMany.kt`,
  `PaymentDraft.kt`, `graph/routes/SendScreenRoute.kt` and
  `util/MoneroAmount.kt`. Follow construction through
  `model/PendingTransaction.kt` or `model/UnsignedTransaction.kt`
  to `ui/home/spend/ReviewTransaction.kt` and `model/SigningSummary.kt`.

## Anonymity properties and limits

A fresh subaddress reduces reuse. Labels, payment requests, exchange
records and timing can still link parties. A multi-recipient payment
can link recipients. Manual output selection can link previously
separate activity. Signing a message associates text with an address.
Specify which identifiers each participant learns. Do not promise
anonymity, even when signing offline.

## Invariants

Only ANON holds spend authority. NERO can prepare payments. Neither
app may relay an imported signed file. Keep wallet2 authoritative for
output selection, fees, ring size, change and signatures. Keep secrets
and transaction details out of diagnostics.

## Procedure

1. Trace the UI action through its ViewModel, wallet owner, Kotlin
   wrapper, JNI export and wallet2. Identify mutations, suspension
   points, file ownership and when the UI can report success.
2. Capture `WalletState.accountOwner`, including wallet instance,
   profile and major account index. Check `isCurrentAccount` before and
   after native work and at the final user action. A Kotlin smart cast
   cannot establish that the account is still current.
3. Serialize construction, review loading, import, export, signing and
   broadcast under the wallet network lock. A point-in-time ownership
   check cannot prevent concurrent close. Do not hold this lock while
   waiting for human approval.
4. Reject invalid handles, non-OK status, nonempty native errors
   and missing required results. Dispose a
   failed pending object before publishing any wrapper.
5. Check `store()` after mutations. Refresh affected history, outputs
   and UI state. Separate native acceptance from local persistence
   failure. Trace cancellation and recovery through both products.

## Persistence and payment ID checks

- Preserve wallet2 handling of 16-word Polyseed and 25-word legacy
  wallets, passphrases and restore heights. For managed and auxiliary
  creation, rewrite keys with `setPassword` after `setRestoreHeight`.
  A zero requested height preserves wallet2's positive generated
  height. Check the value after closing and reopening.
- Reserve a managed path through successful native close. Callbacks
  must see no active owner during close. Check both managed and
  auxiliary reservations before removal. Preserve recovery files and
  credentials on failed close or incomplete deletion. Pause refresh
  around a backup copy and resume it only for the current wallet.
- Distinguish the generated short ID from the explicit ID accepted
  by Send. `NativeHandleFailureTest` expects 16 hexadecimal characters
  from `Wallet.generatePaymentId()`. The `tx_payment_id` URI field
  requires 64 hexadecimal characters and native validation. Reject
  a separate ID when the address already carries one.
- Normalize only the URI scheme boundary. Keep wallet2 address
  validation. Reject duplicate recognized parameters and simultaneous
  `payment_id` and `tx_payment_id`. An address change clears the ID.
  An amount edit preserves it. Show the ID during review. Reject
  explicit IDs in Pay to many.

## Payment and recovery pitfalls

### Send and Pay to many

Use `MoneroAmount.parseExact` and signed atomic `Long` values. Reject
zero, negative, over-precise or overflowing payments. Omitted or zero
URI amounts leave the field empty. Only an explicit sweep with no
entered amount can delegate the amount to wallet2. Check edits, scans
and contradictions at submission as well as in the form. Display the
actual wallet2 sweep amount.

Capture one immutable request. Revalidate each ordered address and
amount pair, count and `Math.addExact` total at submission. Preserve
one wallet2 transaction set and the 16-recipient UI limit. A row scan
must replace both fields. A general scan must never replace a filled
row silently. Reject duplicate submissions, stale validation results
and drafts that cross lock, account, profile or wallet changes.

Resolve explicit outputs against a fresh snapshot for the captured
account. Check every requested key image before JNI, including sweeps
and multi-destination construction. Reject missing, duplicate,
unavailable or overflowing selections. A failed lookup must never
authorize an unrestricted sweep.

### Review, sign and broadcast

For a pending request, verify `PendingPayment.review` against the
account, amount returned by wallet2, ordered recipients and payment
ID. Require a single transaction. `ReviewRequest` captures draft kind,
exact native wrapper identity and single-recipient amount in process
memory only; clear it on lock/request loss. Check the exact wrapper
from construction through review, export and commit. Exercise
replacement before review opens as well as after it loads and reject
wrong-kind or cross-role imports. Matching totals alone cannot
establish identity. Switching from a manual coin selection in Send
to Pay to many requires an explicit transition or carried selection;
never imply the inputs were retained.

For imported unsigned sets, use wallet2's `confirmationMessage`.
Use `SigningSummary` for structured rows and show change separately.
If the parser cannot render rows, review the complete nonblank
wallet2 message. Never substitute advisory destination getters.
Reject multiple transactions. Check that failures before replacement
leave the valid draft intact. Exercise a blank or unreadable summary
after the new wrapper takes the slot. Block approval, release the
right object and never assume the displaced draft is still available.

Block approval until the user can inspect all values. Check the
session again immediately before the action. Sign the reviewed
`UnsignedTransaction` instance and require storage before releasing
the signed result. Keep reviewed validity separate from mutable
native status after a failed sign or export. Check rejection feedback
even when a coroutine catches a failure and returns normally.

Only ANON can sign or broadcast. Publish accepted submission before
local refresh and storage. A failed refresh must never invite another
broadcast. Require explicit review before any new submission attempt
and preserve unresolved outcomes for reconciliation.

### NERO and QR exchange

NERO has no spend key. Keep decoy, backup export, signing and broadcast
unavailable. Validate version and fields with `NeroKeyPayloadCodec`.
Keep seeds and node credentials out of previews and QR dialogs.

- Check `hasUnknownKeyImages()` before using a view-only balance and
  again before construction under the lock. After import, resume only
  the unchanged request for the same owner. Revalidate its total and
  preserve single submission.
- Require a connected full node for key-image import. Keep the
  scanner closed in LWS mode. Verify one decision for the displayed
  endpoint, route, profile and session. Treat daemon trust as wallet
  wide. Check concurrent native refresh, reset on every exit and
  revocation if reset fails. A Kotlin lock alone cannot prove that
  native refresh observed only the intended trust state.
- Trace each direction in the [offline exchange](../../../docs/user/offline-signing.md).
  Reject incompatible roles before mutating a wallet. Recipient
  scanners must reject UR transaction imports. After explicit imports,
  refresh history, outputs and `WalletState`, including on offline ANON.
- Prepare the export only after its required approval. Replace stale
  scratch data and verify the writer succeeded with a nonempty regular
  file. Reject symbolic links. Bound animated QR reads and imports to
  2 MiB. Preflight fragmentation and keep explicit file export available
  when animation cannot be produced. Disable unavailable scan actions.
- Recheck account, profile, lock and artifact identity when the picker
  returns. Exercise interruption, late callbacks and partial writes.
  Document that the external provider can retain a copy.
- Keep signed-file relay disabled in both apps until wallet2 can verify
  the actual recipients, amounts, fees, payment ID and change and submit
  that same verified object. Signed export currently requires an
  external broadcaster.

### Receiving, account changes and history

Request a fresh address through `WalletState.issueReceiveAddress` and
`Wallet.issueSubaddress` in `ui/util/WalletExtensions.kt`. Opening
Receive or asking for another address can allocate one. Recomposition,
balance refresh and label edits must not allocate another. Keep the
selected index tied to its account. Never infer an address is unused
from an empty history.

Check the native count against the highest observed indices, append
once, confirm the count advanced by one, store and validate the
address. Test false and throwing native results. Before copy, verify
the displayed wallet, index, address and optional exact amount.
Exclude labels and payer identifiers from payment requests.

Keep one lazy history wrapper and one lazy output wrapper per wallet.
Native refresh invalidates borrowed rows. Serialize refresh through
the final JNI copy, load notes before publishing history and refresh
only once on account selection. Failed refresh must never show the
prior account's funds under a new index.

Freeze and thaw must match one unspent row across all accounts by
public key, transaction and internal index before and after the
mutation. Check the observed flag. Publish the observed state and
report failure if storage fails. Keep the active node in the catalog
until another node becomes active.

### Light wallet recovery

Compare both scan heights, verify owned outputs, retain transfer
indices and freeze state, and distinguish imported key images from
possible server spends. Reconcile cross-account receipts separately
from change. Invalidate fees on init and reject spending after an
incomplete scan. Compare exact input images before dropping local
broadcast reservations. Check omitted transactions, equal-value
substitutions and stale pool entries. Follow the
[LWS procedure](../monero-lws/SKILL.md) for wire and session checks.

## Static checks

From the repository root, trace each match to its actual caller.

```sh
rg -n 'getAmountFromDouble|toDouble\(|Double|Long.MAX_VALUE' app/src/main/java/dev/uhden
rg -n 'createTransaction|createSweepTransaction|hasUnknownKeyImages' app/src/main/java
rg -n 'store\(|refreshHistory\(|disposePendingTransaction' app/src/main/java
rg -n 'confirmationMessage|SigningSummary|PendingPayment' app/src/main/java
python3 scripts/check-jni-contract.py
```

## Completion criteria

- Check both flavors and all affected native owners. Document any
  unresolved discrepancy between a released APK and source.
- In authorized CI, cover amount parsing, URI ambiguity, scan
  replacement, invalid outputs, equal totals with changed addresses
  or order, masked review, QR bounds and import cancellation.
- Verify reopen, account changes, concurrent refresh, failed storage
  and close on both ARM ABIs using disposable wallets. Keep real
  credentials and payment details out of diagnostics and fixtures.
- Separate source inspection, added regressions and executed results.
  Static review cannot establish fund safety.

## Maintenance & Continuous Learning

Track account changes, reservation ownership and pending-wrapper
disposal through the affected operation. Review the
[payment instructions](../../../docs/user/payments.md) and
[offline exchange](../../../docs/user/offline-signing.md) against the
published tag. Label development differences explicitly. Apply the
[documentation procedure](../documentation/SKILL.md).
