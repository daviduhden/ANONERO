# Back up and restore ANON

**Keep the seed and original seed passphrase even if you have a backup.**
The encrypted file contains sensitive wallet data, including recovery
words. Anyone who can open the archive can read those words. Store the
password separately and keep the original file under your control.

These steps use [ANON 2.5.2](../reference/release-history.md). Only
ANON's main wallet offers file backup. Keep the
[decoy wallet's](privacy.md#set-up-a-decoy-in-anon) own seed and
passphrase separately. To recover NERO,
[import the view credentials again](wallet-setup.md#set-up-a-view-only-wallet-in-nero).

The seed and original passphrase can recover the keys. A backup can
also preserve local history and notes. For example, a file made on
Monday cannot include a label you added on Tuesday. New exports omit
connection settings and creation time. Keep a separate private record
of the backup date, wallet's primary address, trusted node and route.

## Save a new backup

1. Check that you are in ANON's main wallet. Open **Settings → Export Backup**.
2. Enter the original seed passphrase. Choose and confirm a unique backup
   password of at least 12 characters. Leading and trailing spaces do
   not count toward the minimum. Use a different password from the
   seed passphrase. Keep both separate from the file.
3. Tap **Create**. **Backup Generated Successfully!** means the file
   is ready to export inside the app. Select **Export to File**, choose
   storage you control and save under a new name. Keep personal names,
   wallet addresses and balances out of the filename.
4. Wait for **File saved**. Verify that the file is available outside
   the phone. If the wallet locks or the save is interrupted, the
   provider may have kept a partial copy. Use a fresh destination and
   keep every previously verified backup intact.
5. Test recovery privately on a separate, trusted device before relying
   on the file. Never uninstall the only working copy to test a restore.

**A successful save cannot establish that the file will restore.**
Version 2.4.0 can export a wallet that exceeds the reader's limits.
The reader allows up to 256 MiB per extracted file and 512 MiB total.
The encrypted file has a separate limit of 512 MiB plus 64 KiB.
A small encrypted file can still expand beyond an extraction limit.
Preserve the original and your recovery words if a restore fails.

The development build also limits the metadata file (`anon.json`) to
1 MiB of UTF-8 data. It checks the limits before export and during
restore. An older copy with more metadata can be rejected. Keep the
previous working installation and every verified backup until you
have checked recovery on another trusted device.

## Identify the credentials

| Backup version | What to keep |
| --- | --- |
| 4, current export | Independent backup password and original seed passphrase. Keep the original PIN too if the enclosed wallet copy uses it. |
| 3 | Original seed passphrase. |
| 2 | Original seed passphrase and original PIN. |
| 1 | Original seed passphrase and original PIN. This format lacks an authentication check. Only use a copy whose origin you know. |

Versions 2 through 4 use authenticated encryption. An older installation
may be unable to read version 4. Changing the app PIN today does not
change any credential on a previously exported file. The file format
version is independent of the app version.

Use only a backup you created or whose origin you can verify. A file
that opens successfully could be an older copy or belong to another
wallet. Version 1 lacks protection against deliberate modification.
If you cannot establish the file's origin, use your independently kept
[recovery words](wallet-setup.md#restore-anon-from-words).

## Restore from a file

**Disconnect the device before restoring a legacy file.** In 2.4.0 a
compatible node from an older backup can become active automatically.
An older file can also supply node credentials. Check the operator and
connection settings independently before allowing network access.

For **any backup version**, disconnect if this installation previously
held another wallet. [Check for earlier server approvals](light-wallet-server.md#if-this-installation-held-another-wallet)
before reconnecting. Old settings on a device can apply even if
the file contains no server information.

1. Use a [verified ANON installation](getting-started.md#choose-the-right-download)
   with no existing wallet. Keep the original file intact. Choose
   **Restore Wallet → Restore from backup**.
2. Select the file. Enter the backup password for version 4 or the
   original seed passphrase for an older file. Tap **Restore**.
   ANON checks that the backup belongs to the expected Monero network
   before displaying the preview.
3. In **Backup Preview**, check the restore height and, when available,
   the shortened primary address and node host. A shortened address
   cannot establish the full wallet identity. Stop on any mismatch.
4. Choose **Restore Wallet**. For version 1, the development build
   asks you to confirm that you trust this copy before entering the
   PIN. If you cannot verify its origin, choose **Cancel**. Going
   back from PIN entry requires a new confirmation. For version 4,
   supply the original seed passphrase even if the wallet copy also
   needs its original PIN.
5. If asked for the original PIN, enter the one that protected the copy.
   The original PIN prompt accepts older four-digit PINs. That PIN
   becomes the local PIN after restoration. Otherwise set a new PIN of
   at least five digits. Change it later under **Settings → Change PIN**.
6. If prompted, configure [the route and node](networking.md#select-a-node-and-check-trust)
   or leave the node blank for an offline signer. Before going online,
   check the full primary address against your own record and verify
   the active node, route and credentials. Keep an offline signer
   disconnected.
7. For an online wallet, synchronize and check known payments. Make a
   fresh backup after a successful legacy restore.

If decryption fails, check the version, credentials and file integrity.
If setup reports a partial restore or cannot close a wallet, keep the files
and stop before deleting app data. See
[recovery problems](troubleshooting.md#unlock-restore-or-upgrade-failed).

Restore clears the active server settings. It can add untrusted node
addresses from an older backup to the saved list without credentials and
skips records whose serialized network does not match. Automatic selection
can still choose a compatible node later; check the list before going
online. Corrupt wrapped-secret references block export classification and
legacy recovery fallback.
