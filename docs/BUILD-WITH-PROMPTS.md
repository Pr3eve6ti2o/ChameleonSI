# Build with prompts — the ordered sequence

> **Android:** `apps/android` is the full Chameleonkit Android wallet. State: [apps/android/README.md](../apps/android/README.md); map: [apps/android/CODEBASE-GUIDE.md](../apps/android/CODEBASE-GUIDE.md).

The copy-paste prompt sequence for the web and Android wallets, in order, with per-step inputs, expected outputs and gates; the Android first decisions; and the complete republish procedure. Before choosing any provider or key, check [FREE-PAID-GUIDE.md](FREE-PAID-GUIDE.md) — the free and paid paths side by side for every chain and service.

This is the few-prompts path. The guide's reference depth lives in [CREATE-THIS-SPEC.md](CREATE-THIS-SPEC.md) (the canonical spec, §0–§33); this document is the order to use it in. Nothing here replaces the spec — each prompt names the spec sections that govern it, and a prompt result that contradicts the spec is wrong even if it passes its tests.

## The single entry route

Every entry document routes the same way. If you find one that does not, that document is stale — fix it, do not follow it.

1. **To build:** start here, then run the prompt sequence for your platform below.
2. **For the rules:** [AGENTS.md](../AGENTS.md) (repo rules and honesty state), then [CREATE-THIS-SPEC.md](CREATE-THIS-SPEC.md) for the capability in front of you, then [WALLET-BUILD-SKILL.md](WALLET-BUILD-SKILL.md) for the owner's display, behaviour and publishing rules.
3. **To route a request to a profile:** [WALLET_BUILDER.md](../WALLET_BUILDER.md).
4. **For free versus paid providers and keys:** [FREE-PAID-GUIDE.md](FREE-PAID-GUIDE.md), before wiring any provider.
5. **For the map of everything:** [index.md](index.md), the single documentation index. README.md is the front door for humans; [llms.txt](../apps/web/public/llms.txt) is the generated agent-readable map and points back here.

Detail just-in-time, never the whole corpus up front: read the spec section a prompt names, build that step, pass its gate, then move on.

## Ground rules for every prompt

- State the request in one plain sentence first (product, platform, chains, operations, network). Missing facts stay OPEN; never guess them into existence.
- Disposable test credentials only. No real crypto moves in development except on the owner's separate authorisation. Read-only mainnet tests.
- Building or enabling any broadcast path (Send, swap execution) needs the owner's explicit approval first (AGENTS.md §4). Without it, stop at offline signing and record broadcast as OPEN. Verification never broadcasts.
- A missing fact is OPEN, not a number. Never invent a balance, price, fee, total or capability.
- Verify in a live preview at 390, 412 and 1280 px. A desktop pass is never proof for mobile. Code presence and tests are never evidence on their own.
- Every capability claim ends in one of three states — unknown, checked-none, known with a dated reference (spec §33.2, evidence discipline).

## What the builder composes, and what it copies

Stated plainly, because the distinction decides what a request can change. The generator (`scripts/build-wallet.mjs`, `scripts/generate-project.mjs`) does not assemble a wallet feature by feature from a configuration matrix. It routes your request to one of the twelve validated profiles in `registry/profiles.json` and copies that profile's starter — for the web wallet, a copy of the finished example wallet; the four web template profiles narrow that copy with a build-time `template.json` (chain set plus switched-off features). Wording and named chains in the request therefore select the profile and template; they do not by themselves compose a new wallet.

Composition happens after the scaffold, in the prompt sequence below, and it is real work with a gate per axis — not a flag flip. The axes an agent can compose beyond the profile are:

- **Platform and shape:** web or Android; full wallet, watch-only, merchant-receive, minimal or portfolio template as the starting shape.
- **Presentation:** your supplied template, screenshot or brief mapped onto the wallet's screens (presentation only — derivation, vault and signing invariants do not move), plus your branding and copy.
- **Chain set:** which of the 95 listed chains are enabled by default, which stay in the expanded set, and custom networks on Android. Listing a chain never implies an operation works on it; the capability map governs.
- **Features:** send, swap, payment pages, NFTs, Buy shell, price alerts and the optional features in [OPTIONAL-FEATURES.md](OPTIONAL-FEATURES.md), each built or left out on its own prompt and gate.
- **Providers and keys:** keyless public endpoints by default, or your own provider keys and endpoints per [FREE-PAID-GUIDE.md](FREE-PAID-GUIDE.md); secret keys never go in a static bundle.
- **Hosting and publishing:** static hosting of your choice, your domain, your republish route.

What composition cannot change: the fixed derivation paths, the vault and key-storage policy, the adapter boundary (adapters never receive secrets), and the honesty rules in the ground rules above. A request that needs one of those changed is not a composition choice; it is a different wallet, and the agent must say so instead of silently forking the invariants. Equally, a composed feature is only as proven as its gate: a feature copied from the example wallet is verified by re-running its gate in your copy, not by its presence in the copy.

## Web wallet sequence

Run the prompts in order. Each prompt is copy-paste; replace the bracketed inputs. Do not start a prompt until the previous gate is green. The web scaffold is a copy of the finished example wallet: for W2–W5h, first verify each requirement against the generated code and its gate, change code only where it fails, and report what was already present.

### Prompt W1 — Route and scaffold

- **Input:** your one-sentence request; a clean checkout; Node 22.
- **Prompt:** "Read AGENTS.md, docs/BUILD-WITH-PROMPTS.md and WALLET_BUILDER.md. Route this request to a validated profile: [request]. Generate the project with `node scripts/generate-project.mjs <profile-id>` (output `generated/<profile-id>`), or run the whole classify-generate-verify flow with `node scripts/build-wallet.mjs "<request>"`. A profile is validated only if it exists in `registry/profiles.json` and its generated tree passes its own verification (`node verify.mjs` in the generated directory for CLI profiles; setup, build and test inside the generated copy for web and Android) — a profile name with no registry entry, or a tree that does not verify, is OPEN, not validated. Inspect the generated tree before changing anything, and report the profile, its validation status, and every OPEN fact. Do not invent a profile or a capability."
- **Expected output:** a generated project at `generated/<profile-id>`, the profile name and validation status, and an OPEN list.
- **Gate:** the generated tree exists and its own verification runs green; OPEN facts are named, not filled.

### Prompt W2 — Engine and chains

- **Input:** the generated project; spec §2, §2.1, §3; the export files `registry/chains.json` and `registry/tokens.json`.
- **Prompt:** "Wire the pinned engine exactly as spec §3 states (@trustwallet/wallet-core web 4.11.2, exact pin, WASM hash verified, copy-wasm as an explicit build step; the tools tree also pins 4.11.2 and the Android AAR is 4.8.4 — a recorded split, DECISIONS §182, never silently unified). Load chain data from the registry export at `registry/chains.json` + `registry/tokens.json` (95 chains, 191 RPCs, 56 testnets, 23 tokens) — never hand-write chain data. Derivation paths are fixed by spec §2.1; do not invent alternates. A chain supports an operation only if availableFor returns it."
- **Expected output:** derivation fixtures passing, chain registry loaded, capability answers coming from `availableFor`.
- **Gate:** derivation tests green; the Cardano passphrase caveat test (spec §2.5) passes; no chain data typed by hand. Upstream status, checked 2026-12-29: the Trust Wallet Core repository was archived (read-only) on 2026-12-21, after the 4.11.2 release on 2026-12-14, so no further upstream releases or fixes are expected from that repository. The pinned 4.11.2 web/tools packages and the 4.8.4 Android AAR keep working as pinned, with their hashes verified as above. Whether to keep the pinned engine, fork it, or replace it is an OPEN owner decision — record it as OPEN, do not choose silently, and treat the derivation/signing parity vectors as the acceptance gate for any replacement. Passphrase derivation is NFKD-normalised at every site (addresses, payment API key, payment-link signing): a composed-form and a decomposed-form passphrase derive identical addresses and identical seed-derived keys, pinned by test. Keep the migration warning for wallets created before normalisation, and prove the same composed passphrase derives the same addresses on web and Android. Import detects non-BIP-39 schemes (TON native, Electrum, Cardano Icarus/Ledger, Monero) and shows the candidates for the user to choose; it never silently picks one. Solana import offers both derivation paths (the Chameleonkit path and the Phantom-style path), scans both, and shows which one matched.

### Prompt W3 — Vault and unlock

- **Input:** spec §4; `docs/SECURITY.md`.
- **Prompt:** "Build the encrypted local vault to spec §4: vault key in memory only while open, no derived key ever written to storage, password-only unlock (the password is optional at create and import; 8 characters minimum when set), legacy stored keys deleted on boot. Locked state hides derived addresses and clears balances and history; watch-only stays visible. The BIP-39 passphrase is NFKD-normalised at the session boundary and at every derivation site, with a short composed-form note on create, import and lock; on Android the extra word is normalised before storage, a legacy composed-form stored word is detected and warned about at unlock, and it is rewritten to NFKD only with explicit consent. Auto-lock is an optional setting, off by default, and it binds a password vault only: with a password set, the switch and duration work; with no password, the control is disabled with its explanation, because there is nothing to lock."
- **Expected output:** create, import, lock and unlock flows; nothing secret in storage.
- **Gate:** lock, reload, and prove no address or balance renders before unlock; storage contains no key material. Revealing the recovery phrase asks for the password again (a plain confirm step on a passwordless vault). The derived API key is deterministic per phrase: wiping and re-importing the same phrase revives the same generation-0 key, so the Security screen states that plainly and regeneration is the rotation path.

### Prompt W4 — Balances, prices and honest loading

**Display rule (owner, 2026-12-27).** Totals and coverage use **Details / — / No price / Loading…**: a loaded total stands on its own, a funded holding without a price reads **No price**, a figure with nothing to show reads **—**, and while data loads the line reads **Loading…**. Chain names and counts live behind **Details**. NFT coverage reads **Checked n chains**, with the other chain names behind Details. NFT artwork loads from https hosts (`img-src 'self' data: https:`), with a placeholder tile when artwork is absent. Safety warnings and failed-payment states keep their explicit wording and next step.

- **Input:** spec §7; `docs/wallet-build-skill/prices-loading.md`.
- **Prompt:** "Wire balances and prices with fallback legs per spec §7, under the loading rules: never a false $0.00, the homepage and Assets show the loaded total on its own, with chain names and counts behind Details (owner order 2026-12-27), stamps advance only on fresh data, last-good values hold across a poll, a rate-limited provider cools down instead of being hammered, the chart holds its last good series labelled stale, the hero shows Loading… while data loads, — when a figure has nothing to show, No price for a funded holding without a price, plus a fiat-weighted day change from fresh quotes only, and failure banners stay off an empty vault. Price-feed CEX streaming is default-on (VITE_PRICE_FEED_STREAM unset = cex, explicit off disables, pool legs opt-in, no memecoin leg) behind REST polling, which stays the settled truth."
- **Expected output:** Home and Assets rendering real data with honest loading states.
- **Gate:** the price-loading tests pass, and a funded watched wallet never paints a settled $0.00 at 390, 412 or 1280.

### Prompt W5 — Receive, Send and signing legibility

- **Input:** spec §5, §8, §14, §15.8; benchmarks in `docs/TESTING.md`.
- **Prompt:** "Build Receive (network-first picker, one plain high-contrast QR card, decode-verified QR, Copy and Share only; share-card templates live only in the PNG exporter) and Send (offline signing on the 69 signing chains, broadcast only on the user's explicit Send tap, EVM broadcast live, non-EVM unavailable, stated plainly). Every signing screen shows amount, recipient, chain, fees and a plain-language outcome, warns on revert and nondeterministic outcomes, and never requests an unlimited approval by default."
- **Expected output:** Receive and Send flows; signing screens that pass the benchmark set.
- **Gate:** all ten clear-signing benchmarks in `docs/TESTING.md` render legibly at 390, 412 and 1280 against the benchmark fixtures named there (a plain ERC-20 transfer through a nested multisend and a nondeterministic outcome; screenshot each at the three widths, dated — a benchmark with no fixture is OPEN, not passed); QR codes decode-verify; Send Review is disabled with its reason on a known-invalid amount or recipient; no broadcast without the explicit tap. Fee and signing build rules: cap every fee figure a network source reports (gas price, UTXO rate) and re-review on a material fee rise; plan Bitcoin at the tier the user picked and verify every prevout (previous transaction id, output value and address) plus a hard fee ceiling before signing; refuse EIP-7702 type-4 transactions and authorisation lists, and surface a delegated account (0xef0100 code) at review; typed-data signing requires a domain chain id matching the connected network, names the verifying contract (canonical Permit2 for Permit2 grants), flags unlimited and long-lived permits, and marks any truncated field as truncated; message signing is domain-separated per chain, and a raw-digest signer is reachable only from reviewed transaction intents inside the wallet.

### Prompt W5b — Swap, with checking-only quotes

- **Input:** spec §12A, §15.8; the provider set the spec names.
- **Prompt:** "Build Swap as one compact page fitting one screen (From, To, recipient, visual route, one primary button, no filler; every chain picker one combined alphabetical list with search — no family tabs/sections anywhere) on the spec's provider routes, exact-amount approvals by default, never unlimited. A quote fetches and displays even at $0 balance, labelled checking only — you cannot swap it yet — while every execution gate stays shut without funds. The review screen names provider, route, fee and recipient; any pre-inclusion data sharing is disclosed beside the fees with its recipient named (spec §33.1 rung 2.15 stays FAIL until that disclosure exists). One amount grammar everywhere, typed or pasted: decimal comma with 1–2 fractional digits = decimal point, three digits after a comma = thousands grouping, local-script digits fold to ASCII; user labels are display-cleaned so an invisible or bidi-reordered name cannot save. All copies use one helper with a legacy fallback where async clipboard is denied; a sensitive copy (phrase, API key, settlement secret) self-clears after a minute via the same fallback, and any later copy — button or selection — supersedes that clear. Durations rule by deadline, not bare timers: an armed two-tap confirm disarms after 8s even if hidden/asleep, the sensitive clear runs at once on return after its minute, a link expired while away reads expired immediately, and the return-to-merchant countdown counts visible seconds. Leaving ends a reveal: tab/app switch or alt-tab hides a revealed phrase, API key or shown password at once, re-revealing asking exactly what it asked before."
- **Expected output:** quote, review and execution flows; a $0 wallet can read a quote and cannot execute one.
- **Gate:** live quote at 1280 and auto-quote at 390 / 412 on a $0 vault, checking-only note visible; no unlimited approval requested on any path. Signing safety is part of the build: bind the provider response to the requested chains, tokens, amount and recipient; require the approval spender to be named and pinned for token sources; refuse calldata carrying approve/transfer/approval-for-all/Permit2 selectors at any nesting level and require both the source amount and the minimum-received words in the calldata head; simulate the exact approval and swap transactions before signing and refuse on revert or an unavailable simulation; cap the gas price and re-review when the fresh maximum fee rises materially over the reviewed maximum; show the current allowance amount at review, and a covered allowance executes without a fresh approval. Refuel deposits simulate before signing and cap their gas price like swaps. TON orders decode every message payload before signing (jetton amount bound on the sum across messages, every target bound, expiry capped at one hour) and the STON.fi path stays an opt-in gated path until its decode coverage is complete. Solana provider transactions decode every instruction before signing: fee payer is the account, authority-changing instructions refuse, outflows stay within the reviewed quote, the prioritisation fee is capped, and the transaction simulates cleanly first.

### Prompt W5c — Activity, Track and the build log

- **Input:** spec §15.8, §33.4 items 8 and 16.
- **Prompt:** "Build Activity (transactions only) and Track: counted progress while history loads, a short hash on every tracked row, a footer naming the data source (public indexers), and an address field that wraps instead of clipping a long address. The build log is a separate destination labelled What's new — never Activity."
- **Expected output:** history and tracking screens; no naming collision.
- **Gate:** a long address is fully visible at 390 / 412 / 1280 with no clipping and no document overflow; rows show short hashes.

### Prompt W5d — Networks combined list and Wallets disclosure

- **Input:** spec §15.8, §33.4 items 5, 7 and 14.
- **Prompt:** "Networks and Wallets follow the disclosure rule: long lists fold behind a counted disclosure, never silently. Networks is one combined list of all 95 chains (owner order 2026-12-15: no family sections or tabs, no More chains fold) with search, a shown count, bulk Turn shown on/off two-tap armed (a double-tap gesture never confirms an armed action; the confirming tap is a deliberate separate tap, and at least one chain always stays on — bulk off covering every enabled chain keeps one on and says which), with copy that off chains are hidden not deleted, and Devnet below the list, and bulk actions (Switch all to backup, Reset all to defaults) two-tap armed with Cancel. Wallets keeps addresses and public keys behind an Advanced disclosure. Assets search is quiet (placeholder Search, aria-label Search your assets, held only) and Balance coverage sits behind Details with silent background retries; no Partial, Unavailable, Not checked or Retry text on visual surfaces."
- **Expected output:** both screens usable one-handed; Networks shows every chain in one searchable list.
- **Gate:** at 1280 / 390 / 412 Networks has one chain list and no family radios; search and bulk toggles act on the shown chains; one stray tap on a destructive bulk action changes nothing.

### Prompt W5e — Buy and price alerts

- **Input:** spec §15.8, §33.3 Buy setup row, §33.4 items 1 and 11.
- **Prompt:** "Build Buy on its own /buy route (old /receive?buy=1 links redirect there; tile and nav entry hidden while unconfigured): until a provider is onboarded with keys, Buy is one plain panel saying it is not set up, with a Receive-instead route — no provider picker, no API-key or onboarding internals, no legal exclusions shown to an end user. Once a provider is configured, /buy lists all seven providers with readiness chips (Ready / Paste address / Not set up / Needs a backend), the destination follows the selected chain, a secret MoonPay key reads as not-configured and is never echoed, and pop-ups open blank then navigate so a blocked pop-up is reported blocked. Build price alerts with their limitation in one line (foreground-only, no push without a server) and the threshold placeholder prefilled near the current price."
- **Expected output:** a Buy panel that promises nothing it cannot do; alerts that state their limit once.
- **Gate:** no provider name, key status or onboarding state renders while unconfigured, at three widths; the alerts limitation is one line.

### Prompt W5f — Payment pages: create and payer

- **Input:** spec §32; `WALLET_BUILDER.md` payment-pages section.
- **Prompt:** "Build payment-page creation and the payer page to spec §32: one derived API key per phrase, masked display, regeneration replaces the key (no server checks it, and links already shared keep working), and the payer page opening with live conversions across the payment chains (converted at the live public feed rate, rounded down, disclosed beside the priced total, locking once a payment is detected). Build in the payment trust rules in WALLET_BUILDER.md: signed links with identity pins and a forget-key recovery, one transfer completing one invoice (creation-time check, consumed-hash record), required confirmation verdicts binding recipient/received amount/token, late payments staying on the page, fresh addresses from one creating device, and strict BIP-21/Solana Pay/EIP-681/TON URI parsing that carries reference/memo/label/message and flags a chain-ambiguous EIP-681 URI for payer confirmation. Detection on balance-watch paths is a balance delta, weaker than a confirmed transaction — never describe it as confirmation and never mark it complete; the page shows Detected — verify on-chain and the merchant verifies before fulfilling. New payment links are Ed25519-signed (the signature proves link integrity and key consistency, not merchant identity; a tampered signed link hard-stops) and signed links do not expire. Legacy unsigned links expire 30 minutes after issue and when the payer navigates back. Pay-create discoverability is a recorded decision: build what the spec states and record the rest as OPEN."
- **Expected output:** create flow end to end and a payer page that converts live.
- **Gate:** generation completes end to end at 390 / 412 / 1280; the payer page opens with conversions; after regeneration the Security screen shows the new key and the old one is gone.
- **Optional auto-sweep:** merchants who want EVM and Tron collections consolidated (auto-sweep is EVM and Tron only) may add the module in [AUTO-SWEEP.md](AUTO-SWEEP.md) — CREATE2 forwarder per invoice, immutable collection destination, gas-only relayer (`tools/autosweep-relayer/`, zero dependencies; VPS stored mode with automatic polling, or stateless on Vercel's free tier — no cron sweep in stateless mode, non-commercial use, no persistent disk), no seed on any server, six EVM testnets plus Tron Nile, contracts unaudited. Wallet Settings for it are record-only: saved settings do not themselves sweep, the relayer server is configured separately. The default fresh-address flow above stays unchanged and needs no server.
- **Coming soon — x402 (guide only):** optional API/agent payments are documented in [X402.md](X402.md) with the usable files/packages and Free/Paid costs. It is not part of the required prompt sequence and has no web-wallet surface; building it needs a merchant server, a facilitator and a gas-only key (free testnet route; production hosting and settlement gas are paid).
- **Optional features (guide only):** 17 further optional features (TRON permission warning, backup drill, address-poisoning warning, exact one-time approvals and more) are documented in [OPTIONAL-FEATURES.md](OPTIONAL-FEATURES.md) with cost/needs and a safety gate each. None is in the web wallet or the required sequence; build one only on the owner's word, branch-only with previews.

### Prompt W5g — Creation, Security/API, home/nav and NFTs

- **Input:** spec §4, §15.7, §15.8, §32; `docs/DESIGN-SYSTEM.md` shipped patterns.
- **Prompt:** "Build creation as one calm stepper (Password, Recovery phrase, Confirm, Done) with the passphrase behind Advanced, the phrase hidden until revealed and continuing gated until seen once; Welcome is one headline with equal Create and Import actions. Import is a segmented Phrase / Private key / Watch-only control. Private-key import is enabled (EVM only): one key is sealed under a password, with warnings and an acknowledgement before it is accepted, and sending from an imported key is wired (native + ERC-20, EVM only, offline signing, full review; Sepolia-only in devnet mode; proven on Sepolia 2026-12-13). An imported key is a single EVM account — it does not restore the phrase-derived wallet or its other chains. Security: grouped sections (Locking, Password, Recovery, API key, Danger zone, General), status chips, collapsed password forms, type-DELETE-to-confirm; API key one masked card, Verify/xpub under Advanced, regenerate consequence stated once in the confirm dialog. Home has exactly four actions (Send, Receive, Swap, Buy while usable else Track), Tokens/NFTs/Activity as one segmented control, search and persisted hide-small-balances (known fiat under $1 only); mobile nav is Home, Assets, Receive, Send, More, and the More sheet is a modal dialog with focus trap and return, and browser Back closes any modal overlay (More sheet, dialogs, wallet switcher, swap token picker) instead of leaving the page underneath it. Networks mounts its 95 switches only when opened, on-switches are green, and Wallets shows one empty state with Create and Import once each. NFTs: real holdings on 40 wired chains (15 EVM via Ankr, 19 EVM keyless via Blockscout, TON via TonAPI, and Tezos, Hedera, XRP Ledger, Aptos and NEAR keyless), checked 38–39 live (the count drops when a source does not answer), one quiet Checked n chains line, the other chain names behind Details, and a clearly labelled Preview grid through the same components when none are found — never counted, no floor prices, artwork from https hosts (`img-src 'self' data: https:`). Tapping an NFT opens a detail dialog beside the grid (artwork left, details right; sheet on mobile): traits, owner, truncated contract/token with copy, empty activity stated as such, Previous/Next, Escape close, focus return; display items get no outbound links or invented floor/sale figures."
- **Expected output:** the five surfaces above, each with one h1, shared primitives and empty states that state what is missing.
- **Gate:** screenshot each at 390, 412 and 1280 in empty, locked, watch-only and loaded states; word counts roughly half the pre-remake screens; no display item appears in totals, search or activity, and every display card reads “You do not hold this NFT”. NFT coverage: 40 wired, checked 38–39 live (39 on 2026-12-15), one quiet "Checked 38–39 chains" line, other names only behind Details; the API key has no expiry; Portfolio details sits in the balance-card corner; clickable text looks clickable; broken images resolve to a placeholder tile.

### Prompt W5h — Accessibility, performance and E2E

- **Input:** spec §15.8; `docs/TESTING.md`.
- **Prompt:** "Hold the accessibility floor: 44 px minimum targets, 14 px minimum meaning text (12 px only for badges, timestamps and column labels), visible focus, modal dialogs that trap and return focus, segmented controls with arrow and Home/End keys, per-route document titles, scroll-to-top on forward navigation, live regions mounted before their first message, and disabled reasons in aria-labels, never title-only. Hold the performance floor: latin-subset fonts, lazy routes and images, hidden-tab polling guards, and no list virtualisation without a measured need. Keep the mocked E2E suite green and extend its manifest for every new surface; a stale selector is a defect in the suite, repaired in the same batch as the UI change."
- **Expected output:** an a11y/perf pass with counted before/after figures and a green mocked E2E run.
- **Gate:** contrast pairs computed and AA, font files and precache counted, mocked E2E passed count recorded (`npm run build:e2e && npm run test:e2e` in apps/web); live-network E2E stays opt-in.

### Prompt W6 — Quality rules and ladder self-assessment

- **Input:** spec §15.8, §33.1, §33.2; `docs/TESTING.md`.
- **Prompt:** "Check the wallet against spec §15.8 and the §33.2 hard rules, then self-assess every §33.1 rung as PASS, PARTIAL, FAIL, EXEMPT or UNRATED with dated evidence, worst across web and Android. Run the traffic audit, lying-provider and walk-away tests from docs/TESTING.md. Report what is proven, what is pending and what is UNRATED — never guess a status."
- **Expected output:** a dated rung table and the three test results.
- **Gate:** no rung claimed PASS without its acceptance test; UNRATED items name the verification owed. The three tests run as `docs/TESTING.md` states them: the traffic audit annotates what every outbound request carries (address, IP, amounts) from a recorded session; the lying-provider test points the wallet at a provider that returns wrong chain data and records whether the wallet displays the false value, warns, or refuses; the walk-away test configures only the user's own endpoints before the first sensitive request and proves basic operations work through them alone (run the send step only on devnet or testnet; otherwise record it NOT-RUN). A test named without its run is NOT-RUN, never a pass.

### Prompt W7 — Ship

- **Input:** a merged fix on main; the republish procedure below.
- **Prompt:** "Republish the live site after the merged fix, following the republish procedure in docs/BUILD-WITH-PROMPTS.md exactly: keys baked and verified by count, rsync form as recorded, 404.html copied, live bundle verified and the superseded bundle returning 404. Docs-only merges need no republish."
- **Expected output:** the live site serving the new bundle, verified first-hand.
- **Gate:** live root 200 on the new bundle at 390, 412 and 1280; old bundle 404; keys present in the bundle by count, never printed.

## Android wallet sequence

The Android wallet already exists in this repo: `apps/android` is the
full Chameleonkit Android wallet merged 2026-12-24 (`com.chameleonsi.wallet`, Chameleonkit
wallet, 0.10.88/versionCode 110, native Kotlin/Compose, self-custodial
create/import/restore, vault, send, swap, history, prices, NFTs,
approvals, watch-only; no backend, no embedded API keys; public endpoints only, with two named exceptions: OpenSea reads use a per-device minted instant key (minted on the device, not embedded), and one Alchemy public endpoint (World Chain) is used keylessly). A fresh agent
does not scaffold it from a starter: read the canonical skill
`.agents/skills/perfect-android-wallet/SKILL.md`, then
`apps/android/README.md` (state/stack/build) and
`apps/android/CODEBASE-GUIDE.md` (full map), and build the tree that
is here. Android counts are its own — 29 EVM built-ins plus custom
networks, the non-EVM set in `apps/android/README.md`, 377 main
Kotlin, 4,217 unit `@Test`, 1,376 androidTest `@Test`, 50 files in `ui/screens/` —
never the web registry's 95 chains.

### Prompt A1 — Read the canonical skill and state

- **Input:** `.agents/skills/perfect-android-wallet/SKILL.md`; `apps/android/README.md`; `apps/android/AGENTS.md`.
- **Prompt:** "Read the canonical Android skill and apps/android/README.md. State the app identity, stack, chain counts, limits and gates exactly as recorded there, including the Light/Dark/Night themes and the certificate pins enforced for mainnet.base.org and arb1.arbitrum.io. Record anything not recorded as OPEN; do not borrow web counts or starter-era claims."
- **Expected output:** a state summary with limits named (ZEC receive-only, BTC broadcast unproven, androidTest NOT-RUN for the merge, no funded mainnet proof claimed).
- **Gate:** no starter-era claim (watch-only, no on-device creation, SDK 35, 381 tests) is repeated as current.

### Prompt A2 — Generate or build

- **Input:** Node 22 for repo scripts; JDK 17 and Android SDK platform 36 + build-tools 36.0.0. Set `ANDROID_HOME` to the SDK root before any Gradle run — without it the build fails with "SDK location not found".
- **Prompt:** "Build the Android wallet from apps/android (or generate a copy with node scripts/generate-project.mjs android-wallet; the one-prompt planner accepts Android create since the 2026-12-24 merge). Set ANDROID_HOME before Gradle. Build with: cd apps/android && ./gradlew :app:assembleDebug."
- **Expected output:** debug APKs (arm64 split + universal) signed with the local machine's standard AGP debug key (no in-tree keystore; test-only).
- **Gate:** `./gradlew :app:assembleDebug` succeeds; release signing stays owner-held.

### Prompt A3 — Chain data honesty

- **Input:** `apps/android/README.md`; `apps/android/app/src/main/java/com/chameleonsi/wallet/chains/Chain.kt` (`BUILT_INS`).
- **Prompt:** "State Android chain counts from the code (29 EVM built-ins plus custom networks; non-EVM set as documented). Never hand-write chain data, never quote the web 95-chain registry for Android, and keep imported upstream chain data under its MIT attribution (in-app Licences, THIRD-PARTY-NOTICES)."
- **Expected output:** counts that match `Chain.BUILT_INS` and the unit tests pinning them.
- **Gate:** a count that disagrees with the code or its pinning test is fixed in the docs, not defended.

### Prompt A4 — Verify

- **Input:** `apps/android/scripts/verify.sh`; CI android job.
- **Prompt:** "Run the full gate: cd apps/android && bash scripts/verify.sh (frozen four, secret scan with self-test, unit 4,217 @Test, lint, assemble, cert attestation). State the unit tally before the run and hit it exactly. Verify the Light/Dark/Night themes and that certificate pins are enforced for mainnet.base.org and arb1.arbitrum.io. Name androidTest (1,358 @Test, needs device/emulator) and funded mainnet proof as NOT-RUN until they run."
- **Expected output:** gate output with counts, plus the NOT-RUN list.
- **Gate:** no delivery without the gate; a unit pass is not device or funded proof.

### Android first decisions (recorded position)

1. **On-device creation.** Decided by the 2026-12-24 merge: the app creates/imports/restores on-device with a vault; the planner accepts Android `create`. The starter-era rejection is retired history.
2. **Mainnet default.** Mainnet is the default (ADR-0003); watch-only is mainnet-only by owner order (2026-11-23). Never thread devnet through watch-only silently.
3. **Wallet-core versions.** Web/tools pin 4.11.2; the Android AAR is 4.8.4 in `apps/android/app/libs/` (SHA-256 pinned, `TWC-AAR.md`). The split is the recorded owner decision (register M-04 gated); no 4.11.x Android AAR is claimed. Rebuilding the AAR is a scheduling decision for the owner. The upstream repository was archived (read-only) on 2026-12-21 after 4.11.2 (checked 2026-12-29); keep/fork/replace stays an OPEN owner decision, with parity vectors as the acceptance gate for any replacement.
4. **Limits.** ZEC receive-only, BTC broadcast unproven, WalletConnect absent, release signing owner-held. Upgrading any limit needs evidence, not a docs edit.

## Republish procedure (complete)

Republish after every merged wallet fix; docs-only merges need no republish. This is the form the landed republish of 2026-12-11 actually used, recorded so an agent can ship from the guide.

1. **Publish gate first:** `node scripts/publish-gate.mjs --sha <main-sha>` must print OK. It refuses red, in-progress, queued, cancelled or missing CI for that exact commit; never publish around it. The `Publish` workflow (`.github/workflows/publish.yml`, `workflow_run` on CI) enforces the same gate structurally. Then fetch; merge to main only from a fresh base. Verify the merge with a fresh `ls-remote`. Delete the branch (local and remote) only after the live verification in step 8 passes — never before it — and verify the branch ref is gone with a fresh `ls-remote`.
2. Node 22 first (put a Node 22 toolchain on `PATH`; the web suite has pre-existing failures on Node 24). Run `npm ci` at the repo root and in `apps/web`.
3. Load the build keys from the payer-keys file held outside the repo. The loader pattern, with no key values ever printed or committed:

   ```sh
   set -a
   . "$HOME/.chameleonkit-payment-keys"   # outside the repo; defines the VITE_ keys
   set +a
   # Confirm each required key is set, by name only — never echo a value:
   # The 23 VITE_ keys listed in apps/web/.env.example (gated flags/keys included in that 23; leave gated ones unset unless ordered). No WalletConnect env var exists.
   # checked by name only. The first three power live data paths and
   # must be set; the rest are provider and price-feed settings whose
   # absence is the unconfigured/default state, recorded, not
   # silently dropped.
   for k in VITE_ANKR_API_KEY VITE_NODEREAL_API_KEY VITE_COINGECKO_DEMO_KEY \
            VITE_RAMP_HOST_API_KEY VITE_MOONPAY_API_KEY VITE_ONRAMPER_API_KEY \
            VITE_BANXA_PARTNER_REF VITE_MERCURYO_WIDGET_ID \
            VITE_COINBASE_ONRAMP_APP_ID VITE_RELAY_PROXY_URL \
            VITE_PRICE_FEED_STREAM VITE_PRICE_FEED_PUBLIC_RPC \
            VITE_SOLANA_RPC_WS_URL VITE_EVM_RPC_WS_URL \
            VITE_CHAMELEONKIT_D2_HISTORY VITE_ETHERSCAN_API_KEY \
            VITE_SUI_GRAPHQL_ENDPOINT VITE_D2_HISTORY_PROXY \
            VITE_CHAMELEONKIT_SOLANA_NFT VITE_HELIUS_API_KEY \
            VITE_SOLANA_DAS_ENDPOINT VITE_CHAMELEONKIT_PRIVATE_KEY_IMPORT \
            VITE_ENABLE_UNVERIFIED_PATHS; do
     eval "test -n \"\$$k\"" && echo "$k set" || echo "$k MISSING"
   done
   ```

   If the file is missing, or any of `VITE_ANKR_API_KEY` (Base history), `VITE_NODEREAL_API_KEY` (BNB Smart Chain history) or `VITE_COINGECKO_DEMO_KEY` (prices) is missing, stop. A build without them silently drops the keyed history and price paths — that exact failure has happened in this repo (the BSC key once dropped from every republish because the key file stored the name without the `VITE_` prefix the app reads), and a check that names only two keys can drop the Ankr key the same way. The remaining twenty are Buy-provider, Relay-proxy, price-feed and gated-shell/flag settings: missing is their current state (Buy shows its not-set-up panel; price-feed streaming defaults to cex when `VITE_PRICE_FEED_STREAM` is unset, and the public-RPC and WebSocket pool-leg variables stay off), so record which are set and which are missing in the republish report — never print a value. Dropping a price-feed variable in a republish silently changes streaming behaviour, which is why all 23 are checked.
4. Build in `apps/web` with the payer-key guard in strict mode (`CHAMELEONKIT_REQUIRE_PAYER_KEYS=1 npm run build`). The build runs `apps/web/scripts/check-payer-keys.mjs` first: strict mode fails the build when `VITE_ANKR_API_KEY` or `VITE_NODEREAL_API_KEY` is missing, and always reports Buy/Relay and price-feed configuration presence by name only. Keyless development and CI builds leave `CHAMELEONKIT_REQUIRE_PAYER_KEYS` unset and only warn. The explicit copy-wasm step runs inside the same build script.
5. Verify the keys are baked into the bundle by count only: grep the built assets for each key's presence and record the count of files containing it. Never print a key value, in a log, a report or a commit. Keep the value out of command arguments, for example: `grep -rlF -f <(printf '%s\n' "$VITE_ANKR_API_KEY") apps/web/dist | wc -l`.
6. Create the `gh-pages` worktree if it does not exist (`git worktree add <gh-pages-worktree> gh-pages`, fetching first; then run `git -C <gh-pages-worktree> pull --ff-only` so an existing local branch is current), then rsync the built `dist/` into it, in this form:

   ```sh
   rsync -a --delete --exclude=.git --exclude=.nojekyll apps/web/dist/ <gh-pages-worktree>/
   touch <gh-pages-worktree>/.nojekyll
   cp <gh-pages-worktree>/index.html <gh-pages-worktree>/404.html
   ```

   The trailing slash on the source and the `--delete` prune matter: stale bundles must not linger. `.git` and `.nojekyll` in the worktree are preserved by the excludes, and the `touch` creates `.nojekyll` when it is missing: without it at the published root, GitHub Pages runs Jekyll, which drops dot-directories, so `/.well-known/security.txt` returns 404 live although it is in the build (found 2026-12-30). `apps/web/public/.nojekyll` also ships in every build, and the security.txt gate checks it stays there.
7. Note the superseded bundle name from the live root's index.html. Then, in the worktree, run `git add -A` (never a selective add or `commit -a`: new hashed assets would be left out), commit, and push `HEAD:refs/heads/gh-pages`. Verify with a fresh `ls-remote`.
8. Expect CDN lag of about a minute. Extract the new bundle name from the built index.html in the apps/web dist folder (the `assets/index-<hash>.js` it references); the superseded name was noted in step 7. Then verify first-hand: the live root returns 200 serving the new bundle, the superseded bundle returns 404, and the wallet renders with 0 page errors at 390, 412 and 1280. A push is not a publish until the live bundle is seen. Only now delete the merged branch, local and remote, and verify the ref is gone.
9. Rollback: in the worktree, `git revert --no-edit HEAD` and push, which restores the previously published tree; or republish the previous main build through the same steps. Verify as in step 8.

## Builder checks from the 2026-12-26 audit sweep

- **Prompt:** "Read docs/BUILDER-CHECKS-2026-12-26.md and run each
  builder check that touches the part you are building: registry
  endpoints answer balance plus CORS (node scripts/probe-endpoints.mjs),
  named chains and features fail closed in the classifier, signing
  paths and broadcast routes match the docs, and ADR claims match
  the manifest (node scripts/check-doc-manifest.mjs). Report each
  check as run with its evidence, or as a stated scope choice for
  this build."
- **Gate:** probe and doc-manifest scripts exit 0 for the chains and
  docs in scope; classifier probes cover every advertised chain and
  feature.

The recurring checks run on weekly schedules and stay visible as
dated observations: registry endpoints and browser CORS
(`.github/workflows/endpoint-probe.yml`), external documentation
links (`external-links.yml`), the full-history secret scan
(`secret-history.yml`), the pinned security-audit toolchain
(`security-audit.yml`) and CodeQL analysis (`codeql.yml` for the
Android app, `codeql-interpreted.yml` for JavaScript/TypeScript,
Python and the Actions workflows themselves, all build-mode none
for the interpreted languages — GitHub runs only root workflows,
so a workflow nested under `apps/android/.github/` never runs in
this monorepo; that nested copy is for an extracted Android repo). A builder shipping from this guide keeps
those schedules, or records the dated result of running each check
by hand before publishing. RPC trust follows the same shape:
assert the chain id from every provider, take a 2-of-3 quorum for
balances above the stated threshold, and keep the privacy table in
`docs/RPC-TRUST.md` current with the endpoints you ship. The
published site ships its third-party notices and font licences
beside the bundle, byte-identical to the root notices.

## Notes a builder should not have to rediscover

- The signing-isolation worker does not exist yet: key-handling and network code are not runtime-isolated today. Dependency sandboxing is OPTIONAL in spec §33.3; do not claim isolation that is not built.
- `use-hide-zero.ts` is the hide-zero-balances screen module; it is real behaviour (zero rows hidden by the toggle, failed balances collapsed to one count line naming the chains) even though older guide text never named it. Hide-small-balances (known fiat under $1, persisted, shared by Home and Assets) mirrors it; loading, failed and unpriced rows never hide.
- A shape or key literally named `seed` with a template-literal value trips the secret scanner's seed-material pattern. Name art shapes anything else; never weaken the scanner or allowlist around it.
- The EVM watch set is 64 chains and the EVM-transaction set is 65 (the watch set plus Ronin); offline signing covers 69 chains (65 EVM plus BTC, TRX, TON, SOL). Older text saying both sets are 65 is corrected — 64 watch is the true figure, pinned by tests.
- Hosting and scope decisions (2026-12-26): GitHub Pages hosting
  is accepted with no server required; no browser extension is
  being built; the recovery phrase is the backup and the
  new-device restore path. A merchant
  publishes the payment-link signing identity (kid) through a
  channel the merchant controls. The link-expiry rule is
  reconciled in one recorded rule: signed payment links never
  expire, and legacy unsigned links expire 30 minutes after
  issue and when the payer navigates back
  (docs/AUDIT-SHOULD-DO-2026-12-26.md).
- Payment detection on balance-watch paths (SPL, Jetton, TRC-20) is a balance delta, weaker than a confirmed transaction (spec §32.5 item 3). Never describe it as transaction confirmation and never mark it complete: the payer page stays at Detected — verify on-chain, with no Paid state and no return redirect.
- Four builder checks, verified first-hand 2026-12-29. (1) HKDF `info` and `salt` are bytes, never strings: Web Crypto requires a `BufferSource` and a string `info` throws, so encode first (`new TextEncoder().encode(...)`); the example wallet does this in `apps/web/src/wallet/api-key.ts` (`utf8ToBytes` before `hkdf(...)`). (2) The Android Keystore method is `KeyInfo.isInsideSecureHardware()` — that spelling, verified in code and guide; it is deprecated from API 31 in favour of `getSecurityLevel()`, so use the security level where available and the boolean only below API 31. (3) An `.npmrc` release-age exclusion written after `#` is a comment and is silently ignored: put `min-release-age-exclude[]=<package>` on its own line (npm 11.17+; older npm ignores the key entirely). No `.npmrc` in this repo sets `min-release-age` or an exclusion today — they set only `engine-strict` and `ignore-scripts`. (4) 21,000 gas is the plain native-transfer limit for an externally owned recipient with no calldata — a rule for that one shape, not a general send limit: token and contract calls, contract recipients and L2 data components all differ (a plain Arbitrum transfer already estimates above 21,000). Estimate per transaction (`eth_estimateGas` plus margin) and keep 21,000 only as the labelled fallback for a plain native transfer to an externally owned account, as the web and Android send paths do.

- Hardware-wallet SDKs, checked 2026-12-29: LedgerJS (`@ledgerhq/hw-transport-*`, `@ledgerhq/hw-app-*`) is deprecated since September 2026 and no longer works with the Ethereum app for EIP-712 signing. A Ledger integration built today uses the Device Management Kit (`@ledgerhq/device-management-kit` plus transport/signer kits); its methods return `{ observable, cancel }`, not promises. No Ledger code is wired in the example wallets today.

## Web wallet completeness checklist

Build these alongside the main destinations: address book, asset detail with price chart, transaction detail, recovery profiles, lookalike-address warning, recent-chain shortcuts, and the service worker/PWA manifest. Keep the warm visual layer consistent: soft cards, pill controls, amount-first Send/Swap forms, one primary action, and no extra explanatory text.

Implementation modules to include: NFT display/source/image handling (TON, Ankr, Blockscout and extra sources, HTTPS artwork, ordered IPFS gateway fallback, progressive rendering), swap calldata and LI.FI diamond checks, issued-address registry, Solana derivation/import scan, TON BoC parsing, provenance/balance/broadcast/BTC-prevout/fresh-address checks, lock signal, storage persistence, and hooks for hide-balance/small, wake-lock, armed-action disarm and hide-on-leave.

Interaction details: Swap token chips wrap, the chain list scrolls inside a bounded region, Send shows no From-address or balance-error line, Receive shows QR/Copy/Share without an Advanced section, Settings keeps Recovery phrase as its own row, and token detail icons sit without a coloured tile. Balance failures retry silently behind the scenes.
