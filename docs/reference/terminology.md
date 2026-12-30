# Wallet and privacy terms

## What a protection does

- **Anonymity** makes it harder to associate activity with a particular
  person. A network route can obscure an IP address while the recipient
  still recognizes a payment from its timing.
- **Privacy** concerns who can learn, combine, retain or share information
  about you. Giving a service your view key changes that relationship.
- **Confidentiality** limits who can read information. TLS protects data
  in transit between its endpoints. The server still sees the requests.
- **Authenticity** concerns who or what produced a message. An APK
  signature can tie the file to a signing key. You still need a trusted
  record of which key belongs to each app.
- **Integrity** is assurance that the content has stayed intact. A
  checksum can detect a changed download if the expected digest is
  trustworthy. It cannot identify who published the file.
- **Security** includes preventing unauthorized spending, detecting
  tampering and retaining the ability to recover a wallet.
- **Pseudonymity** means acting through an identifier other than your real
  name. Reusing an address lets people who see it compare records. Once
  one party learns your identity, the association can spread.
- **Metadata minimization** reduces clues such as timestamps, connection
  patterns and identifiers. For example, requesting a fixed scan range
  conceals how many addresses you actually use. The request itself can
  still identify the type of client.

These goals can pull in different directions. Backing up a wallet helps
recovery and creates another sensitive copy. Read the
[threat model](../security/threat-model.md) before deciding whom to trust.

## What you hold or share

- **XMR** is the unit of Monero. A wallet uses keys to find and spend
  outputs recorded on the blockchain.
- **Seed** means the ordered recovery words. The **seed passphrase**
  affects which wallet the words recover. ANON requires one for creation
  and [recovery from words](../user/wallet-setup.md#restore-anon-from-words).
  The **wallet PIN** unlocks local access. The **backup password**
  protects a version 4 file. Keep these credentials separate.
- A **restore height** is the block number where the wallet starts
  looking for past payments. A late start can hide earlier payments.
  **Synchronization** brings the wallet's view of payments up to date.
- A **private spend key** authorizes spending. A **private view key**
  lets its holder identify incoming funds. Treat even a view-only QR
  code as private. A **public address** is what you give a payer.
- An **account** groups activity inside one wallet. A **subaddress** is
  another receiving address for that account. Neither creates a separate
  recovery seed. A **decoy profile** has separate wallet data.
- An **output** is an individual amount received in a transaction.
  A payment can consume several outputs and return change. A **key image**
  helps recognize when an output has been spent. A
  [view-only wallet](https://www.getmonero.org/resources/user-guides/view_only.html)
  can miss spends without that information.
- **Confirmation** means inclusion in the chain. An output may remain
  locked after confirmation. A pending transaction may already have left
  your device even if you saw a timeout.

## From request to payment

**Available** funds are the wallet's current estimate of what it can
spend. The total may include locked outputs. A pending transfer can
still fail. A **sweep** directs the spendable amount in the selected
scope, less the fee, to a recipient. Check the actual reviewed amount.

A **payment request** can carry an address, amount and optional payment
ID. Check the request independently. An **unsigned transaction** is a
proposed payment. **Signing** authorizes spending. **Broadcasting** gives
the signed transaction to the network. A signed file can remain usable
after you close the app. See [offline signing](../user/offline-signing.md).

A **message signature** covers text. It can associate a statement with
an address. It cannot establish that a payment took place.

## How a wallet connects

**RPC** is the interface a wallet uses to ask a node for blockchain data
and submit transactions. With a full node the wallet scans locally. A
**Light Wallet Server (LWS)** scans on your behalf. Switching to LWS
changes what the operator can learn.

A **proxy** forwards connections. **SOCKS5** is the protocol used to
request that forwarding. **Loopback** means the local machine in the
context where an address is interpreted. Through a proxy, this can be
the proxy host. **Clearnet** refers here to ordinary network destinations
outside the onion and I2P address spaces. It does not specify whether
the connection uses TLS.

**TLS** protects data on the connection to the service and requires
the server to present a valid certificate. A **VPN** routes traffic
through a provider. Android can exclude individual apps from a VPN.
**Tor** and **I2P** use separate networks with different destinations.

**Daemon trust** is a wallet setting that permits operations such as
checking spent status with a node. A saved node's trust label can
affect selection. Neither setting verifies the operator's honesty.
**Bridges** are alternative entry points to Tor. Configure them in
a supported external Tor provider.

See [connection choices](../user/networking.md) and the
[wallet guides](../README.md#use-the-wallet).
