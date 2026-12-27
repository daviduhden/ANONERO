# Receive, send and review payments

Before relying on a balance, check the wallet, account, connection and
sync status. **Available** funds can be lower than the total because
some funds are locked, frozen or already committed to another payment.
NERO may need [current key images](offline-signing.md) to recognize spends.

## Choose or create an account

An account groups activity within one wallet. For example, you can
keep personal payments and club dues in separate accounts. The same seed
and passphrase recover both. The accounts offer no protection
against someone with access to the whole wallet.

1. Open **Settings → Accounts** or **More → Accounts** on the
   transaction screen. **More** is the three-dot menu.
2. Tap **+** to create an account, give it a label and choose **Save**.
   To rename an existing account, use the pencil beside it.
3. Select the account and check the selection mark. Confirm the
   account again before receiving, sending or signing a message.

## Receive on a fresh subaddress

A subaddress is a receiving address for the selected account. Giving
different payers different addresses makes it harder for them to match
their records. Timing or shared contact details can still link payments.

1. Open **Receive**. A new screen requests a fresh subaddress. Returning
   after a lock can preserve the one you were already showing. Use
   **+** for another.
2. Tap the label to give the address a name you will recognize. Avoid
   real names if disclosure would identify the payer.
3. Show the payment QR code or tap the address to copy it. Compare the
   full pasted address with the one on the wallet screen. Never share
   the view-key QR code with a payer.
4. Check your own synchronized history for the incoming amount and
   confirmations. A screenshot from the sender cannot confirm receipt.

To find an address again, open **Receive**, tap the history icon and
select a subaddress. Its details show related payments. Use the QR
icon to display that address again.

## Read history and add a note

Select the account, then open a payment in the transaction list. Check the
direction, amount, pending status and confirmations. A pending transfer may
still change. A confirmed output may need more time before you can spend it.
To add a note, tap the edit icon beside **Description**, enter the note
and choose **Save**. Names and invoice details can reveal the purpose of
a payment to someone with access to the wallet or a decrypted backup.

## Pay one or more recipients

**A broadcast payment may be irreversible.** Obtain each address and
amount through a channel you trust. If amounts are hidden, move somewhere
private and make them visible before reviewing.

1. For one payment, open **Send**. For several, choose **More → Pay to
   many** or **Pay to many** on the Send screen. Use **+** to add rows
   and the trash icon to remove extras. The limit is 16 recipients.
2. Enter or scan each destination. Enter a positive XMR amount with at
   most 12 decimal places. Leave enough for the network fee. For a single
   payment, **Sweep all** uses the spendable funds in scope less the fee.
   Check what the recipient will actually get.
3. Tap **Next**. If NERO requests [key images](offline-signing.md),
   complete the exchange and review the form again.
4. On **Review payment**, compare the paying account, each full address,
   amount, any payment ID, fee and total with your instructions. For
   example, payments of `0.02` and `0.03` XMR should send `0.05` XMR
   to recipients in total. The fee is additional. Cancel on any mismatch.
5. In online ANON, **Broadcast TX** submits the payment. Wait for the
   result. In NERO, **Unsigned TX** opens the
   [offline signing exchange](offline-signing.md). Exporting a request
   leaves it unsigned and unsubmitted.
6. Check outgoing history after submission. If a timeout or refresh
   failure leaves the result unclear, [reconcile the payment](troubleshooting.md#submission-was-interrupted)
   before using **Retry** or preparing another payment.

Sending several payments together can link recipients in the same
transaction. Use separate payments if that association matters.

### Payment requests

A payment QR can contain just an address or a `monero:` request with
an amount (`tx_amount`), payment ID (`tx_payment_id`), recipient name
(`recipient_name`) or description (`tx_description`). A name cannot
authenticate the recipient. If the amount is missing or zero, check the
requested amount independently and enter it yourself.

For a single payment, an explicit ID in the request must have 64
hexadecimal characters. The older `payment_id` parameter is accepted
only without `tx_payment_id`. An address with a built-in ID cannot also
take a separate ID. **Editing the address clears the imported ID.**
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
2. Check the account and status. Choose **Freeze output** to exclude
   an output from selection. **Thaw output** removes that restriction.
   Check the new status after refresh. A blockchain lock or a previous
   spend can still prevent selection.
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
