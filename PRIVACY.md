# Privacy

Chameleonkit is a self-custodial wallet reference. There is no Chameleonkit server
account and no Chameleonkit analytics or telemetry in the web or Android
wallet: keys, the recovery phrase and wallet data stay on the
user's device, encrypted at rest where the app stores them.

What leaves the device, and to whom:

- **Chain data providers.** To show balances, history and prices and
  to broadcast a transaction the user signed, the wallet contacts
  public RPC endpoints, indexers and price services named in the
  chain registry. Those providers see the requesting IP address and
  the public addresses or transaction being queried, as with any
  wallet that reads public chains. They never receive the recovery
  phrase or private keys.
- **The static host.** The example web wallet is served as static
  files (currently GitHub Pages). The host sees ordinary web-server
  request data (IP address, user agent, requested path). Self-hosting
  the same static build removes that host from the picture; see
  [repository operations](docs/REPOSITORY-OPERATIONS.md).
- **Payment links.** A payment link carries the invoice details its
  creator put in it. Anyone holding the link can read those details.

What this document is not: it is not a sanctions-screening process,
a Cyber Resilience Act conformity process, or legal advice. Those
remain open items for anyone operating a production deployment, and
nothing here claims they are done.
