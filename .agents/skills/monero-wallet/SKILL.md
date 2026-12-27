---
name: monero-wallet
description: "Use when implementing or reviewing Monero wallet behavior: create and restore, accounts and subaddresses, balances and history, UTXOs and coin control, transaction construction, fees, signing, key images and outputs, synchronization, or wallet file lifecycle."
---

# Monero wallet behavior

## When to use

- Wallet creation, seed restore, passphrase, restore height, or wallet file lifecycle.
- Accounts, subaddresses, labels, balances, history, notes, transactions.
- UTXO listing, freeze/thaw, coin control, send, sweep, pay-to-many, fee estimate.
- Message signing/verification, key-image/output export/import, unsigned/signed
  transaction exchange.
- Sync, background sync, light-wallet mode, or daemon connection behavior.

Do not use for UI-only changes, Keystore/PIN internals, or Tor proxying; use the
matching skill.

## Anonymity properties and limits

Monero supplies ring signatures, stealth addresses, and confidential amounts. ANONERO
supports anonymity by avoiding intentional subaddress reuse, exposing freeze/thaw and coin
control, keeping wallet2 as the transaction authority, and offering airgapped signing.
These are linkability-reduction measures, not guarantees:

- Pay-to-many reduces the number of transactions but still links the outputs in one set.
- Coin control can reduce unintended input linkage only when the user chooses inputs
  correctly; incorrect selection can worsen linkability.
- No intentional subaddress reuse is a wallet policy; external addresses, exchange
  records, and on-chain graph analysis remain outside its control.
- Sign/verify and message features provide authenticity, not anonymity.
- Transaction construction, fees, and ring size must remain wallet2 behavior.

## Read first

- `AGENTS.md`
- `app/AGENTS.md`
- `app/src/main/java/dev/uhden/model/Wallet.kt`
- `app/src/main/java/dev/uhden/model/WalletManager.kt`
- `app/src/main/java/dev/uhden/model/Coins.kt`
- `app/src/main/java/dev/uhden/model/CoinsInfo.kt`
- `app/src/main/java/dev/uhden/model/TransactionHistory.kt`
- `app/src/main/java/dev/uhden/model/TransactionInfo.kt`
- `app/src/main/java/dev/uhden/model/PendingTransaction.kt`
- `app/src/main/java/dev/uhden/model/UnsignedTransaction.kt`
- `app/src/main/java/dev/uhden/model/SigningSummary.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `app/src/main/java/dev/uhden/services/MoneroHandlerThread.kt`
- `app/src/main/java/dev/uhden/ui/onboard/OnboardViewModel.kt`
- `app/src/main/java/dev/uhden/util/MoneroAmount.kt`

## Invariants

- Amounts are atomic units (`Long`) internally. Parse user input with
  `MoneroAmount.parseExact`, never `Double` or `getAmountFromDouble`, for new code.
  Reject zero, negative, over-precision, and overflow before constructing a
  transaction.
- Polyseed is 16 words; legacy mnemonics are 25 words. Passphrase handling and
  restore height are wallet2 semantics; do not reimplement them.
- Do not reuse subaddresses. Use `getLatestSubAddress` / `getNewAddress` and preserve
  the existing “no subaddress reuse” behavior.
- wallet2 is the authority for fee, ring size, output selection, change, and signing.
  Do not add a local fee formula or consensus rule.
- Multi-destination payments are one wallet2 transaction set, not several sends.
  Validate destination/amount counts and use exact addition (`Math.addExact`).
- Unsigned transaction review must use wallet2's `confirmationMessage` and
  `SigningSummary`. Do not build review rows from advisory destination getters.
- Sign the loaded `UnsignedTransaction` object (`UnsignedTransaction.sign`) when the
  user reviewed that object. Do not silently reload and sign a different file.
- Persist after mutation: `store()` after account/subaddress/label/note/freeze changes
  and after transaction broadcast. Pause refresh before a backup copy and resume after.
- Publish confirmed native broadcast acceptance before local refresh and storage.
  Treat any subsequent recovery failure as a diagnostic, so it cannot invite resubmission.
- View-only `nero` has no spend key. Use `viewOnlyBalance` paths and do not add spend,
  decoy, or backup-export behavior.
- Never log seeds, passphrases, wallet passwords, private keys, or full transaction
  details in sensitive paths.

## Persistence and payment ID checks

- New wallet creation must rewrite the keys file after applying an explicit restore height
  (managed and unmanaged paths both call `setPassword` after `setRestoreHeight`) so closing
  and reopening preserves the requested height. A zero height keeps wallet2's generated
  height and must still be positive.
- Standard Monero payment IDs are 16 hexadecimal characters (64 bits); integrated-address
  payment IDs are 64 hex characters. Keep instrumented helper tests aligned with the API.

## Procedure

1. **Identify the wallet2 operation.** Find the existing Kotlin method and JNI export.
   If it does not exist, use `native-jni` and add the boundary carefully.
2. **Trace the data flow.** UI -> ViewModel -> `WalletState`/`AnonWalletHandler` ->
   `Wallet` -> JNI -> wallet2. Note whether the path mutates the wallet or disk.
3. **Preserve value semantics.** Keep amounts atomic and exact. Keep direction,
   account, and address indices as wallet2 indices.
4. **Preserve transaction semantics.** Do not split a multi-destination payment,
   change the output set, or substitute a locally computed fee.
5. **Handle failure as failure.** A null/zero handle, empty txid, non-OK status, or
   wallet2 error string must not be shown or treated as success.
6. **Persist and refresh.** Call `store()`, `refreshHistory()`, and the appropriate
   coin refresh after mutations.
7. **Test pure logic in JVM.** Amount parsing, summary parsing, label rules, and
   migration logic can be unit-tested. Wallet2 behavior needs CI/device evidence.
8. **Check both flavors.** `anon` and `nero` differ in spend capability and balance
   source.

## Static checks

```sh
grep -rn "getAmountFromDouble\|toDouble()\|Double" app/src/main/java/dev/uhden/ui app/src/main/java/dev/uhden/model
grep -rn "createTransaction\|createSweepTransaction\|createTransactionMultDest" app/src/main/java
grep -rn "store()\|refreshHistory()\|disposePendingTransaction" app/src/main/java/dev/uhden
grep -rn "confirmationMessage\|SigningSummary" app/src/main/java/dev/uhden
grep -rn "SWEEP_ALL\|Long.MAX_VALUE" app/src/main/java/dev/uhden
python3 scripts/check-jni-contract.py
```

## Completion criteria

- [ ] No floating-point amount path added.
- [ ] No subaddress reuse.
- [ ] Anonymity effects and limits are documented for coin control, pay-to-many, and
      airgapped flows.
- [ ] wallet2 remains authoritative for fees, selection, and signing.
- [ ] Unsigned review uses wallet2's confirmation summary.
- [ ] Failure values cannot be mistaken for success.
- [ ] Mutations persist and refresh.
- [ ] `anon` and `nero` behavior considered.
- [ ] No secret logging.
- [ ] CI evidence required; static review is not fund-safety proof.


Multi-recipient UI checks are bound to their address snapshot; submission recaptures and
revalidates the full request, and preparation refuses concurrent requests. The app form's
16-recipient bound does not replace wallet2 validation/fees. Freeze/thaw verifies the
refreshed native flag and publishes observed state even if persistence later fails, while
returning failure. Failed account snapshot refresh must not display prior-account funds
under the new index. Use the retained auxiliary-wallet registry for backup/decoy files.

Wallet construction paths must validate all explicit key images against a fresh output
snapshot for the captured account, including sweep and multi-destination paths. Reject
missing, duplicate, or unavailable outputs and overflowing totals before JNI. A failed
lookup must never turn into an unrestricted sweep. Snapshot validation does not replace
wallet2 selection or native lifecycle synchronization.

A managed path is reserved from acquisition through successful native close.
Callbacks see no active owner during close. Profile removal must check the managed
and auxiliary reservations and preserve credentials on incomplete file deletion.

Normalize only the payment URI scheme boundary. Reject duplicate recognized fields and
keep wallet2 address validation. Standard Monero URIs use `tx_payment_id`; accept
`payment_id` only as a documented alias, reject both together, and require the 64-hex long
payment ID accepted by wallet2 `createTransaction`. Bind the payment ID into pending
review and display wallet2's imported payment ID; reject a scanned payment ID in
PayToMany rather than dropping it. Clear the scanned payment ID only when the address
changes, not when the amount changes. Before publishing a spend export, remove stale
artifacts and verify the new file is nonempty and regular. Bound QR reads and animated QR
payloads (currently 2 MiB) independently from the document-export option, preflight UR
fragmentation, reject non-regular/symlink scratch files, show file-only fallback text and
disable the QR CTA when no UR can be produced, and check that the requesting wallet,
profile, account and lock state are still current. Per-recipient PayToMany scanning rejects
UR results before any wallet import; only the wallet-level scanner imports UR payloads.
Wrap native import, export, signing, broadcast and review-state loading in the wallet
network lock and refresh native coins after explicit imports even on an offline signer.
Failed unsigned imports validate before disposing the existing draft; review state checks
the active account owner and only marks reviewed validity after all session checks pass.

## Payment and recovery pitfalls

Keep signed-file relay disabled in both ANON and NERO until wallet2 validates the same
object that will be submitted against reviewed recipients, amounts, fees, payment ID and
change. ANON may sign a reviewed imported unsigned transaction and export the signed file
for external broadcast only; label that limitation. For pending transactions, verify the
reviewed wallet, account, profile and object are still current before starting an
operation, reject multi-transaction pending sets for review, and keep the retryable
reviewed validity separate from mutable native status after a failed sign/export attempt.
A point-in-time check does not prevent a concurrent close. View-only QR key payloads use
`NeroKeyPayloadCodec` with exact version/field validation; restore previews and QR
dialogs must not expose seeds or node credentials.

Allocate receive subaddresses on explicit requests, including opening Receive or
requesting another address. A balance, label or history refresh can run repeatedly
without a user asking to share a new address. Do not remove the active node from the
catalog until another node is active. Capture
the wallet and major index, append exactly once at the native count, confirm the
count advanced by one, store successfully and validate the resulting address
before showing it. An unpaid address may already have been shared. Never recycle
it based on empty history. Refuse issuance if the known indices are ahead of the
native count, and test false or throwing native results on device.

Check status before configuring a managed wallet. Keep setup failures distinct
from credential rejection. For pending payments, test equal totals with
different addresses, amounts or order against PendingPayment.review. Reject
stale accounts and missing request data. Sweeps use wallet2's resulting amount.
For imports, show wallet2 change separately and require storage before
releasing the signed file. Test rejection feedback even when the job returns
normally after catching a failure.

Use one lazy history wrapper and one lazy output wrapper per wallet. Native
refresh deletes borrowed rows. Serialize refresh through the last JNI copy,
load notes before publishing history, and refresh only once on account selection.
Freeze/thaw must retain the displayed owner and match one unspent row across
all accounts by public key, transaction and internal index before and after.
Exercise a concurrent sync and account switch during mutation on both ABIs.

Use WalletState.accountOwner for account actions. Capture the wallet, major
index and profile before launching work. Check isCurrentAccount before and
after native operations. For both single-recipient Send and Pay to Many, pass
that same owner/index to construction and verify the exact pending wrapper on
both sides of unsigned export. In NERO, preflight the same recipient total for
key images before multi-destination construction; after importing key images,
submit the unchanged form without relaxing the single-use draft guard.

View-only multi-destination payments use the same wallet2 transaction set and
`confirmationMessage` review as ANON, but signed-file broadcast stays disabled.
Check `hasUnknownKeyImages()` before using NERO's view-only balance.
When images are missing, require a trusted full node for import. In LWS mode
explain that requirement and keep the scanner closed. After a successful
key-image import, refresh history, outputs and
`WalletState` before resubmitting the unchanged form; wallet2 still decides fees
and selection. A nonzero native handle with non-OK status or a nonempty error
string must be disposed and invalidated before any pending wrapper is published.

When a stable Boolean captures a nullable account check, Kotlin can narrow
the immutable owner after the validity guard. Keep the live session check
at click time because the account can change after form validation.

For light wallet refresh, compare both scan heights, verify owned outputs,
retain transfer indices and freeze state, and distinguish imported key images
from possible server spends. Reconcile cross-account receipts separately from
change. Invalidate fees on init and reject spending from an incomplete scan.
For local broadcasts, compare the exact input images before dropping the
reservation. Check an omitted transaction, a substitute input of equal value
and a stale pool entry after confirmation. Follow the
[LWS procedure](../monero-lws/SKILL.md) for wire and session checks.

## Maintenance & Continuous Learning

Track account changes, reservation ownership and pending-wrapper disposal
through the affected operation. Require disposable-wallet evidence before
claiming balance or spend correctness.

Review the [payment instructions](../../../docs/user/payments.md)
and apply the [documentation procedure](../documentation/SKILL.md).
