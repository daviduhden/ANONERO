# Wallet features

This comparison covers [version 2.5.2](../reference/release-history.md).
Both release apps use Monero mainnet and require Android 10 or later on
ARM. They have separate storage and signing identities. For installation
and upgrades, start with [Getting started](getting-started.md).

## Choosing a wallet

| Task | ANON (`dev.uhden.anon`) | NERO (`dev.uhden.nero`) |
| --- | --- | --- |
| Create a wallet or recover from seed | Yes | No |
| Import an address, private view key and restore height | No | Yes |
| Receive, use accounts and review history | Yes | Yes, update key images for spends |
| Prepare a payment to one or more recipients | Yes | Unsigned export only |
| Sign a payment | Yes, including offline | No |
| Broadcast a payment created in the online wallet | Yes | No |
| Broadcast an imported signed file | No | No |
| Sign or verify a message | Both | Verify only |
| Export an encrypted backup | Main wallet | No |
| Restore an encrypted backup | Empty installation | No |
| Create a decoy and duress PIN | Main wallet | No |
| Use a full node or [experimental light wallet server (LWS)](light-wallet-server.md) | Yes | Yes |
| Lock the app, use stealth mode or wipe the active wallet | Yes | Yes |

## First run and wallet provisioning

If you already have the app, [check the update path](getting-started.md#update-an-existing-installation)
before replacing an installation. For a first wallet, learn
[which secret you need](wallet-setup.md#know-which-secret-you-need)
before entering anything.

- **ANON** can [create a 16-word wallet](wallet-setup.md#create-a-wallet-in-anon),
  [restore from 16 or 25 words](wallet-setup.md#restore-anon-from-words)
  or [open a backup](backups.md#restore-from-a-file).
- **NERO** can [import view credentials](wallet-setup.md#set-up-a-view-only-wallet-in-nero).
  Anyone who obtains these credentials can learn about incoming
  payments. They cannot restore access to your spending keys.

An online wallet needs a route and compatible node. An offline ANON
signer can leave the node blank. Configure a Light Wallet Server (LWS)
separately in Settings after setup.

## Home, accounts, and subaddresses

[Create and label accounts](payments.md#choose-or-create-an-account)
to organize one wallet. Check the active account after reopening.
[Issue a fresh subaddress](payments.md#receive-on-a-fresh-subaddress)
for each payer, show a QR code and [check history or add a note](payments.md#read-history-and-add-a-note).

## Sending and coin control

[Pay one or more recipients](payments.md#pay-one-or-more-recipients)
covers payment requests, exact amounts, sweep, fees and review. Use
[coin control](payments.md#choose-or-freeze-outputs) with a full node
to select or freeze individual outputs. Coin control is unavailable offline
and in light-wallet mode.

### View-only sending

NERO needs current key images to identify spends. Importing them requires
a full node whose operator you trust. The operator can observe requests
to check whether outputs have been spent. An unsigned payment still
needs review, signing and separate broadcast.

## Airgapped QR/UR exchange

[Prepare in NERO and sign offline in ANON](offline-signing.md) covers
outputs, key images, unsigned and signed payments, the single-transaction
import limit and what to do when an animated QR code is too large.

## Message signing and verification

[Sign or verify a message](payments.md#sign-or-verify-a-message)
without moving funds. A valid signature alone cannot establish identity
or spending authority.

## Backups

[Save and restore an encrypted backup](backups.md) explains version
4 passwords, older formats, preview checks and handling recovery failures.
A backup can contain local wallet data that a seed alone cannot reproduce.

## Network connections and synchronization

[Connect to a node](networking.md) covers embedded Tor, external Tor,
I2P, system VPN and custom SOCKS5. The [route matrix](../architecture/network-transport.md#choose-a-route)
lists compatible destinations. [Light Wallet Server](light-wallet-server.md)
explains the view-key disclosure, operator requirements and how to return
to a full node.

## Anonymity, privacy, and coercion features

[Protect the wallet on your device](privacy.md) covers the PIN,
background locking, notification previews and clipboard. Stealth mode
can limit local exposure while the wallet continues to use the network.

For a separate wallet, review the
[decoy and duress PIN steps](privacy.md#set-up-a-decoy-in-anon).
A decoy can be discovered. Read the
[wipe precautions](privacy.md#wipe-only-after-confirming-recovery)
before removing a wallet. Tor cannot hide information you share with an
operator. See the [security model](../security/threat-model.md) for
other limits.

## Settings and language

Use **Settings** for theme, language, security, accounts and connections.
The interface supports English, Spanish (Spain), Russian and Simplified
Chinese. The [troubleshooting guide](troubleshooting.md) covers sync,
missing funds, interrupted submissions, recovery, QR errors and diagnostics.
