# Auto-sweep (optional module)

Status: **optional, EVM and Tron only, testnet-first, contracts unaudited.** Auto-sweep covers EVM chains and Tron only — no other chain family (Solana, TON, Bitcoin and the rest keep the default fresh-address flow).
The default Chameleonkit payment flow needs no server and no sweep: each invoice
uses a fresh address derived from the merchant's own seed, so funds are
already in the merchant wallet. This module exists for merchants who run
many invoices and want collections consolidated into one wallet
automatically, without putting a seed phrase on a server.

In the example wallet this is merchant-only: **Settings → Auto-sweep**
(on/off, all supported testnets at once — six EVM testnets (Ethereum
Sepolia, Base Sepolia, Arbitrum Sepolia, Optimism Sepolia, Polygon
Amoy, BNB Chain testnet) plus optional Tron Nile; no per-network
selection and no mainnet — collection wallet, forwarder factory, gas
wallet, relayer URL; addresses only). **That section is record-only.**
Saving there stores the configuration on the device and nothing else:
it does not contact a relayer, deploy a factory, fund a gas wallet or
sweep anything, and the recorded relayer URL is never called by the
wallet. Sweeping happens only when the operator separately deploys
the contracts and runs the relayer server configured with the same
addresses (below). The payer page stays Pay only — auto-sweep is
never shown to someone who is paying. There is no manual sweep
button: a running relayer polls and sweeps server-side (a browser
button could not reach an arbitrary relayer origin under the
wallet's pinned CSP anyway).

## Design

Invoice/deposit addresses collect through smart contracts straight into a
fixed collection wallet, a gas-only system wallet pays for deployment and
batched sweeps, and a compromised server cannot change where money goes.
The contracts and planner here are original implementations of that
architecture: verifying a token sweep by the forwarder's resulting zero
balance instead of trusting ERC-20 returndata, idempotent empty sweeps
and deployments, a native-received event for external indexers
(the bundled relayer polls balances and does not subscribe to it),
reporting the pre-funded balance at deployment, one pending sweep per
forwarder/token, and refusing burn addresses. Around the contracts,
the scheduling layer aggregates payments over a window (EVM 60
minutes, Tron 6 hours by default) before sweeping, applies dust
floors by default (0.001 native coin / 1 TRX / 1,000,000 token
base units, so one unit of dust never triggers a paid deploy;
worth-based judgement with a missing price defers rather than
misjudging a funded balance when configured), leases due
schedules before any sweep RPC and dispatches chains
concurrently so a hung chain cannot starve the batch or stall
invoice creation, reconciles observed
balances against active schedules so a missed schedule or late
top-up never strands funds, blocks automatic retry after a
terminally reverted sweep until an operator requeues it, and can
disable auto-collect per chain (schedules kept, merchant sweeps
manually with arguments the API exposes, re-enabling expedites).
Two address modes share the machinery: invoice addresses (fresh per
invoice) and deposit addresses (one dedicated address per customer,
paid any amount at any time, native and token scheduled
separately). Deliberately not adopted:
per-slot clone contracts (cheaper to deploy, but a server could deploy a
slot bound to a wrong vault for a new invoice — Chameleonkit's factory binds
every forwarder to one destination), exact-amount-only invoice matching
with reused deposit slots, and a server-held system-wallet mnemonic.
No third-party code is copied into this module; it is MIT-licensed
with the rest of Chameleonkit.

## How it works

1. Deploy `ChameleonkitForwarderFactory` once per chain with your collection
   wallet as the immutable `destination`. Changing the collection wallet
   later means a new factory — that rigidity is the security property.
2. Per invoice, derive `salt = autosweepSalt(invoiceId)` (deposit
   addresses use `autosweepUsageSalt('deposit', customerId)`, a
   separate namespace) and predict the deposit address with
   `predictForwarderAddress` (EIP-1014). Show that address/QR to the
   payer. The forwarder need not exist yet. On Tron, prediction is
   off-chain with `predictTronForwarderAddress`: TVM CREATE2 uses a
   `0x41` preimage byte where EVM uses `0xff`, so there is no
   on-chain `predict()`.
3. Watch the predicted address (RPC polling or log subscription). A
   confirmed payment schedules one sweep after the aggregation
   window; later payments in the window reuse that schedule. When
   due, the relayer re-reads the balance (at a confirmed block when
   `AUTOSWEEP_CONFIRMATIONS` is set), drops zero/dust schedules
   before spending deploy gas, deploys the forwarder
   (`factory.deploy(salt)`) if needed, then calls the unified
   `collect(token)` — `collect(address(0))` for the native coin.
   (`sweepNative()`/`sweepToken(token)` remain as aliases.)
   Deployment is idempotent and its event reports any native balance
   paid in before deployment. Payment detection in the bundled
   relayer is balance polling: it does not subscribe to the
   forwarder's `NativeReceived` log (that event, including for
   internal transfers, exists for external indexers that watch
   pre-deployed forwarders) or to token `Transfer` logs.
   Pre-deploying a native forwarder before showing the address is
   an operator option; detection stays polling either way —
   pre-deploying only removes the deploy step at sweep time.
   (Corrected 2026-12-30: an earlier draft claimed log-based
   detection the relayer does not implement.)
4. Anyone may call the sweep functions; funds can only go to
   `destination`. The relayer key therefore only needs gas money. If the
   server is compromised, the attacker can waste that gas — nothing else.
5. Batch with `planSweeps`: skip zero/dust balances and duplicate
   forwarder/token candidates, cap each run (64 by default), retry
   failures next run. Sweeping is idempotent — a second sweep of an
   empty forwarder succeeds as a no-op, so a relayer race never records
   a failed task for work already done. The aggregation window and
   minimum sweep worth keep gas below the amount moved on expensive
   chains. Transient failures back off 10 minutes; a reverted sweep
   is terminal-failed and waits for `POST /requeue`. A reconciliation
   pass recreates due-now schedules for funded balances with none
   active (rotating skipped dust/failed rows so they cannot starve
   later gaps), and a merchant who deployed or swept manually
   notifies `POST /manual-refresh` so chain state is re-read after a
   60-second settling delay and trusted over the caller's claim.

Code: `contracts/autosweep/ChameleonkitForwarder.sol` (EVM),
`contracts/autosweep/tron/ChameleonkitTronForwarder.sol` (Tron),
`apps/web/src/wallet/autosweep.ts` (config validation, CREATE2
prediction for both families, sweep planning, calldata),
`apps/web/src/wallet/autosweep-schedule.ts` (aggregation,
dispatch and reconciliation decisions), and the working relayer in
`tools/autosweep-relayer/` (zero dependencies; its own Keccak-256,
secp256k1 and RLP signing, so the gas-key service installs nothing
from a registry). The relayer predicts deposit addresses, polls all
configured networks at once, deploys forwarders and sweeps with the
gas-only key. Signing/broadcasting stays with the operator's relayer,
never in the browser wallet.

## Hosting the relayer

Two modes, same core (full instructions in
`tools/autosweep-relayer/README.md`):

- **VPS / home server (stored mode).** Invoice/deposit records
  persist in a JSON file; a poll loop observes balances, aggregates
  over the window and sweeps what is due. This is the merchant
  mode: state on your disk, any small always-on machine. Operator
  endpoints cover per-chain disable/re-enable, failed-sweep
  requeue, manual-refresh notification, manual deploy/sweep
  arguments, balance summary (including the manual-only total for
  disabled chains) and gas-wallet balances. The server itself speaks
  **plain http** and the API key travels in a header: expose it only
  on localhost or a private network, or behind an https reverse
  proxy. Never expose it over plain http on the public internet —
  anyone on the path could read the key and spend the gas balance.
- **Vercel free tier (stateless mode).** Deploy
  `tools/autosweep-relayer/` as its own Vercel project; the merchant
  system holds the invoice list and POSTs it to `/api/sweep`.
  Free-tier (Hobby) limits, checked 2026-12-28: **non-commercial use
  only** (a merchant taking real payments needs Pro or a VPS; free
  is for testnet proof and personal use); **cron at most once a
  day**, anywhere within the scheduled hour — and no cron entry is
  included, because a cron invocation in stateless mode has no
  invoice list to sweep, so it would sweep nothing; sweeps are
  triggered by checkout completion or an external scheduler POSTing
  `/api/sweep` with the invoice list; **no persistent disk or
  long-running process**, functions
  stop at 300 s, hence stateless mode with invoice state in the
  merchant system or an external database; **1M invocations/month,
  4 CPU-hours, 100 GB transfer** — a hard monthly ceiling, so plan
  sweep-call volume under it; an exhausted quota means no sweeps
  until it resets or the plan changes (delayed consolidation, never
  lost funds); **request/response bodies capped at 4.5 MB** (larger
  gets `413 FUNCTION_PAYLOAD_TOO_LARGE`), so the invoice list in one
  `/api/sweep` POST must fit that as well as the relayer's own
  64-invoice batch cap — chunk longer lists across calls, each of
  which counts against the invocation quota; **runtime logs kept
  about 1 hour on Hobby**, so they are not an audit trail — record
  every `/api/sweep` result in the merchant system, because a
  failure noticed later will have no log left. The gas-only key sits
  in Vercel environment variables — worst case if leaked is the gas
  balance, never the collections. The API key is required (the
  relayer refuses to start without one): anyone who could call
  `/api/sweep` could otherwise spend the relayer's gas.

## Invoice, webhook and payout patterns (clean-room)

`apps/web/src/wallet/autosweep-patterns.ts` implements, in original
Chameleonkit code, the gateway behaviours a merchant server needs around the
forwarder. These patterns were studied from an existing
self-hosted payment gateway that is **GPL-3.0**: its code, templates
and UI text must never be copied into this MIT-presented repository.
Ideas and API shapes were reimplemented from behaviour instead.
Running that gateway unmodified as a separate service beside Chameleonkit is
a different question — its keys then live on your server and a
compromised server can redirect payouts, which is exactly what the
immutable-destination forwarder above avoids — and its own licence
duties apply to that component.

- **Idempotent invoices.** `createInvoiceIdempotent` keys creation
  on the merchant's `external_id`: a replay with identical chain,
  token, amount and callback URL returns the original invoice and
  deposit address without deriving a new one; a replay with
  different parameters is a conflict error, never a second invoice.
  Changing an order means a new `external_id`; addresses already
  shown to a payer keep being watched under the old invoice.
- **Invoice states.** `classifyInvoicePayment` reports
  `UNPAID` / `PARTIAL` / `PAID` / `OVERPAID` from amounts actually
  received, with the exact remaining/excess base units (the Partial
  remainder QR uses the exact shortfall). The default policy is
  exact-amount. A merchant may opt into thresholds in basis points
  (for example 9500–10500), but accepting underpayment as `PAID`
  requires the explicit `acknowledgeThresholdPaid` flag — it is
  never a silent default. `settled` is true only for
  `PAID`/`OVERPAID` with the required confirmations; fulfil on
  `settled`, never before on-chain confirmation.
- **Webhooks retried until HTTP 202.** Deliveries are HMAC-SHA256
  signed over `"<timestamp>.<rawBody>"` with a server-generated
  per-endpoint secret (the existing `payment-webhook.ts` scheme;
  receivers verify with `verifyWebhook` and dedupe on the
  `chameleonkit-event-id` header). `webhookDeliveryAttempt` treats **only
  HTTP 202** as acknowledgement — the receiver returns it after
  durably recording the event. Any other status (including 200) or
  a network failure retries: first after 60 seconds, doubling to a
  one-hour cap, with no attempt limit by default. An operator may
  set a cap; hitting it dead-letters for alerting, never drops
  silently. Callbacks fire per state change, including after
  `PAID` (for example a later overpayment top-up).
- **Payouts reserve before the chain call.**
  `executePayoutIdempotent` first reserves the payout under its
  `external_id` in the merchant store (atomic unique constraint,
  committed before returning), and only the caller that created
  the reservation submits. Replays and concurrent duplicates get
  the existing record back and submit nothing. A submission error
  records `unknown`, not `failed` — the transaction may have
  broadcast — and `unknown` never auto-resubmits; reconcile
  on-chain, and use a new `external_id` for a genuinely new
  attempt. Batch payouts are one reservation per item.
- **Per-chain adapter interface.** `AutosweepChainAdapter` is the
  whole integration surface: predict a deposit address, read a
  balance, count confirmations, submit a sweep to the fixed
  destination, optionally report the relayer (gas) balance.
  `validateChainAdapter` refuses adapters exposing key-export or
  wallet-dump methods: adapters never receive a seed phrase, vault
  key or collection-wallet private key.

## Guardrails built in

- `validateAutosweepConfig` refuses zero/malformed/burn addresses,
  refuses a mixed-case address whose EIP-55 checksum is wrong (the
  relayer's own config loader checks the same way; all-lowercase or
  all-uppercase addresses encode no checksum and pass as-is),
  refuses a relayer equal to the destination, refuses the factory as
  destination or relayer, and refuses mainnet chain ids unless
  `acknowledgeUnauditedMainnet` is set after your own audit.
- Token sweeps verify the forwarder ends with a zero token balance
  rather than trusting ERC-20 returndata, so no-return (USDT-style),
  false-returning and malformed-return tokens cannot lock funds in a
  forwarder; a token that moves nothing or only part still reverts.
- No seed phrase, vault key or collection-wallet private key is accepted
  anywhere in the module. The only server-side key is the relayer's.
- Destination is a constructor immutable in both contracts; there is no
  setter, owner, pause or upgrade path to abuse.
- The relayer refuses to start without an API key, and before
  predicting or sweeping on a chain it checks the configured factory
  is deployed there and bound to the configured destination (and
  likewise for an already-deployed forwarder). That is a consistency
  check, not proof of bytecode: verify the deployed factory code
  against `contracts/autosweep/ChameleonkitForwarder.sol` before funding it.
  Deposit-address proof is required by default, not optional:
  `AUTOSWEEP_FORWARDER_CREATION_CODE` (or
  `AUTOSWEEP_FORWARDER_INIT_CODE_HASH`) cross-checks every EVM
  `predict()` against local CREATE2 before a payer sees an
  address, and `AUTOSWEEP_TRON_FORWARDER_CREATION_CODE`
  recomputes the Tron init-code hash from creation code +
  destination; running unverified needs an explicit opt-out
  variable on either family. Optional
  `AUTOSWEEP_FACTORY_CODE_HASH` /
  `AUTOSWEEP_TRON_FACTORY_CODE_HASH` additionally pin the
  deployed factory bytecode hash. Before signing, the Tron
  relayer verifies each TronGrid-built transaction (txID equals
  sha256 of `raw_data_hex`; owner, contract, call data, zero
  call value and fee limit exactly as requested) and never signs
  whatever hash the API returns. Records are stamped with the
  factory/destination they were issued under: changing either
  blocks them loudly (`blocked-config-changed`) instead of
  stranding funds at issued addresses silently, and with
  `AUTOSWEEP_CONFIRMATIONS` set an already-swept balance still
  visible at the confirmed block never re-sends collect. RPC and TronGrid calls are time-bounded
  (`AUTOSWEEP_RPC_TIMEOUT_MS`, default 15 s), a disabled chain
  (including `tron-nile`) spends no gas/energy in stored or
  stateless mode, unknown Tron energy defers instead of burning
  TRX, and zero/burn Tron destinations are refused like EVM ones.
  Stateless scale-out sharing one gas key can still race on nonce
  across instances (in-instance serialisation and nonce-too-low
  retry mitigate only): pin one instance, use one gas key per
  instance, or run stored mode. Token sweeps take the reentrancy
  lock before the first `balanceOf` call, on EVM and Tron.

## Limits, stated plainly

- EVM and Tron only. Solana, TON and Bitcoin keep the default
  fresh-address flow (funds already belong to the wallet; collect
  locally). Tron sweeps need staked energy (the relayer estimates
  the call and defers rather than burning TRX when energy is
  short) and a TronGrid API key is recommended.
- Only the chain's own native coin sweeps native: the same symbol
  as a token on another chain sweeps that token contract
  (`collectTokenForAsset`), and a token with no contract on the
  chain is refused at scheduling time.
- Fee-on-transfer and rebasing tokens sweep whatever balance exists at
  sweep time; invoice matching must use received amounts, not sent ones.
  Share-based rebasing tokens (stETH-like) can leave a few base
  units of rounding residual that no transfer can move; the
  forwarder accepts that bounded residual (at most 2 base units,
  or one millionth of the amount) as dust for the next payment
  instead of reverting and locking the whole balance.
- A destination that is a contract must accept plain native transfers,
  or `sweepNative` reverts and funds wait in the forwarder.
- Gas is a real cost per sweep. Batch, set a dust threshold, and prefer
  cheap chains for small invoices. There is no platform fee, only gas.
- The relayer needs RPC access and uptime; a stopped relayer delays
  consolidation, it never loses funds — anyone can trigger the sweep.
- One collection destination per factory and relayer deployment.
  Multiple projects/merchants means a factory (and relayer config)
  per destination; there is no multi-tenant admin, scanner, AML
  screening or hosted billing in this module.
- The Tron factory is operator-deployed (the relayer verifies its
  destination binding and deploys forwarders, but does not deploy
  the factory itself), and worth-based dust judgement needs a live
  price: the schedule engine defaults to a $1 floor, while the
  relayer enforces it only when `AUTOSWEEP_MIN_WORTH_MICRO_USD` is
  set and records supply `worthMicroUsd`.

## Testnet checklist (before any mainnet thought)

1. Deploy factory on Base Sepolia / Ethereum Sepolia with a disposable
   destination. Predict an invoice address; confirm `factory.predict`
   and `predictForwarderAddress` agree.
2. Send testnet native coin and a test ERC-20 to the predicted address
   before deploying the forwarder; deploy, sweep, confirm arrival.
3. Sweep again (must succeed as a no-op), deploy again (same), sweep
   with a stranger key (must work, funds still to destination), sweep a
   no-return and a malformed-return test token, try to find any path
   that changes destination (there is none — verify in the source).
4. Run the relayer loop against `planSweeps` dry-runs, then live testnet
   for a soak period. Only then consider an audit and mainnet.
5. Tron: deploy the factory on Nile with a disposable destination,
   confirm `predictTronForwarderAddress` matches the deployed
   forwarder, send Nile TRX and a test TRC-20 to the predicted
   address before deployment, sweep both, sweep again (no-op), and
   confirm the energy guard defers when the relayer has no staked
   energy.

## Verification state (counted, 2026-12-28)

Module verification counted before merge; see the checks below.

- **Compile — PASS.** solc-js 0.8.28, optimizer on (200 runs),
  0 errors, 0 warnings, both contract files; artifacts in
  `contracts/autosweep/artifacts/` refreshed 2026-12-30.
  Creation bytecode: `ChameleonkitForwarder` 1,916 B,
  `ChameleonkitForwarderFactory` 2,891 B, `ChameleonkitTronForwarder` 1,817 B,
  `ChameleonkitTronForwarderFactory` 2,446 B.
- **EVM behaviour — 24/24 PASS** on a local VM (no network, nothing
  broadcast, no real funds). Covered: zero destination reverts
  (forwarder and factory); `NativeReceived`/`SweptNative` logs;
  empty native and zero-balance token sweeps succeed as no-ops;
  bool-return, no-return (USDT-style), malformed-word, short-return
  and false-but-moves tokens all sweep by balance-zero verification;
  false-and-moves-nothing and partial-move tokens revert;
  non-contract token reverts; reverting destination retains funds;
  reentrant destination, refund-and-reenter, and reentrant token
  cannot double-sweep; CREATE2 predict equals deployed;
  `ForwarderDeployed` reports the pre-funded balance and that
  balance sweeps to the destination; redeploying the same salt is
  idempotent and returns the same forwarder. The unified
  `collect(address)` entry point and burn-destination refusal added
  after that run are compile- and mock-verified, not yet VM-run.
- **Unit tests — PASS** (vitest, Node 22): `autosweep.test.ts` 15,
  `autosweep-schedule.test.ts` 22, `autosweep-patterns.test.ts` 22,
  `autosweep-settings.test.tsx` 9 — 68 in the focused run.
  Scheduling coverage includes aggregation windows, dust/price
  ordering, dispatch leasing, reconciliation rotation and
  failed-sweep blocking; Tron coverage includes base58check,
  `0x41` CREATE2 prediction and config refusal.
- **Static checks — PASS.** No `delegatecall`, `selfdestruct` or
  `tx.origin` in the contract (grep 0); destination immutable in
  both contracts; no setter, owner or upgrade path.
- **Relayer — built, mock-chain end-to-end PASS.** The relayer in
  `tools/autosweep-relayer/` (predict → payment arrives → deploy →
  collect native and ERC-20 → destination, idempotent rerun, signer
  recovery checked on every broadcast transaction) passes 56/56
  `node --test` tests (counted 2026-12-30) against mock EVM JSON-RPC and
  TronGrid chains that parse/verify the real signed transactions,
  including factory/forwarder destination-binding refusal, required
  API key, concurrent-sweep nonce serialisation, batch-cap
  deferral, stored-mode scheduling decisions, Tron TRX/TRC-20
  collect and operator endpoints. Crypto primitives match known
  vectors (Keccak-256 empty, private key 1 address).
- **Testnet deploy/sweep — NOT-RUN.** No disposable funded testnet
  key used; the checklist above remains the gate. Factory bytecode
  is operator-compiled from `contracts/autosweep/ChameleonkitForwarder.sol`
  and supplied via `AUTOSWEEP_FACTORY_BYTECODE` for
  `deploy-factory`, so the service ships no bytecode without source.
- **Mainnet — NOT-RUN.** Unaudited; audit and owner word first.
- **Payment UI — unchanged.** No payment-page code was modified by
  this module; its only UI is the merchant-only Settings section
  described at the top.

## Builder prompt

"Add the optional auto-sweep module from docs/AUTO-SWEEP.md: deploy the
CREATE2 forwarder factory with my collection wallet as immutable
destination on a testnet first (six EVM testnets and Tron/Nile),
predict one deposit address per invoice (and per customer for
deposits), aggregate confirmed payments over the window, reconcile
balances, and sweep with a gas-only relayer key. Keep the wallet's
Settings section record-only — saved settings do not themselves
sweep; the relayer server is configured separately. Never put a seed
phrase or the collection wallet's key on the server. Keep the
default fresh-address payment flow unchanged for other chains."
