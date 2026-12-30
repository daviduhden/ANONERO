# Prepare in NERO and sign offline in ANON

**Plan the broadcast before starting.** Signing authorizes a payment.
Broadcasting sends it to the network. In
[ANON and NERO 2.4.0](../reference/release-history.md), neither app
accepts a signed transaction file for relay. Confirm that a separate
tool you trust can read the signed result, show you the transaction
and submit it. If you cannot verify and submit the result, stop before
signing.

## Prepare two devices

- **Offline ANON** holds the spend key. Keep it disconnected, leave the
  node host blank and keep LWS disabled. A wallet reporting offline does
  not disconnect the rest of Android.
- **Online NERO** uses [view-only credentials](wallet-setup.md#set-up-a-view-only-wallet-in-nero)
  for the same primary address. Connect to a [full node](networking.md)
  whose operator you trust. Let the scan finish. Checking which outputs
  have been spent can let the operator link them to the same session.

During NERO setup, compare the **full primary address** on the
view-key form with your private record from ANON before choosing
**Next**. An abbreviated account address or a new receiving subaddress
cannot establish that the wallets match. Select the intended
[account](payments.md#choose-or-create-an-account) and check it again
after any unlock. Keep the seed and spend key on ANON.

Protect every exchange from observers. Use the wallet scanner and keep
both devices under your control. Avoid public QR readers, synced photo
libraries and cloud storage. The apps use a format called UR to split
transaction data into pieces for animated QR codes. Hold the camera
steady until the receiving app finishes reading them.
The table below gives the direction for each exchange. The view-key QR
used to set up NERO is separate from all four.

## Update outputs and key images

An output is a piece of a payment received by the wallet. NERO can find
these with the view key. ANON uses the output data to produce key images,
which let NERO recognize spends without receiving the private spend key.

| Display on | Scan on | What crosses the gap |
| --- | --- | --- |
| NERO | ANON | Outputs (`xmr-output`) |
| ANON | NERO | Key images (`xmr-keyimage`) |
| NERO | ANON | Unsigned payment (`xmr-txunsigned`) |
| ANON | Separate broadcaster | Signed payment (`xmr-txsigned`) |

**Before scanning key images**, check the
[active node](networking.md#select-a-node-and-check-trust). In 2.4.0,
NERO treats the connected full node as trusted for this operation.
There is no separate approval prompt. If LWS is enabled,
[switch back to a full node](light-wallet-server.md#recover-or-return-to-a-full-node)
and restart first.

1. On NERO's transaction screen, open **More → Show Outputs**. On ANON,
   tap **Scan** on the transaction screen and read NERO's code.
2. ANON should display **Key Images**. You can also use **More → Export
   Key Images**. In NERO, choose **Scan Key Images** on the outputs screen
   and read ANON's code.
3. When you scan from NERO's transaction screen, look for **Key
   images imported**. If a payment form requested the exchange, NERO
   can resume preparation instead. Check the screen, the refreshed
   balance and the full payment again. Repeat the exchange when new
   outputs arrive or NERO reports missing key images.

A failed save can leave the open wallet changed.
Reopen and check the wallet before retrying an import.

**In development.** A new prompt names the node before importing key
images. Choose **Trust once and import** only after you verify that
endpoint and trust its operator. Cancel if the node is unexpected.
Version 2.4.0 does not show this prompt.

## Review and sign a payment

1. In NERO, [prepare the payment](payments.md#pay-one-or-more-recipients)
   and select **Unsigned TX** after review. In ANON, choose **Scan
   unsigned TX** when offered or use **Scan** on the transaction screen.
   The scanner beside a **Pay to many** row rejects transaction
   codes. General scanners can open a review. If you expected an
   address and see a transaction instead, cancel it.
2. ANON accepts one transaction per unsigned import. Several recipients
   can belong to one transaction. If the wallet created a set of several
   transactions, stop and prepare a supported payment.
3. Review the payment on ANON in private. Compare every recipient and
   amount, payment ID, fee, change and transaction count with independent
   instructions. If a text summary omits a detail you need to verify,
   stop. Check the paying account and inputs on NERO too. The selected account on ANON alone
   cannot establish which inputs NERO used.
4. If any amount is hidden, stop. A text summary can block confirmation,
   while a list of masked amounts in 2.4.0 can leave **Confirm** enabled.
   [Leave without confirming and unhide amounts](payments.md#if-review-hides-amounts).
   Keep ANON offline. Scan the unsigned payment again and repeat
   the full review. If outputs are missing, update them first.
5. **Anyone with the signed result may be able to broadcast it.**
   Choose **Confirm** only if you intend to authorize this payment.
   ANON displays **Signed TX**. Transfer the reviewed result using a
   compatible scanner or **Export as file**. Verify that the transfer
   succeeded before tapping **Finish**, which returns to the wallet.
6. Check the separate broadcaster's network route and verify the
   transaction there before submitting once. Never transfer the signing
   seed or private spend key. [Check the result](troubleshooting.md#submission-was-interrupted)
   and update NERO's key images to reconcile spending.

**In development.** The revised review screen labels the NERO action
**Export unsigned transaction** and the ANON action **Sign transaction**.
The signed result still requires a separate broadcaster.

## If scanning stops

Grant camera permission to the wallet app and check the direction and
type of the exchange. Keep the whole code in view. The app limits these
QR payloads to 2 MiB. Some smaller payloads may also be unsuitable for
animation.

**Export as file** can be offered even when the QR code cannot be
displayed. Confirm that the receiving tool accepts that file format
and that the transfer preserves the offline device's isolation. The
wallet scanner needs a compatible QR code. Avoid sending a file to a
service for conversion.

Choose storage you control. A file provider can retain a copy or a
partial write if saving stops. Check the received result before leaving
the exchange. Saving a file gives no evidence that the payment was
broadcast. If submission may already have happened, check its status
before signing again.

An offline signer reduces exposure of the spend key. It cannot protect
against a compromised signer, a substituted recipient you approve or
observation of the eventual broadcast.
