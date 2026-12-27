# Prepare in NERO and sign offline in ANON

**Plan the broadcast before starting.** Signing authorizes a payment.
Broadcasting sends it to the network. Neither app accepts a signed
transaction file for relay. You need a separate, compatible broadcasting
tool you trust. If you have no way to verify and submit the result, stop
before signing.

## Prepare two devices

- **Offline ANON** holds the spend key. Keep it disconnected, leave the
  node host blank and keep LWS disabled. A wallet reporting offline does
  not disconnect the rest of Android.
- **Online NERO** uses [view-only credentials](wallet-setup.md#set-up-a-view-only-wallet-in-nero)
  for the same primary address. Connect to a [full node](networking.md)
  whose operator you trust. Let the scan finish. The operator can observe
  requests to check whether outputs have been spent.

Protect every exchange from observers. Use the wallet scanner and keep
both devices under your control. Avoid public QR readers, synced photo
libraries and cloud storage. Animated QR codes carry a series of pieces.
Hold the camera steady until the receiving app finishes reading them.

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

1. On NERO's transaction screen, open **More → Show Outputs**. On ANON,
   tap **Scan** on the transaction screen and read NERO's code.
2. ANON should display **Key Images**. You can also use **More → Export
   Key Images**. In NERO, choose **Scan Key Images** on the outputs screen
   and read ANON's code.
3. Wait for **Key images imported** in NERO and check the refreshed
   balance. Repeat when new outputs arrive or NERO reports missing key
   images. If a payment form prompted the exchange, check the form and
   submit it again.

Key-image import requires an active trusted full-node connection.
If LWS is enabled, [switch back to a full node](light-wallet-server.md#recover-or-return-to-a-full-node)
and restart first. A failed save can leave the open wallet changed.
Reopen and check the wallet before retrying an import.

## Review and sign a payment

1. In NERO, [prepare the payment](payments.md#pay-one-or-more-recipients)
   and select **Unsigned TX** after review. In ANON, choose **Scan
   unsigned TX** when offered or use **Scan** on the transaction screen.
   A recipient address field cannot import a transaction.
2. ANON accepts one transaction per unsigned import. Several recipients
   can belong to one transaction. If the wallet created a set of several
   transactions, stop and prepare a supported payment.
3. On ANON, compare the wallet's own summary with independently verified
   instructions. Check every recipient and amount, payment ID, fee,
   change and transaction count. The summary can appear as text. If
   stealth mode hides it, confirmation is disabled. Find a private
   place and inspect the complete details. If outputs are missing, update
   them, import the unsigned payment again and repeat the review.
4. **Anyone with the signed result may be able to broadcast it.**
   Choose **Confirm** only if you intend to authorize this payment.
   ANON displays **Signed TX**. Transfer the reviewed result using a
   compatible scanner or **Export as file**. Verify that the transfer
   succeeded before tapping **Finish**, which returns to the wallet.
5. Check the separate broadcaster's network route and verify the
   transaction there before submitting once. Never transfer the signing
   seed or private spend key. [Check the result](troubleshooting.md#submission-was-interrupted)
   and update NERO's key images to reconcile spending.

## If scanning stops

Grant camera permission to the wallet app and check which device should
display the code. The app limits these QR payloads to 2 MiB. Some smaller
payloads may also be unsuitable for animation. If the app offers only
file export, make sure the intended receiver supports that file and the
transfer preserves the offline device's isolation. Otherwise, stop.

An offline signer reduces exposure of the spend key. It cannot protect
against a compromised signer, a substituted recipient you approve or
observation of the eventual broadcast.
