# Receive, send and review payments

Before using a balance, check the wallet, account, connection and sync
status. **Available** funds can be lower than the total because outputs
are locked, frozen or already committed to another payment. NERO may also
need [current key images](offline-signing.md) to recognize spends.

## Receive on a fresh subaddress

1. Open **Settings → Accounts**. Choose or create the account you want.
   Accounts organize one wallet. They share its seed and recovery risks.
2. Open **Receive** and check the account and displayed address. Opening
   a new receive screen requests a fresh subaddress. Returning after a lock
   can preserve the one you were already showing. Use **+** for another.
3. Share just the payment address or its QR code. Check the full address
   after copying. Never send the view-key QR code to a payer.
4. Check your own synchronized history for the incoming amount and
   confirmations before relying on payment. A screenshot from the sender
   cannot confirm receipt.

Use separate subaddresses for different payers. Reusing an address lets
people compare payment requests. A common account, public records or the
same contact details can still link activity.

## Read history and add a note

Select the account, then open a payment in the transaction list. Check the
direction, amount, pending status and confirmations. A pending transfer may
still change. A confirmed output may need more time before you can spend it.
To add a note, tap the edit icon beside **Description**, enter the note
and choose **Save**. Names and invoice details can reveal the purpose of
a payment to someone with access to the wallet or a decrypted backup.

## Pay one or more recipients

1. Get each address and amount through a channel you trust. Open **Send**
   for one destination. For several, choose **Pay to many** in the
   transaction menu and add one row per recipient.
2. Enter or scan each destination. Enter a positive XMR amount with at most
   12 decimal places. For a single payment, **Sweep all** uses the spendable
   balance less the fee. Check the amount the recipient will actually get.
3. Review the paying account, every address, every amount, any payment ID,
   the fee and the total. If amounts are hidden, move somewhere private
   and make them visible before approving. Cancel on any discrepancy.
4. In online ANON, authorize the reviewed payment and wait for the result.
   In NERO, [export the unsigned payment](offline-signing.md). Creating
   or exporting a transaction does not broadcast it.
5. Check history after submitting. A refresh error after submission does
   not prove failure. If uncertain, [reconcile the payment](troubleshooting.md)
   before trying again.

Sending several payments together can link recipients in the same
transaction. Use separate payments if that association matters.

### Payment requests

A `monero:` URI can supply `tx_amount`, `tx_payment_id`, `recipient_name`
and `tx_description`. A name on a payment request does not authenticate
the recipient. Compare the full address independently. For a single
payment, the separate payment ID field accepts a 64-character hexadecimal
ID. The older `payment_id` parameter is accepted only without
`tx_payment_id`. **Pay to many** rejects scanned requests with payment IDs.
Ask for compatible payment instructions instead of dropping a required ID.

## Choose or freeze outputs

An output is a piece of a payment available to the wallet. Combining
outputs can link activity. Leave selection to the wallet unless you have
a reason to control the inputs.

1. With a full node connected, open the transaction menu and select
   **Coin Control**. It is unavailable offline and in LWS mode.
2. Check the active account and output status. Use **Freeze output** to
   exclude an output from selection or **Thaw output** to make it eligible
   again. Confirm the new status after refresh. Freezing is a local wallet
   choice. It does not impose a blockchain lock.
3. To restrict a single payment, select eligible outputs and continue to
   **Send**. If an output disappears, freezes or becomes spent, recheck
   your selection and the fee. Avoid silently changing which funds you use.

## Sign or verify a message

Open **Settings → Sign / Verify messages**. In ANON, check the exact text
and the displayed address, which is the first address of the active
account. Approve with the PIN only if you intend to link yourself to that
address. A message signature moves no funds.

Both apps can verify. Enter the address, original message and signature.
Keep spacing and line breaks intact. A valid signature may use a view or
spend key. It cannot prove the signer's identity, spending authority or
the truth of the message.
