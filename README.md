<!-- markdownlint-disable MD041 MD001 -->
<div align="center">

<img src="docs/chameleon.png" alt="ChameleonSI chameleon mascot" width="280">

# ChameleonSI

### Open-source wallet builder and kit for AI agents and lazy devs

[![CI](https://github.com/Pr3eve6ti2o/ChameleonSI/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Pr3eve6ti2o/ChameleonSI/actions/workflows/ci.yml?query=branch%3Amain) [![CodeQL](https://github.com/Pr3eve6ti2o/ChameleonSI/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/Pr3eve6ti2o/ChameleonSI/actions/workflows/codeql.yml?query=branch%3Amain) [![MIT licence](https://img.shields.io/github/license/Pr3eve6ti2o/ChameleonSI)](LICENSE) [![Live demo](https://img.shields.io/badge/demo-live-brightgreen)](https://pr3eve6ti2o.github.io/ChameleonSI/) [![95 chains](https://img.shields.io/badge/chains-95-blue)](docs/CAPABILITY-MAP.md) [![Web and Android](https://img.shields.io/badge/platforms-web%20%2B%20Android-orange)](#features)

**Open-source AI Wallet Builder guide and kit** — a step-by-step build guide, a functional example web wallet, a full Android wallet, and scripts that generate a new project from one plain request.

[![Try example wallet](https://img.shields.io/badge/%E2%96%B6%20Try%20example%20wallet-2ea44f?style=for-the-badge)](https://pr3eve6ti2o.github.io/ChameleonSI/) [![Build with prompts](https://img.shields.io/badge/Build%20with%20prompts-0969da?style=for-the-badge)](docs/BUILD-WITH-PROMPTS.md) [![Read the guide](https://img.shields.io/badge/Read%20the%20guide-6e5494?style=for-the-badge)](docs/index.md)

The live demo is the latest published build of this branch. [Live demo](https://pr3eve6ti2o.github.io/ChameleonSI/) · [Build with prompts](docs/BUILD-WITH-PROMPTS.md) · [Documentation](docs/index.md) · [Capability map](docs/CAPABILITY-MAP.md) · [Android wallet](apps/android/README.md) · [Security](SECURITY.md)

<a href="https://pr3eve6ti2o.github.io/ChameleonSI/"><img src="docs/preview/home-desktop.png" alt="Home screen of the Chameleonkit example web wallet on desktop" width="100%"></a>

<sub>Example web wallet, desktop, fully loaded in watch-only mode on a public address. Build your own in a few prompts — no account or API key needed to try it.</sub>

</div>

> **This is a builder guide with functional example wallets.** Use the guide to build your own wallet; the web and Android wallets in this repo are working examples of what it builds.

## Features

| Feature | Web | Android |
| --- | :---: | :---: |
| Create, import and watch-only wallets | Yes | Yes |
| Balances, prices and history | Yes | Yes |
| Receive with QR | Yes | Yes |
| Send with offline signing | Yes | Yes |
| Swap quotes and execution | Yes | Yes |
| NFTs | Yes | Yes |
| Payment pages with fresh address per page | Yes | — |
| Auto-sweep for merchants (EVM and Tron) | Settings | — |
| Build it with an AI agent in a few prompts | Yes | Yes |
| Open source, self-custodial | Yes | Yes |

Chain-by-chain truth is in the [capability map](docs/CAPABILITY-MAP.md): 95 chains listed, 94 balance-verified as declared, 34 history-verified, 33 payable, 69 offline-signing.

## Start here

| Way | Who it suits | Start |
| --- | --- | --- |
| Build the web wallet with an agent | You have an AI coding agent and a template, screenshot or brief | [Build with prompts](docs/BUILD-WITH-PROMPTS.md) |
| Build the Android wallet with an agent | You want the native Android wallet built for you | [Build with prompts](docs/BUILD-WITH-PROMPTS.md) and the [Android wallet](apps/android/README.md) |
| Try the example wallet | You want to see it working first, with a disposable wallet | [Live example wallet](https://pr3eve6ti2o.github.io/ChameleonSI/) |
| Build manually | You prefer to read and code it yourself | [How Chameleonkit works](docs/HOW-IT-WORKS.md), then the [specification](docs/CREATE-THIS-SPEC.md) |

### Agent quickstart

Give your AI agent [Build with prompts](docs/BUILD-WITH-PROMPTS.md), your template or brief, and the [wallet-builder skill](docs/WALLET-BUILD-SKILL.md) — the skill that teaches an agent to create the wallet from any supplied template. It builds the web or Android wallet step by step. Check exactly what works on each chain in the [capability map](docs/CAPABILITY-MAP.md), and which features are free or paid in the [Free and Paid guide](docs/FREE-PAID-GUIDE.md).

### Manual quickstart

Clone the repo and run the example web wallet yourself — Git and Node 22, commands in [Quick start](#quick-start) below. For Android you need JDK 17 and Android SDK 36; see the [Android wallet](apps/android/README.md).

> **Android:** `apps/android` is the full Chameleonkit Android wallet (native Kotlin/Compose, `com.bawa.wallet`). State, counts and build commands: [apps/android/README.md](apps/android/README.md); codebase map: [apps/android/CODEBASE-GUIDE.md](apps/android/CODEBASE-GUIDE.md); canonical skill: `.agents/skills/perfect-android-wallet/SKILL.md`.

<details>
<summary><strong>Contents</strong> — sections and detailed links</summary>

**In this README**

- [Features](#features)
- [Who it is for](#who-it-is-for)
- [Chain support](#chain-support)
- [Quick start](#quick-start)
- [Free vs Paid](#free-vs-paid)
- [Folder map](#folder-map)
- [Documentation](#documentation)
- [Security and limits](#security-and-limits)
- [Screenshots](#screenshots)
- [Contributing and licence](#contributing-and-licence)

**Build with Chameleonkit**

- [Build with prompts](docs/BUILD-WITH-PROMPTS.md) — build a web or Android wallet in a few prompts
- [How Chameleonkit works](docs/HOW-IT-WORKS.md) — the whole system in plain language
- [Full specification](docs/CREATE-THIS-SPEC.md) — every screen, rule and limit
- [Wallet builder](WALLET_BUILDER.md) — generate a project from one plain request
- [Wallet-builder skill](docs/WALLET-BUILD-SKILL.md) — teach an agent to create the wallet from any supplied template
- [Architecture](ARCHITECTURE.md) — code map for the web wallet
- [Android wallet](apps/android/README.md) — the full Chameleonkit wallet app
- [Android codebase guide](apps/android/CODEBASE-GUIDE.md) — how the Android wallet is put together

**Reference**

- [Documentation index](docs/index.md) — find any document
- [Capability map](docs/CAPABILITY-MAP.md) — what works on each of the 95 chains
- [Free and Paid guide](docs/FREE-PAID-GUIDE.md) — which features need a key, and what they cost
- [Screenshot inventory](docs/preview/README.md) — every preview capture, desktop and mobile
- [Credits](docs/CREDITS.md) — libraries and sources Chameleonkit builds on

**Project**

- [Try the example web wallet](https://pr3eve6ti2o.github.io/ChameleonSI/)
- [Security policy](SECURITY.md) — report a problem privately
- [Contributing](CONTRIBUTING.md)
- [Licence](LICENSE)

</details>

## Who it is for

| Reader | Start here |
| --- | --- |
| Building with an AI agent | [Build with prompts](docs/BUILD-WITH-PROMPTS.md) |
| Building manually | [How Chameleonkit works](docs/HOW-IT-WORKS.md), then the [specification](docs/CREATE-THIS-SPEC.md) |
| Evaluating chain/feature support | [Capability map](docs/CAPABILITY-MAP.md) and [Free and Paid guide](docs/FREE-PAID-GUIDE.md) |
| Experienced crypto user checking behaviour | [Live example wallet](https://pr3eve6ti2o.github.io/ChameleonSI/) and [security policy](SECURITY.md) |

| Part | What it is |
| --- | --- |
| Guide (`docs/`) | How to build the wallet, step by step |
| Web wallet (`apps/web`) | Working example that runs in the browser. Create, import, watch, receive, send, swap and payment pages |
| Android wallet (`apps/android`) | Full self-custodial wallet (`com.bawa.wallet`); see its README |
| Builder (`scripts/build-wallet.mjs`) | Turns a request such as "Create a Web wallet" into a project |

## Chain support

The web wallet lists 95 chains: 22 enabled by default and 73 expanded, reachable through Networks and Add Token. Verification is per operation, not one number: 94 chains are balance-verified as declared, 34 are history-verified, 33 are payable and 69 support offline signing as defined in the [capability map](docs/CAPABILITY-MAP.md). What works differs by chain, so check that map before you rely on one.

| Capability | Count |
| --- | ---: |
| Chains listed | 95 (22 default, 73 expanded) |
| Balance-verified as declared | 94 |
| History-verified | 34 |
| Payable payment pages | 33 |
| Offline signing | 69 |
| EVM sign and broadcast | 65 |

The web registry export is 95 chains, 191 RPC endpoints, 56 testnets and 23 default tokens. The Android wallet carries its own chain set (29 EVM built-ins + custom networks + non-EVM; `apps/android/README.md`) and does not bundle that export.

What the web wallet does today, in short:

- Create or import a wallet, watch-only wallets, and EVM private-key import.
- Balances, prices and history from public endpoints. A loading balance never shows a false $0.00.
- Receive with a QR card. Send with offline signing on 69 chains; sending to the network (broadcast) works on the 65 EVM chains only. The other 4 signing chains (BTC, TRX, TON, SOL) are sign-only.
- Swap quotes from LI.FI, Velora and STON.fi, with offline signing. A funded swap is not verified yet.
- Payment pages on 33 payable chains, with a fresh address per page. Of those 33, 23 also sign and broadcast; that 23 is a payable subset, not the Send total (69 sign, 65 EVM broadcast). The payer needs no wallet. There is no Chameleonkit server, no server API and no webhooks by default: nothing calls your system back. Merchants who want EVM and Tron collections consolidated automatically (auto-sweep is EVM and Tron only) may self-host the optional auto-sweep relayer in [`tools/autosweep-relayer/`](tools/autosweep-relayer/README.md) (CREATE2 forwarder per invoice, immutable collection destination, gas-only key, testnet-first, contracts unaudited; runs on a small VPS, or stateless on Vercel's free tier within its limits — no cron sweep in stateless mode and non-commercial use, so real merchants belong on Pro or a VPS). See [docs/AUTO-SWEEP.md](docs/AUTO-SWEEP.md). The API key identifies your phrase for your records and a future server API; it gates nothing server-side today, is never inside a payment link, and regenerating it does not revoke links already shared. New payment links are Ed25519-signed: the signature proves link integrity and key consistency, not merchant identity, so anyone with a link can still open it and the merchant name on a page proves nothing. Signed links never expire. Legacy unsigned links expire 30 minutes after issue and when the payer navigates back. A merchant can publish an identity record (name and recipient addresses bound to their signing key) where payers already trust them, and a payer device that pins it refuses unsigned or differently-signed claims to that identity.
- 56 devnet chains for testing.

Details, limits and what is not checked are in the [capability map](docs/CAPABILITY-MAP.md).

## Quick start

To run the web wallet you need Git and Node 22.

```sh
git clone https://github.com/Pr3eve6ti2o/ChameleonSI.git
cd ChameleonSI/apps/web
npm ci
npm run build
npm run preview
```

Open the address that the last command prints.

To generate a new project, run this from the repository root:

```sh
node scripts/build-wallet.mjs "Create a Web wallet"
```

The project is written to `generated/<profile-id>`, with a JSON report. See [WALLET_BUILDER.md](WALLET_BUILDER.md).

For Android, run `node scripts/generate-project.mjs android-wallet`. You need JDK 17 and Android SDK 36 to build it.

Payment pages: 33 payable chains, fresh address per page, signed links never expire, legacy unsigned links expire after 30 minutes and on back-navigation. Full rules: [specification](docs/CREATE-THIS-SPEC.md) and [capability map](docs/CAPABILITY-MAP.md).

If you use an AI agent, give it the prompts in [Build with prompts](docs/BUILD-WITH-PROMPTS.md).

### Commands

Run web commands from `apps/web`; root commands from the repository root.

| Task | Command |
| --- | --- |
| Web development | `npm run dev` |
| Web production build | `npm run build` |
| Preview the build | `npm run preview` |
| Web tests | `npm test` |
| Web lint / typecheck | `npm run lint` / `npm run typecheck` |
| Repository checks | `npm run check` (root) |
| Android unit tests, lint, debug build | `cd apps/android && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` |

```mermaid
flowchart LR
  Guide[Builder guide] --> Agent[AI agent or developer]
  Agent --> Web[Example web wallet]
  Agent --> Android[Example Android wallet]
  Guide --> Registry[Chain and capability registry]
  Registry --> Web
  Registry --> Android
```

## Free vs Paid

Chameleonkit is free under the MIT licence. Some features need a key from another company. Those companies set their own limits and prices.

| Feature | What you need |
| --- | --- |
| Balances, prices and most history | No key. Public services limit how often you can ask |
| LI.FI and Velora swap quotes | No key. Network gas and swap fees still apply |
| STON.fi swap quotes | No key, but switched off by default: its counterparty cannot be verified here. A build must set `VITE_ENABLE_UNVERIFIED_PATHS=1` |
| BNB Smart Chain payment history | Free NodeReal key |
| Base payment history and some NFT lookups | Free Ankr key |
| Solana NFTs | Helius key and a feature flag. Off by default |
| Relay swap quotes | Secret Relay API key held by a proxy server that you run, named in `VITE_RELAY_PROXY_URL`. Neither is set up in the public build, so Relay quotes do not run there |
| Buy with a card | A provider account. Hidden until you set one up |
| Hosting | Static hosting. It can be free or paid |

The keys are optional. Details and provider limits are in the [Free and Paid guide](docs/FREE-PAID-GUIDE.md). Check the provider's own page for current prices.

Key names are in [apps/web/.env.example](apps/web/.env.example). Any `VITE_*` value is visible to everyone who opens your site. Do not put a secret in one.

## Folder map

| Folder | Contents |
| --- | --- |
| `apps/` | Web wallet and Android wallet |
| `docs/` | Guide, specification and reference |
| `ai/`, `registry/` | Prompts, profiles, and chain and capability data for agents and scripts |
| `scripts/`, `tools/` | Builder, checks and command-line tools |
| `templates/`, `packages/`, `patches/` | Project templates, shared code and dependency patches |
| `test/`, `tests/` | Tests |
| `captcha/` | Separate captcha toolkit |
| `.agents/`, `.github/` | Agent skills (including the Android wallet skill) and CI workflows |
| `contracts/` | Auto-sweep forwarder contract sources (EVM and Tron) |
| `skills/` | Index to the wallet-builder skills and templates |

## Documentation

| You want to | Read |
| --- | --- |
| Find any document | [Documentation index](docs/index.md) |
| Understand how it works | [How Chameleonkit works](docs/HOW-IT-WORKS.md) |
| Build with an AI agent | [Build with prompts](docs/BUILD-WITH-PROMPTS.md) |
| Read the full specification | [Specification](docs/CREATE-THIS-SPEC.md) |
| Use payment pages and the API key | [Specification, section 32](docs/CREATE-THIS-SPEC.md) |
| Read the code map | [Architecture](ARCHITECTURE.md) |
| Report a security problem | [Security policy](SECURITY.md) |
| See what changed | [Changelog](CHANGELOG.md) |

## Security and limits

- Chameleonkit is not a hosted wallet, custody service or exchange.
- The recovery phrase is encrypted in your browser. **A password is optional. Without one, the encryption gives no real protection.** Creating or importing without one now needs an explicit acknowledgement that anyone with the device, or a copy of its browser storage, can open the wallet and spend from it.
- **Passphrase policy:** BIP-39, 24 words, empty BIP-39 passphrase. The same phrase with a different passphrase is a different wallet — record the BIP-39 passphrase policy with the phrase. If a restored wallet looks empty, re-derive your recorded first address with the recorded path and policy; do not conclude the funds were never sent to that address, and never re-fund a guess.
- Watch-only wallets cannot sign.
- Signing works on 69 chains. Send broadcast works only on the 65 EVM chains (Ethereum and compatible chains), and only when you press Send. Do not quote 23 as the Send total: 23 is only the sign-and-broadcast subset within the 33 payable payment chains. Swap execution can also broadcast a TON order through STON.fi.
- One live mainnet send is recorded, on OP Mainnet on 2026-11-29. Funded swaps and card purchases are not verified. Disposable testnet signing (Sepolia, Bitcoin testnet4 with a synthetic UTXO, TRON Nile shape) is proven offline in tests; funded broadcast and mainnet funded proof are NOT-RUN.
- A recovery-rehearsal test landed 2026-12-24 (`apps/web/src/wallet/recovery-rehearsal.test.ts`) and the rehearsal was executed 8/8; a real-funds or physical-device recovery rehearsal has not been done.

Report security problems [privately](https://github.com/Pr3eve6ti2o/ChameleonSI/security/advisories/new). Never share a recovery phrase or private key.

## Screenshots

Retaken 2026-12-31 from the live example web wallet, fully loaded (balances, prices and history settled) in watch-only mode on a public address, plus the Android app (0.10.88) from inside. Desktop, mobile and Android in separate grids; tap any image for the full-size capture. More screens are in [docs/preview](docs/preview/README.md).

<!-- Keep the raw HTML tables with one tbody per row: Markdown tables
     gain a blank header strip and striped rows on GitHub. Images use
     width="100%" so each grid scales to the reader's screen instead of
     forcing horizontal scroll on a phone. -->

### Desktop

<table>
<tbody><tr><td width="33%"><sub><strong>Home</strong></sub><br><a href="docs/preview/home-desktop.png"><img src="docs/preview/home-desktop-thumb.png" alt="Home screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td><td width="33%"><sub><strong>Assets</strong></sub><br><a href="docs/preview/assets-desktop.png"><img src="docs/preview/assets-desktop-thumb.png" alt="Assets screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td><td width="33%"><sub><strong>Receive</strong></sub><br><a href="docs/preview/receive-desktop.png"><img src="docs/preview/receive-desktop-thumb.png" alt="Receive screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td></tr></tbody>
<tbody><tr><td width="33%"><sub><strong>Send</strong></sub><br><a href="docs/preview/send-desktop.png"><img src="docs/preview/send-desktop-thumb.png" alt="Send screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td><td width="33%"><sub><strong>Swap</strong></sub><br><a href="docs/preview/swap-desktop.png"><img src="docs/preview/swap-desktop-thumb.png" alt="Swap screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td><td width="33%"><sub><strong>Add Token</strong></sub><br><a href="docs/preview/add-token-desktop.png"><img src="docs/preview/add-token-desktop-thumb.png" alt="Add Token screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td></tr></tbody>
<tbody><tr><td width="33%"><sub><strong>Wallets</strong></sub><br><a href="docs/preview/wallets-desktop.png"><img src="docs/preview/wallets-desktop-thumb.png" alt="Wallets screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td><td width="33%"><sub><strong>Security</strong></sub><br><a href="docs/preview/security-desktop.png"><img src="docs/preview/security-desktop-thumb.png" alt="Security screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td><td width="33%"><sub><strong>Activity</strong></sub><br><a href="docs/preview/activity-desktop.png"><img src="docs/preview/activity-desktop-thumb.png" alt="Activity screen of the Chameleonkit example web wallet on desktop" width="100%"></a></td></tr></tbody>
</table>

### Mobile

<table>
<tbody><tr><td width="33%"><sub><strong>Home</strong></sub><br><a href="docs/preview/home-mobile.png"><img src="docs/preview/home-mobile-thumb.png" alt="Home screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td><td width="33%"><sub><strong>Assets</strong></sub><br><a href="docs/preview/assets-mobile.png"><img src="docs/preview/assets-mobile-thumb.png" alt="Assets screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td><td width="33%"><sub><strong>Receive</strong></sub><br><a href="docs/preview/receive-mobile.png"><img src="docs/preview/receive-mobile-thumb.png" alt="Receive screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td></tr></tbody>
<tbody><tr><td width="33%"><sub><strong>Send</strong></sub><br><a href="docs/preview/send-mobile.png"><img src="docs/preview/send-mobile-thumb.png" alt="Send screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td><td width="33%"><sub><strong>Swap</strong></sub><br><a href="docs/preview/swap-mobile.png"><img src="docs/preview/swap-mobile-thumb.png" alt="Swap screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td><td width="33%"><sub><strong>Add Token</strong></sub><br><a href="docs/preview/add-token-mobile.png"><img src="docs/preview/add-token-mobile-thumb.png" alt="Add Token screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td></tr></tbody>
<tbody><tr><td width="33%"><sub><strong>Wallets</strong></sub><br><a href="docs/preview/wallets-mobile.png"><img src="docs/preview/wallets-mobile-thumb.png" alt="Wallets screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td><td width="33%"><sub><strong>Security</strong></sub><br><a href="docs/preview/security-mobile.png"><img src="docs/preview/security-mobile-thumb.png" alt="Security screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td><td width="33%"><sub><strong>Activity</strong></sub><br><a href="docs/preview/activity-mobile.png"><img src="docs/preview/activity-mobile-thumb.png" alt="Activity screen of the Chameleonkit example web wallet on mobile" width="100%"></a></td></tr></tbody>
</table>

### Android app

<table>
<tbody><tr><td width="33%"><sub><strong>Home</strong></sub><br><a href="docs/preview/android-home.png"><img src="docs/preview/android-home-thumb.png" alt="Home screen inside the Chameleonkit Android wallet app" width="100%"></a></td><td width="33%"><sub><strong>Receive</strong></sub><br><a href="docs/preview/android-receive.png"><img src="docs/preview/android-receive-thumb.png" alt="Receive QR screen inside the Chameleonkit Android wallet app" width="100%"></a></td><td width="33%"><sub><strong>Send</strong></sub><br><a href="docs/preview/android-send.png"><img src="docs/preview/android-send-thumb.png" alt="Send screen inside the Chameleonkit Android wallet app" width="100%"></a></td></tr></tbody>
<tbody><tr><td width="33%"><sub><strong>Swap</strong></sub><br><a href="docs/preview/android-swap.png"><img src="docs/preview/android-swap-thumb.png" alt="Swap screen with a live quote inside the Chameleonkit Android wallet app" width="100%"></a></td><td width="33%"><sub><strong>Activity</strong></sub><br><a href="docs/preview/android-activity.png"><img src="docs/preview/android-activity-thumb.png" alt="Activity history inside the Chameleonkit Android wallet app" width="100%"></a></td><td width="33%"><sub><strong>Settings</strong></sub><br><a href="docs/preview/android-settings.png"><img src="docs/preview/android-settings-thumb.png" alt="Settings screen inside the Chameleonkit Android wallet app" width="100%"></a></td></tr></tbody>
</table>

## Contributing and licence

Read [CONTRIBUTING.md](CONTRIBUTING.md) and report bugs in [Issues](https://github.com/Pr3eve6ti2o/ChameleonSI/issues).

MIT, see [LICENSE](LICENSE). Licence completeness caveat: the Android dependency audit (`apps/android/DEPENDENCY-LICENCES.md`) maps the 40 declared dependencies; it is not a transitive-closure or bundled-asset audit, so do not read it as proof every shipped byte is licence-mapped. The `captcha/` folder holds third-party code under GPL-3.0 and AGPL-3.0 and field guides under CC0 1.0; the MIT licence does not cover that folder. See [third-party notices](THIRD-PARTY-NOTICES), [captcha credits](captcha/README.md) and [credits](docs/CREDITS.md). The wallet engine is [Trust Wallet Core](https://github.com/trustwallet/wallet-core).
