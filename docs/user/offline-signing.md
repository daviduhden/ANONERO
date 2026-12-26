# Prepare in NERO and sign offline in ANON

**Plan the broadcast before starting.** Neither app accepts a signed
transaction file for relay. ANON can export the signed result. You need
a separate, compatible broadcasting tool you trust. If you have no way
to verify and submit that result, stop before signing.

## Prepare two devices

- **Offline ANON** holds the spend key. Keep it disconnected, leave the
  node host blank and keep LWS disabled. A wallet reporting offline does
  not disconnect the rest of Android.
- **Online NERO** uses [view-only credentials](wallet-setup.md) for the
  same primary address. Connect to a [full node](networking.md) whose
  operator you trust. Let the scan finish. The operator can observe
  spent-status queries.

Protect every exchange from observers. QR codes and exported files can
reveal wallet data. Use the wallet scanner rather than a public QR reader.
Avoid synced photo libraries and cloud storage.

## Update outputs and key images

A view key lets NERO find incoming payments. Key images let it recognize
which outputs have been spent without giving it the private spend key.

1. In NERO, open **More → Show Outputs** on the transaction screen. In
   ANON, tap **Scan** to import the output QR (`xmr-output`).
2. In ANON use the resulting key-image screen or **Export Key Images** in
   the transaction menu. Choose **Scan Key Images** in NERO and scan the
   result (`xmr-keyimage`).
3. Wait for successful import and check the refreshed balance. Repeat the
   exchange when new outputs arrive or NERO reports missing key images.
   If a payment form prompted the exchange, review and submit the form
   again with the updated wallet state.

Key-image import needs an active full-node connection with daemon trust.
If LWS is enabled, [switch back to a full node](light-wallet-server.md)
and restart first. A failed save can leave the open wallet changed.
Reopen and check the wallet before retrying an import.

## Review and sign a payment

1. In NERO [prepare the payment](payments.md) and export the unsigned
   transaction (`xmr-txunsigned`). Select **Scan unsigned TX** when offered
   in ANON or use the wallet scanner. A recipient address field cannot
   import a transaction.
2. ANON accepts one transaction per unsigned import. Several recipients
   can belong to one transaction. If the wallet created a set of several
   transactions, stop and prepare a supported payment.
3. On ANON, compare the wallet's own summary against independently verified
   instructions. Check every recipient and amount, payment ID, fee, change
   and transaction count. The summary can appear as text. Reject it if you
   cannot establish exactly what will be signed. If outputs are missing,
   refresh them, import the unsigned payment again and repeat review.
4. Sign in ANON and save the signed result (`xmr-txsigned`). Anyone with
   this result may be able to broadcast it. Keep it under your control.
5. Transfer only the reviewed signed result to your separate broadcaster.
   Check its network route and verify the transaction before submitting
   once. Check history afterward. Never transfer the signing seed or
   private spend key.

## If scanning stops

Grant camera permission to the wallet app and hold the devices steady
until the animated sequence completes. The app limits QR payloads to
2 MiB. Some smaller payloads may also be unsuitable for animation.
If the app offers file export only, use a compatible workflow that
preserves the offline device's isolation or stop. A file export does
not imply that every scanner can import a file.

An offline signer reduces exposure of the spend key. It cannot protect
against a compromised signer, a substituted recipient you approve or
observation of the eventual broadcast.
