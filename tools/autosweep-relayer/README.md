# ChameleonSI auto-sweep relayer

Gas-only relayer for the optional auto-sweep module
([`docs/AUTO-SWEEP.md`](../../docs/AUTO-SWEEP.md)). Zero dependencies —
Node 22+ built-ins only, including its own Keccak-256 / secp256k1 /
RLP transaction signing (`src/crypto.mjs`), so the service that holds
the gas key installs nothing from a registry.

The relayer can only pay gas and trigger sweeps. Collections land in
the collection wallet fixed immutably in each forwarder contract; a
compromised relayer can waste its gas balance, nothing else. It never
holds a seed phrase or the collection wallet's key. **Contracts are
unaudited: testnet first, audit before mainnet value.** Mainnet chain
ids are refused unless `AUTOSWEEP_ACKNOWLEDGE_UNAUDITED_MAINNET=1`.

The wallet's **Settings → Auto-sweep** section is record-only: saving
addresses there stores them on that device and configures nothing
here. This service sweeps only when it is deployed and configured
separately with the same addresses in its environment (below), its
gas wallet is funded, and it is actually running. Scope is testnets:
six EVM testnets by default, plus Tron Nile when configured.

## How it works

1. Per invoice, `POST /invoices` (stored mode) or `POST /api/predict`
   (stateless mode) returns a fresh CREATE2 deposit address. Show it
   to the payer; the forwarder need not exist yet. Deposit mode
   (`"usage":"deposit"`, externalId = customer id) gives one
   dedicated address per customer; native and token records for the
   same address schedule separately.
2. The relayer polls balances on **all configured networks at once**
   (chains dispatch concurrently under leased schedules, so one
   hung chain stalls only its own records, never invoice creation
   or other chains; payment detection is balance polling — the
   relayer does not subscribe to the forwarder's `NativeReceived`
   log)
   (six EVM testnets by default: Ethereum/Base/Arbitrum/Optimism
   Sepolia, Polygon Amoy, BNB Chain testnet; Tron Nile when
   configured). A funded balance schedules one sweep after the
   aggregation window (EVM 60 minutes, Tron 6 hours by default);
   later payments in the window sweep together.
3. When due, it re-reads the balance, drops zero/dust schedules
   before deploy gas, deploys the forwarder (idempotent) and calls
   the unified `collect(token)` (`collect(address(0))` for native).
   Funds land in the collection wallet. Empty sweeps are no-ops, so
   retries are safe. Transient failures back off 10 minutes; a
   reverted sweep is terminal-failed until `POST /requeue`.
   Reconciliation recreates schedules for funded balances with none
   active, including late top-ups after a sweep.

## Setup

Compile the factory once and note its creation bytecode:

```sh
# any Solidity 0.8.24+ compiler; example with solc-js
npx solc --bin contracts/autosweep/ChameleonSIForwarder.sol   # ChameleonSIForwarderFactory bin
```

Environment (never commit these; the key is gas-only but still secret):

```sh
AUTOSWEEP_DESTINATION=0x…          # collection wallet (immutable)
AUTOSWEEP_FACTORY=0x…              # deployed factory (see below)
AUTOSWEEP_RELAYER_PRIVATE_KEY=0x…  # gas-only key, small balance
AUTOSWEEP_API_KEY=…                # required; relayer refuses to start without it (16+ chars, long random)
AUTOSWEEP_FACTORY_BYTECODE=0x…     # only for deploy-factory
# optional: AUTOSWEEP_RPC_84532=https://…  (per-chain RPC override)
AUTOSWEEP_FORWARDER_CREATION_CODE=0x…  # ChameleonSIForwarder creation
#           bytecode from your compile; required by default so every
#           deposit address is cross-checked against local CREATE2
#           before a payer sees it (or set the init-code hash below;
#           AUTOSWEEP_ALLOW_UNVERIFIED_PREDICT=1 opts out and trusts
#           one RPC answer — not recommended)
# optional: AUTOSWEEP_MIN_SWEEP_WEI=1000000000000000  (native dust
#           floor, 0.001 coin by default; 0 disables)
# optional: AUTOSWEEP_MIN_SWEEP_TOKEN_UNITS=1000000  (token dust
#           floor in base units by default; 0 disables)
# optional: AUTOSWEEP_MIN_WORTH_MICRO_USD=1000000  ($1 floor; records
#           supply worthMicroUsd, missing price defers the sweep)
# optional: AUTOSWEEP_COLLECT_DELAY_MS=3600000        (EVM window)
# optional: AUTOSWEEP_TRON_COLLECT_DELAY_MS=21600000  (Tron window)
# optional: AUTOSWEEP_CONFIRMATIONS=…   (read balances at head-N)
# optional: AUTOSWEEP_DISABLED_CHAINS=84532,tron-nile  (keep schedules,
#           no gas/energy; honoured in stored AND stateless mode)
# optional: AUTOSWEEP_RPC_TIMEOUT_MS=15000  (per RPC/Tron API call;
#           0 disables; AUTOSWEEP_TRON_API_TIMEOUT_MS overrides Tron)
# optional: AUTOSWEEP_FACTORY_CODE_HASH=0x…  (keccak256 of deployed
#           factory runtime code; mismatch refuses before any sweep)
# optional: AUTOSWEEP_FORWARDER_INIT_CODE_HASH=0x…  (alternative to
#           the creation code; both together must agree)
# optional: AUTOSWEEP_PREDEPLOY_NATIVE=1  (deploy EVM native forwarders
#           before showing the address; detection stays balance
#           polling, no log subscription)
# optional: AUTOSWEEP_POLL_MS=30000, PORT=8787
# optional: HOST=127.0.0.1  (bind address; localhost by default —
#           set explicitly, e.g. HOST=0.0.0.0, only behind a
#           private network or https reverse proxy)
```

Mixed-case EVM addresses are EIP-55 checksum-checked at startup and
a bad checksum refuses to start (all-lowercase/all-uppercase encode
no checksum and pass as-is).

Tron (opt-in via `AUTOSWEEP_TRON_DESTINATION`/`AUTOSWEEP_TRON_FACTORY`;
optional Tron variables alone do not enable Tron and never stop
the relayer; partial core configuration refuses to start). Deploy
`contracts/autosweep/tron/ChameleonSITronForwarder.sol`'s factory on Nile
first with your Tron collection wallet as destination, stake TRX
for energy on the relayer, and note the forwarder init-code hash
(keccak of creation code + destination argument — prediction is
off-chain because TVM CREATE2 uses a `0x41` preimage byte):

```sh
AUTOSWEEP_TRON_NETWORK=nile        # or mainnet (unaudited ack required)
AUTOSWEEP_TRON_DESTINATION=T…      # Tron collection wallet (immutable)
AUTOSWEEP_TRON_FACTORY=T…          # deployed Tron factory
AUTOSWEEP_TRON_FORWARDER_CREATION_CODE=0x…  # required by default:
#           the init-code hash is recomputed from creation code +
#           destination and verified before any payer sees an
#           address (AUTOSWEEP_TRON_ALLOW_UNVERIFIED_INIT_HASH=1
#           opts out and trusts a supplied hash unchecked)
AUTOSWEEP_TRON_API_KEY=…           # TronGrid key (recommended)
# optional: AUTOSWEEP_TRON_RELAYER_PRIVATE_KEY=0x…  (defaults to the
#           EVM gas key; stake energy on its Tron address)
# optional: AUTOSWEEP_TRON_FEE_LIMIT_SUN=20000000
# optional: AUTOSWEEP_TRON_MIN_SWEEP_SUN=1000000  (1 TRX dust floor
#           by default; 0 disables)
# optional: AUTOSWEEP_TRON_MIN_SWEEP_TOKEN_UNITS=1000000  (token dust
#           floor in base units by default; 0 disables)
# optional: AUTOSWEEP_TRON_DISABLED=1  (no Tron deploy/sweep/energy)
# optional: AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH=0x…  (only with
#           the creation code, and must agree with it, or with the
#           explicit unverified opt-out above)
# optional: AUTOSWEEP_TRON_FACTORY_CODE_HASH=0x…  (keccak256 of
#           deployed Tron factory bytecode; mismatch refuses)
```

Tron records use `"chainId":"tron-nile"`. The relayer estimates
energy before broadcast and defers (action `defer`, schedule kept
with backoff) instead of burning TRX when staked energy cannot
cover the call — including when the estimate or the energy check
itself is unavailable: unknown energy is never treated as free.
Zero/burn Tron destinations and factories are refused at startup,
as on EVM. Before signing, every TronGrid-built transaction is
verified: its txID must equal sha256 of `raw_data_hex` and the
built call must be exactly the deploy/collect asked for (owner,
contract, selector+parameter, zero call value, fee limit within
the cap) — the relayer never signs whatever hash the API returns. Prediction handed to a payer first verifies the factory
is deployed and bound to the configured destination (plus the
bytecode hash when configured); after a deploy, code must exist at
the predicted address or the sweep stops with an init-code-hash
error instead of collecting from the wrong place.

Deploy the factory per chain (the relayer key needs testnet gas):

```sh
node src/server.mjs deploy-factory 84532   # prints {"factory":"0x…"}
```

Set `AUTOSWEEP_FACTORY` to the result. The same factory address on
every chain is convenient (Settings stores one address for all
networks) but not required by the relayer; deploy from the same
relayer nonce with the same bytecode to get it.

## Run on a VPS / home server (stored mode, automatic)

```sh
npm start
curl -X POST localhost:8787/invoices -H 'x-api-key: …' \
  -d '{"externalId":"order-1","chainId":84532}'
```

Records persist in `autosweep-state.json`; the poll loop observes,
aggregates and sweeps due records every `AUTOSWEEP_POLL_MS`.
`POST /sweep` forces a stored run; `POST /sweep` with an
`invoices` list sweeps immediately (stateless timing is the
caller's). Operator endpoints (API key required):

```sh
curl localhost:8787/gas -H 'x-api-key: …'                  # gas balances
curl localhost:8787/balances/summary -H 'x-api-key: …'     # incl. manual-only total
curl 'localhost:8787/manual-args?externalId=order-1&chainId=84532' -H 'x-api-key: …'
curl -X POST localhost:8787/chains -H 'x-api-key: …' \
  -d '{"chainId":84532,"enabled":false}'   # stop platform gas on a chain
curl -X POST localhost:8787/requeue -H 'x-api-key: …' \
  -d '{"externalId":"order-1","chainId":84532}'  # retry a failed sweep
curl -X POST localhost:8787/manual-refresh -H 'x-api-key: …' \
  -d '{"externalId":"order-1","chainId":84532,"deployTxHash":"0x…"}'
```

This is the mode a real merchant wants: no per-request limits,
state on your own disk.

**Plain-http warning:** this server speaks plain http and the API key
travels in the `x-api-key` header. It binds to localhost
(`127.0.0.1`) by default; set `HOST` only for a private network or
behind an https reverse proxy. Never expose it
over plain http on the public internet — anyone on the path could
read the key and spend the gas balance. The wallet's Settings warns
the same way when a remote `http://` relayer URL is recorded.

## Run on Vercel free tier (stateless mode)

Deploy this folder as its own Vercel project (`api/index.mjs` +
`vercel.json` are included) and set the `AUTOSWEEP_*` variables in
project settings. The merchant system holds the invoice list:

```sh
curl -X POST https://your-project.vercel.app/api/predict -H 'x-api-key: …' \
  -d '{"externalId":"order-1","chainId":84532}'
curl -X POST https://your-project.vercel.app/api/sweep -H 'x-api-key: …' \
  -d '{"invoices":[{"externalId":"order-1","chainId":84532}]}'
```

Free-tier (Hobby) limits that shape this, checked 2026-12-28:

- **Non-commercial use only.** Hobby is for personal projects; a
  merchant taking real payments needs Pro or a VPS. Free tier is for
  testnet proof and personal use.
- **Cron at most once a day** (timing anywhere within the hour) —
  and no cron entry is included: in stateless mode a cron invocation
  has no invoice list, so it would sweep nothing. Call `/api/sweep`
  (with the invoice list) from checkout completion or an external
  scheduler instead.
- **No persistent disk / long-running process.** Functions start on
  request and stop at the duration limit (300 s max on Hobby), so
  there is no poll loop and no stored invoice list — hence stateless
  mode. Invoice state lives in the merchant system (or an external
  database you add).
- **1M function invocations/month, 4 CPU-hours, 100 GB transfer.**
  A sweep run is a handful of RPC calls; this is ample for
  testnet/personal volume, but it is a hard monthly ceiling: plan
  sweep-call volume under it, because an exhausted quota means no
  sweeps until it resets or the plan changes (delayed consolidation,
  never lost funds).
- **Request/response bodies capped at 4.5 MB** (larger gets `413
  FUNCTION_PAYLOAD_TOO_LARGE`). The invoice list in one `/api/sweep`
  POST must fit that as well as the relayer's own 64-invoice batch
  cap — chunk longer lists across calls, each of which counts
  against the invocation quota above.
- **Runtime logs kept about 1 hour on Hobby.** They are not an audit
  trail: record every `/api/sweep` result in the merchant system,
  because a failure noticed later will have no log left.
- The gas-only key lives in Vercel environment variables. That is
  the accepted risk of this design: worst case is the gas balance.
- **Multi-instance nonce race.** Serverless scale-out can run
  several instances with the same gas key; two instances reading
  the same pending nonce collide (one transaction replaces or
  fails). Mitigations in place: sweeps serialise within an
  instance, and a `nonce too low` send retries with a fresh nonce
  (deploy/collect are idempotent). That reduces, not eliminates,
  the race. For a real deployment either pin the project to a
  single concurrent instance, give each instance its own gas-only
  key (same factory/destination — only the gas payer differs), or
  run stored mode on a VPS. Never share one gas key across
  independently scaling deployments.

## Test

```sh
npm test   # mock EVM JSON-RPC + TronGrid chains; real signed
           # transactions, schedule decisions, no network
```

## Limits

EVM and Tron only. Fee-on-transfer tokens sweep the balance that exists.
Gas per sweep is real cost — batch and set a dust threshold on
expensive chains. A stopped relayer delays consolidation; it never
loses funds, because anyone can trigger a sweep.
