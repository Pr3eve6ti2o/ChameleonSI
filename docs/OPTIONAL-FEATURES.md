# Optional features — guide only

Status: `PROPOSED` / `DOCUMENTED_NOT_TESTED`. These 17 features are documented for builders who choose them. They are **not** in the web wallet, not part of the required prompt sequence in [BUILD-WITH-PROMPTS.md](BUILD-WITH-PROMPTS.md), and adding any of them needs its own preview, gates and owner decision. Costs follow [FREE-PAID-GUIDE.md](FREE-PAID-GUIDE.md): Free means no provider fee (your own hosting/gas may still apply), Paid means a provider, audit or infrastructure cost is expected.

| # | Feature | What it adds | Cost / needs | Safety gate before building |
| --- | --- | --- | --- | --- |
| 1 | TRON permission warning | Warn when a TRON account's permissions let another key act for it | Free; keyless account read | Read-only check; never request permission changes; test on Nile/Shasta first |
| 2 | Backup drill | Guided rehearsal: restore from the recovery phrase on a clean install and compare addresses | Free; procedure and tests exist in the guide | Disposable phrase only in tests; never ask the user to type a real phrase into a web page they did not open themselves |
| 3 | Grouped payer address + exchange-fee note | Payer page groups address characters for checking and notes that exchanges may deduct a withdrawal fee | Free; payer-page copy only | Preview at 390/412/1280 and owner verdict before any payer-page change; grouped display must copy the ungrouped address |
| 4 | Privacy disclosure | Plain statement of what each provider sees (address, IP, amounts) per chain | Free; documentation | Must match the traffic audit; no claim the code does not keep |
| 5 | Web CSV export, search and hide/pin | Export activity to CSV (already on Android), search history, hide or pin assets | Free; local file generation | CSV generated locally, never uploaded; formula-injection escaping for labels |
| 6 | Address-poisoning and confusable warning | Warn when a recipient looks like a known address but differs, or uses confusable characters | Free; local comparison | Warning only, never silent blocking of a valid address; lookalike tests with planted near-matches |
| 7 | Owner-pubkey / signed-address export | Export a signed statement binding an address to the wallet's public key for proof of ownership | Free; offline signing | Sign a fixed, human-readable message with domain separation; never sign arbitrary payloads |
| 8 | Send step labels | Label Send stages (amount, recipient, review, sign) so progress is legible | Free; copy only | No extra buttons or text beyond the labels; 412 preview |
| 9 | Swap same-chain default | Default swap destination chain to the source chain | Free; default only | Cross-chain still one tap away; quote truth unchanged |
| 10 | Android parity checklist | Track which web features Android has, per release, with counted gaps | Free; documentation | Counts re-derived each release, never copied forward |
| 11 | Locale amount formatting | Format amounts and dates for the user's locale while keeping exact values copyable | Free; platform Intl APIs | Parsing must accept both decimal separators safely; exact-value tests |
| 12 | Accessibility pass | Screen-reader labels, focus order, contrast and target-size audit beyond the floor in Prompt W5h | Free; audit time | AA contrast computed, not eyeballed; keyboard-only walkthrough recorded |
| 13 | Desktop two-column payment layout | Wider payer layout on desktop: QR beside details | Free; layout only | Preview-gated: 390/412/1280 images and owner verdict before push; mobile unchanged, no scroll |
| 14 | Max-fee and never-funded-signer agent rules | Caps for agent-initiated payments: maximum fee, and signers that never hold funds | Free; policy in code | Default off/zero; caps enforced before signing, not after broadcast |
| 15 | Entropy-path and nonce tests | Tests that randomness comes from the platform CSPRNG and nonces never repeat | Free; test suite | Failing test first; no custom randomness |
| 16 | Exact one-time approvals | Token approvals for the exact amount, expiring after one use, instead of unlimited | Free; extra approval transaction gas (Paid by user on-chain) | Approval amount equals spend amount; revoke path documented |
| 17 | Local-chain test default | Default developer builds to a local/test chain, mainnet only by explicit switch | Free; configuration | Mainnet-first product direction unchanged; test default is for development builds only |

## Builder prompt

"Add optional feature <number> from docs/OPTIONAL-FEATURES.md to a branch only: read its safety gate first, keep the current UI unchanged unless the feature is the UI change itself, preview at 390/412/1280 for any visual change, run the gates in CONSTRAINTS.md, and report counted evidence. Do not merge or republish without the owner's word."

## Not in this list

Clear signing is already built and is not optional. Owner decisions (iOS, hardware wallets, smart accounts/passkeys, dark theme, branch protection) stay decisions, not features. x402 and auto-sweep have their own guide pages: [X402.md](X402.md), [AUTO-SWEEP.md](AUTO-SWEEP.md).
