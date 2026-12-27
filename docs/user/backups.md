# Back up and restore ANON

Keep the seed and original passphrase even if you have a backup. A backup
is a copy of sensitive wallet files at a particular time. It can become
outdated, corrupted or inaccessible. Only ANON's main profile offers export.
For NERO, [import the view credentials again](wallet-setup.md). Record the
decoy wallet's own seed and passphrase separately.

A seed can recover the keys. A backup can also preserve local history
and notes. For example, a file made on Monday cannot include a label
you added on Tuesday. After a restore, synchronize to check payments
received since the copy was made. New exports omit connection settings.
Keep a separate record of your trusted node and route.

## Save a new backup

1. Check that you are in ANON's main wallet. Open **Settings → Export Backup**.
2. Enter the original seed passphrase. Choose and confirm a unique backup
   password of at least 12 characters. Leading and trailing spaces do
   not count toward the minimum. Use a different password from the
   seed passphrase. Keep both separate from the file.
3. Tap **Create**. After generation, select **Export to File** and save to
   storage you control. The generation message only means the copy is
   ready to export. Wait for the save confirmation and check that the
   file is available outside the phone.
4. Preserve an earlier known-good copy until you have checked the new one.
   Test recovery privately on a separate, trusted device before relying on
   the file. Never uninstall the only working copy to test a restore.

## Identify the credentials

| Backup version | What to keep |
| --- | --- |
| 4, current export | Independent backup password and original seed passphrase. Keep the original PIN too if the enclosed wallet copy uses it. |
| 3 | Original seed passphrase. |
| 2 | Original seed passphrase and original PIN. |
| 1 | Original seed passphrase and original PIN. This format lacks an authentication check. Only use a copy whose origin you know. |

Versions 2 through 4 use authenticated encryption. An older installation
may be unable to read version 4. Changing the app PIN today does not
change any credential on a previously exported file.

## Restore from a file

1. Use a verified ANON installation with no existing wallet. Keep the
   original file intact. Choose **Restore Wallet → Restore from backup**.
2. Select the file. Enter the backup password for version 4 or the
   original seed passphrase for an older file. Tap **Restore**.
   ANON checks that the backup belongs to the expected Monero network
   before displaying the preview.
3. In **Backup Preview**, check the restore height and, when available,
   the shortened primary address and node host. Older files can restore
   a connection automatically. Check the operator and route before
   proceeding. Keep an offline signer disconnected. Stop on any mismatch.
4. Choose **Restore Wallet**. For version 4, supply the original seed
   passphrase even if the wallet copy also needs its original PIN.
5. If asked for the original PIN, enter the one that protected the copy.
   The original PIN prompt accepts older four-digit PINs. That PIN
   becomes the local PIN after restoration. Otherwise set a new PIN of
   at least five digits. Change it later under **Settings → Change PIN**.
6. If prompted, configure [the route and node](networking.md#select-a-node-and-check-trust)
   or leave the node blank for an offline signer. An older restored node
   can be incompatible with your route. Check the active connection.
7. Verify the full primary address and known history after synchronization.
   Make a fresh backup after a successful legacy restore.

If decryption fails, check the version, credentials and file integrity.
If setup reports a partial restore or cannot close a wallet, keep the files
and stop before deleting app data. See [recovery problems](troubleshooting.md).
