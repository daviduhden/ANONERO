# Wallet features

Use this page to choose an app or find a task. For installation and
upgrades, start with [Getting started](getting-started.md). Both release
apps use Monero mainnet and require Android 10 or later on ARM. They have
separate storage and signing identities.

## Choosing a wallet

| Task | ANON (`dev.uhden.anon`) | NERO (`dev.uhden.nero`) |
| --- | --- | --- |
| Create a wallet or recover from seed | Yes | Import view credentials only |
| Receive, use accounts and review history | Yes | Yes, update key images for spends |
| Prepare a payment to one or more recipients | Yes | Unsigned export only |
| Sign a payment | Yes, including offline | No |
| Broadcast a payment created in the online wallet | Yes | No |
| Broadcast an imported signed file | No | No |
| Sign or verify a message | Both | Verify only |
| Export or restore an encrypted backup | Main wallet | No |
| Create a decoy and duress PIN | Main wallet | No |
| Use a full node or experimental LWS | Yes | Yes |
| Lock the app, use stealth mode or wipe the active wallet | Yes | Yes |

## First run and wallet provisioning

[Set up the wallet](user/wallet-setup.md) to create a 16-word Polyseed
wallet, restore from 16 or 25 words or import view credentials into NERO.
Choose a route and a compatible full node during setup. Configure LWS
separately in Settings after setup.

## Home, accounts, and subaddresses

[Receive and check payments](user/payments.md) explains how to select an
account, issue a fresh subaddress, show a QR code and review pending or
confirmed transactions. Accounts share one wallet. Check the active
account again after reopening.

## Sending and coin control

[Pay one or more recipients](user/payments.md#pay-one-or-more-recipients)
covers payment requests, exact amounts, sweep, fees and review. Use
[coin control](user/payments.md#choose-or-freeze-outputs) with a full node
to select or freeze individual outputs. Coin control is unavailable offline
and in light-wallet mode.

### View-only sending

NERO needs current key images to identify spends. Importing them requires
a trusted full-node connection. An unsigned payment still needs review,
signing and separate broadcast.

## Airgapped QR/UR exchange

[Prepare in NERO and sign offline in ANON](user/offline-signing.md) covers
outputs, key images, unsigned and signed payments, the single-transaction
import limit and what to do when an animated QR code is too large.

## Message signing and verification

[Sign or verify a message](user/payments.md#sign-or-verify-a-message)
without moving funds. A valid signature alone cannot establish identity
or spending authority.

## Backups

[Save and restore an encrypted backup](user/backups.md) explains version
4 passwords, older formats, preview checks and handling recovery failures.
A backup can contain local wallet data that a seed alone cannot reproduce.

## Network connections and synchronization

[Connect to a node](user/networking.md) covers embedded Tor, external Tor,
I2P, system VPN and custom SOCKS5. The [route matrix](architecture/network-transport.md#choose-a-route)
lists compatible destinations. [Light Wallet Server](user/light-wallet-server.md)
explains the view-key disclosure, operator requirements and how to return
to a full node.

## Anonymity, privacy, and coercion features

[Protect the wallet on your device](user/privacy.md) covers the PIN,
background locking, notification previews, clipboard, decoy, duress PIN
and secure wipe. A decoy can be discovered. Tor cannot hide information
you share with an operator. See the [security model](security-model.md)
for other limits.

## Settings and language

Use **Settings** for theme, language, security, accounts and connections.
The interface supports English, Spanish (Spain), Russian and Simplified
Chinese. The [troubleshooting guide](user/troubleshooting.md) covers sync,
missing funds, interrupted submissions, recovery, QR errors and diagnostics.
