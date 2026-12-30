# Receive, send and review payments

These steps use [ANON and NERO 2.4.0](../reference/release-history.md).
ANON can spend. NERO can prepare an unsigned payment and may need
[current key images](offline-signing.md#update-outputs-and-key-images)
to recognize spends. Check the connection and sync status before relying
on a balance. Locked, frozen or already committed funds can reduce what
you can spend.

## Choose or create an account

An account groups activity within one wallet. For example, you can
keep personal payments and club dues in separate accounts. The same seed
and passphrase recover both. The accounts offer no protection
against someone with access to the whole wallet.

1. Check which wallet is open, especially after unlocking ANON. A
   [decoy](privacy.md#set-up-a-decoy-in-anon) has its own funds and
   recovery words. Open **Settings → Accounts** or **More → Accounts**
   on the transaction screen. **More** is the three-dot menu.
2. Tap **+** to create an account, give it a label and choose **Save**.
   To rename an existing account, use the pencil beside it.
3. Select the account and check the selection mark. Confirm the
   account again before receiving, sending or signing a message. If
   the wallet or account changes during a payment, start over from your
   original instructions. A visible draft can belong to an earlier
   selection.

## Receive on a fresh subaddress

A subaddress is a receiving address for the selected account. Giving
different payers different addresses makes it harder for them to match
their records. Timing or shared contact details can still link payments.

1. Open **Receive**. A new screen requests a fresh subaddress. Use
   **+** for another. After locking, check the address again. Reopening
   **Receive** can request a different one. To reuse an earlier address,
   select it from history.
2. Tap the label to give the address a name you will recognize. Avoid
   real names if disclosure would identify the payer.
3. Show the QR code on **Receive** or tap the address to copy it.
   Compare the full pasted address with the one on the wallet screen.
   Tell the payer the amount separately. Never share the view-key QR
   code with a payer.
4. Find the incoming payment in your own synchronized wallet. Check
   [how history displays amounts](#read-history-and-add-a-note) before
   accepting it. A screenshot from the sender cannot confirm receipt.

To find an address again, open **Receive**, tap the history icon and
select a subaddress. Its details show related payments. Use the QR
icon to display that address again. A missing payment in history does
not mean the address has never been shared.

**In development.** The copy button changes from **Copy address** to
**Copy payment request** when a valid amount is visible. The QR code
and copied request include the same amount. A hidden or invalid
amount can make copying unavailable. Leave the field blank for just
the address. Version 2.4.0 shares the address alone.

## Read history and add a note

Select the account, then open the payment. In 2.4.0 the list and the
summary at the top of the details screen round amounts to eight
decimal places. For example, `0.000000001` XMR appears as
`0.00000000`. Account and subaddress totals, **Coin Control** and
available balances on payment forms also round to eight places.
The payment review can show all 12 decimal places.

The circle shows the confirmation count until it reaches ten. A
direction arrow then replaces the count. The row does not distinguish
a pending payment from a failed one. Zero confirmations alone cannot
settle the question. A confirmed output can still be locked.

If the exact amount matters or you see a discrepancy, verify the
payment with a trusted, synchronized wallet that shows full precision.
Never repeat a payment based on a missing or rounded entry.

To add a note, tap the edit icon beside **Description**, enter the note
and choose **Save**. Names and invoice details can reveal the purpose of
a payment to someone with access to the wallet or a decrypted backup.

Open transaction details in private. In 2.4.0, hiding amounts can
still leave destinations, notes, identifiers and a transaction key
visible. Anyone who knows a recipient's address and the transaction
key may be able to verify the payment amount. Keep that key private.

### If review hides amounts

In 2.4.0 the review screen has no control to reveal amounts. **Leave
without confirming.** In private, return to the transaction list and
tap the balance once. This switches amount visibility across the
wallet. The balance itself stays masked while offline. Keep an offline
signer disconnected. Prepare the payment again or rescan the unsigned
payment and check every value in the new review. Stop if anything is
still hidden.

## Pay one or more recipients

**A broadcast payment may be irreversible.** Obtain each address and
amount through a channel you trust. Move somewhere private and make
the amounts visible before review. In 2.4.0 a confirmation button can
remain enabled while the amounts are hidden. If that happens,
[leave the review](#if-review-hides-amounts).

**For an exact payment, turn off Sweep all before entering or scanning
the amount.** In 2.4.0, typing a different amount or scanning another
request can leave the sweep selected. A sweep ignores the amount field
and sends the spendable funds from the selected outputs or account,
less the fee. Check the selection and what the recipient will get.

If you [chose specific outputs](#choose-or-freeze-outputs) in
**Coin Control**, stay in **Send**. **Pay to many** starts a new
form without that selection. In the development source, choosing it
with a manual selection shows an explicit confirmation that the
selection will not be carried before navigating.

1. For one payment, open **Send**. For several, choose **More → Pay to
   many** or **Pay to many** on the Send screen. Use **+** to add rows
   and the trash icon to remove extras. The limit is 16 recipients.
2. Enter each destination or scan it into the intended row. In
   **Pay to many**, use the scanner beside that row. In 2.4.0 a scan
   from the top bar can replace the first address if all rows have
   addresses. A scan can also leave a previous amount in place. Check
   every address and amount again.
3. Enter each exact amount in XMR with a decimal point if needed, up
   to 12 decimal places. Use positive amounts and leave enough for the
   fee. For example, `0.02` and `0.03` XMR send `0.05` XMR in total.
   The fee is additional.
4. Verify the account and tap **Next**. If NERO requests
   [key images](offline-signing.md#update-outputs-and-key-images),
   complete the exchange. Preparation can resume automatically.
5. On **Review payment**, compare each full address, amount, any
   payment ID, fee and total with your instructions. Cancel if anything
   differs or you cannot verify a value.
6. In online ANON, **Broadcast TX** submits the payment. Wait for the
   result. In NERO, **Unsigned TX** opens the
   [offline signing exchange](offline-signing.md). Exporting a request
   leaves it unsigned and unsubmitted.
7. Check outgoing history after submission. **Retry** in 2.4.0 makes
   another submission attempt immediately. If the result is unclear,
   [reconcile the payment](troubleshooting.md#submission-was-interrupted)
   before you retry, sign a replacement or prepare another payment.

Sending several payments together can link recipients in the same
transaction. Use separate payments if that association matters.

**In development.** The revised form separates exact amounts from
sweeps and uses **Review payment** in place of **Next**. Its hidden
review requires **Show details for this review**. **Review again**
returns to the details after a submission error. Keep checking
history before authorizing any new attempt.

### Payment requests

A payment QR can contain just an address or a `monero:` request with
an amount (`tx_amount`), payment ID (`tx_payment_id`), recipient name
(`recipient_name`) or description (`tx_description`). A name cannot
authenticate the recipient. If the amount is missing or zero, check the
requested amount independently and enter it yourself. A request can
expose its contents to a scanner or clipboard reader.

For a single payment, an explicit ID in the request must have 64
hexadecimal characters. The older `payment_id` parameter is accepted
only without `tx_payment_id`. Repeated recognized fields are rejected.
An address with a built-in ID cannot also take a separate ID.
**Editing the address clears the imported ID.**
Check it on the review screen. **Pay to many** rejects scanned requests
with explicit IDs. Ask for compatible instructions instead of dropping
an ID the recipient needs.

## Choose or freeze outputs

An output is a piece of a payment received by the wallet. A payment can
use several outputs and return the unused amount as change. Combining
outputs can link activity. Leave selection to the wallet unless you
need to control which funds you spend.

1. With a full node connected, open **More → Coin Control**. It is
   unavailable offline and in light wallet mode.
2. Check the account and status. Two different outputs can show the
   same rounded amount. If you cannot identify the intended output,
   stop. Choose **Freeze output** to exclude it from selection.
   **Thaw output** removes that restriction. Check the new status
   after refresh. A blockchain lock or a previous spend can still
   prevent selection.
3. To restrict one payment, check eligible outputs and tap **Confirm**
   to open **Send**. Check the available amount and fee. If an output
   disappears, freezes or becomes spent, inspect the selection again
   before continuing.

Freezing is a local wallet choice. A different wallet installation
with the same keys may still spend the output.

## Sign or verify a message

A message signature lets someone check whether a key associated with
an address signed a particular text. It moves no funds. Signing a
statement can link that address to you, so read every word first.

1. Open **Settings → Sign / Verify messages** or **More → Sign / Verify**.
2. To sign in ANON, check the displayed signing address, the first
   address of the active account. Enter the exact text, tap **Sign**
   and approve with your PIN. A signature appears. Share only the
   intended address, exact message and signature.
3. To verify in either app, find **Verify a signature**. Enter the
   address, original message and signature. Keep spaces and line
   breaks intact. Tap **Verify** and check the result.

For example, a valid signature for “I received invoice 42” does not
confirm payment of that invoice. A valid signature may use a view or
spend key. It cannot prove the signer's identity, spending authority or
the truth of the message. If verification fails, recheck all three inputs
with the sender before relying on the statement.
