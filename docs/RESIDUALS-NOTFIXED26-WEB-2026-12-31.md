# Not-fixed 26 — web lane residuals (2026-12-31)

Branch `fix/notfixed26-web-2026-12-31`, from main `0d912987`.
No visual UI, button or warning changes; no APK shipped; no real
funds. Each ID below states plainly what changed in code, what
remains, and whose decision the remainder is. Nothing here is
claimed fixed beyond the evidence named.

## Fixed in code

- **W-10 — Keyless Etherscan history versus Etherscan terms.**
  Linea history called Etherscan V2 with no key; the keyless tier
  answering is not permission under Etherscan's terms. The EVM
  adapter now refuses the read as `unavailable` (the honest
  not-set-up voice) unless `VITE_ETHERSCAN_API_KEY` is configured,
  and sends it as `apikey=` when present
  (`apps/web/src/wallet/adapters/evm.ts`, tests in `evm.test.ts`
  including a no-key/no-call case). Consequence, stated plainly:
  a build without that key shows balance only for Linea. Supplying
  a key under a licence that permits this use is the owner's.
  Gnosis history (gnosisscan.io keyless) is the same class and is
  NOT changed here — it needs the same owner call.
- **A-CL9 — Testnet endpoints failing (ApeChain, Theta, World
  Chain, Ronin).** Probed live 2026-12-31 (`eth_chainId` +
  `eth_getBalance` + CORS): Ronin Saigon, Theta testnet and World
  Chain Sepolia answer correctly. ApeChain Curtis (33111) was
  retired 2026-12-21 and its Caldera RPC no longer answers; the
  devnet entry now points at its replacement, ApeChain Blue
  (3313939, `https://rpcblue.apechain.com`, explorer
  `blue.apescan.io`), probed live the same day: chain id
  `0x329113`, balance answers, CORS `*`. CSP `connect-src`,
  `registry/chains.json` and the spec list were updated with it.
  World Chain Sepolia's thirdweb RPC rate-limited keyless balance
  reads at probe time; its dRPC endpoint does not serve
  `eth_getBalance`. That leg stays as-is until a balance-capable
  keyless endpoint is verified.
- **A-SC34 — Large binaries committed.** The gate already existed
  (`scripts/check-large-files.mjs`, wired in CI): tracked files
  over 5 MiB fail unless allowlisted (the 0.10.88 APK and the
  Wallet Core AAR). This lane adds `tests/large-files.test.mjs`
  pinning the gate and its exact allowlist. Removing the binaries
  themselves (release-asset hosting or Git LFS) is an owner
  decision — removing the APK breaks the shipped download.

## Partly fixed; remainder is an owner decision

- **A-T9d — Allowance stays after a failed or abandoned swap.**
  Approvals are exact-amount, which bounds exposure. Revoke
  calldata is now pinned in code (`buildErc20RevokeData`,
  `swap-execution.ts` + test). Broadcasting it automatically
  spends gas without a consent tap; offering a revoke button is a
  UI change. Either route is the owner's pick; nothing broadcasts
  automatically today.
- **W-07 — Framing by script only, no Trusted Types or
  service-worker kill switch, broad connect-src.** A service-worker
  kill switch now exists: posting `{type:'CHAMELEONKIT_SW_KILL'}` makes
  the worker unregister and drop every `chameleonkit-*` cache
  (`apps/web/scripts/sw-template.mjs`), with
  `requestServiceWorkerKill` in `service-worker.ts` + tests. No UI
  sends it. Framing still rests on the frame-buster script on
  GitHub Pages, which cannot send `frame-ancestors` /
  `X-Frame-Options` headers; the header policy exists in
  `security-headers.ts` for a host that can send it. Trusted Types
  (`require-trusted-types-for 'script'`) is not enabled: it can
  break framework DOM writes, so enabling it needs a browser-
  verified lane, not a blind CSP edit. `connect-src` stays broad
  because 95 chains' pinned provider origins are the product;
  every origin is pinned by name, none is a wildcard.
- **A-SC16 — Copyleft CAPTCHA-bypass tooling in the MIT repo.**
  The folder stays on the owner's standing instruction. The
  separation is mechanical and now stated at the top of
  `captcha/README.md` as a licence boundary (not MIT; AGPL-3.0 /
  GPL-3.0 / CC0 per set; redistribution carries those
  obligations; a fork may delete the folder and the wallets are
  unaffected), in the root README folder map, and in
  `THIRD-PARTY-NOTICES` (nothing in `apps/` imports it).
  `scripts/check-captcha-licences.mjs`,
  `scripts/check-captcha-vendor-pins.mjs` and
  `tests/captcha-boundary.test.mjs` gate the record. Removing or
  splitting the folder into its own repo remains the owner's
  decision; the copyleft material itself is still in the tree,
  so this is partly fixed, not closed.

## Not fixed — standing owner decisions, recorded not overridden

- **W-04 — Vault password optional, minimum length 8.** Optional
  password is the owner's order (2026-11-28, AGENTS.md §4);
  raising the minimum changes create/import/settings copy and
  behaviour. Owner decision.
- **A-L6 — No password re-entry on HD send.** Adding re-entry is
  a Send-screen UI change and conflicts with the optional-
  password / no-password-vault design. Owner decision; excluded
  from this no-UI lane on that basis.
- **A-L2 — Regenerated API key comes back after wipe.** The key
  is derived from the phrase; rotation lives in a device-local
  record that a wipe erases, so generation resets. Surviving a
  wipe needs a record the wipe deliberately keeps, keyed without
  linking the wallet across devices — a design/owner decision
  (ledger next action says the same). Not implemented.
- **A-L4 — No server verifies the API key.** There is no server
  by owner decision (2026-12-26); the key gates nothing
  server-side and the docs already say it is verified locally
  (`docs/SECURITY.md`). A verifying server is an owner decision.
- **A-L7 — Invoice is client-rendered and forgeable.** A static
  page cannot prove itself; signed payment links prove integrity,
  not merchant identity, and the merchant must verify on-chain
  before fulfilling (already the documented trust model). A
  server-issued invoice is an owner decision.
- **A-BD1 — Builder copies a starter; wording/chains pick a
  profile.** The guide now states the full shape in one place
  (`docs/BUILD-WITH-PROMPTS.md`, "What the builder composes, and
  what it copies", mirrored in `WALLET_BUILDER.md` and
  `docs/WALLET-BUILD-SKILL.md`): the generator copies the
  selected profile's starter, and composition beyond the profile
  (presentation, chain set, features, providers/keys, hosting)
  happens axis by axis in the prompt sequence with a gate each;
  derivation/vault/adapter invariants are never composition
  axes. The generator itself is unchanged — a feature-matrix
  generator remains a product decision, so this is partly fixed
  (honest depth documented), not a compositional generator.
- **A-PR1 / A-PR7 — Development process metrics; public footprint
  and comparables.** Now documented truthfully:
  `CONTRIBUTING.md` ("Development process and authorship")
  states agent-authored majority, owner direction/approval,
  high uneven cadence, no commit signing as a rule, debug-signed
  test APK and no external audit claim; the README carries the
  tagline "Open-source wallet builder and kit for AI agents and
  lazy devs" and a "How to judge this project" section making
  no stars/downloads/users/audit claim and positioning ChameleonSI
  against hosted wallets and low-level libraries without a
  superiority claim. The underlying metrics (unsigned commits,
  small public footprint) are unchanged — partly fixed by
  honest presentation, not by changed facts.
- **A-SC35 — Pages deployed from a branch, bundles bloat
  history.** Publishing pushes built bundles to `gh-pages`.
  Moving to Actions-based Pages deployment changes the publish
  route and repo settings and interacts with the fail-closed
  payer-key gate; owner decision, not changed here.

## Evidence

Web unit tests for the touched files, the root large-files test,
typecheck/lint/build and Android gates are reported with the
branch handoff. Live endpoint probes are dated above; no
transaction was signed or broadcast, and no key was invented.
