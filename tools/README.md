# Builder tools: offline generation and separate backups (A081)

The tools in this folder generate and verify wallet material
locally. The builder flow treats generation as an offline
step:

1. **Go offline first.** Disconnect or enable airplane mode
   before running `hdwallet-gen/generate.js`, in a private,
   unrecorded terminal. The generator prints this reminder
   before any secret exists and clears the terminal and
   scrollback around the reveal.
2. **Seed and key are shown together once.** Write the
   recovery phrase and the data key down separately, confirm
   them, and let the terminal clear. Strings in a JS process
   cannot be reliably zeroed, so the protection is a short,
   private, offline session, not memory wiping.
3. **Backups live apart.** The default secrets directory is
   `~/.chameleonkit/secrets`, outside the repository checkout, so a
   copied or committed tree does not carry the seed bundle.
   Set `CHAMELEONKIT_SECRETS_DIR` to put it on separate media, and
   keep the written phrase backup in a different place from
   both the device and the encrypted bundle.
4. **Keys travel by pipe, not environment.** A supplied data
   key goes over `CHAMELEONKIT_DATA_KEY_FD`; the environment form
   (`CHAMELEONKIT_DATA_KEY_HEX`, likewise `CHAMELEONKIT_DATA_KEY` for
   `decrypt_seed.py`) is refused/ignored unless
   `CHAMELEONKIT_ALLOW_ENV_DATA_KEY=1` opts in per run, and still warns
   because same-user processes can read it (A-TL4). `decrypt_seed.py` prints only to the
   terminal, with a warning, never to a pipe or file.
5. **Public-key comparison stays public.** `compare.js`
   reads extended public keys from `CHAMELEONKIT_ENV_FILE`, defaulting
   to `~/.local/share/chameleonkit/public.env` outside the checkout
   (A-TL9), matching `make_wallet.py`'s writer default.

The WASM Wallet Core module is a pinned dependency: its
randomness and derivation are trusted as the qualified
library (see `docs/SUPPLY-CHAIN.md`), and the generator
verifies deterministic regression vectors before creating a
fresh wallet.

## Tool inventory (audit A082, 2026-12-26)

Every file under `tools/`, its input, output and secret handling.
`tests/tools-inventory.test.mjs` fails when a file lands here
without a row, so the inventory stays current with the tree.

| File | Input | Output | Secret handling |
| --- | --- | --- | --- |
| `tools/.npmrc` | — | npm config | No secrets; install hardening |
| `tools/README.md` | — | This page | No secrets |
| `tools/chameleonsi_cli.py` | CLI route selection | Development launcher routes (create/watch-only/build) | Operator-supplied material only |
| `tools/check-doc-paths.py` | Docs tree | Broken-path report | Reads docs only |
| `tools/check-links.py` | Docs tree | Broken-link report | Reads docs only |
| `tools/check-offline.py` | Network state | Refuses seed generation while online (A-TL2) | No secrets |
| `tools/decrypt_seed.py` | Encrypted seed bundle + data key | Recovered phrase, terminal only with warning | Phrase never written to pipe/file by default |
| `tools/hdwallet-gen/.npmrc` | — | npm config | No secrets; install hardening |
| `tools/hdwallet-gen/compare.js` | Extended public keys (`CHAMELEONKIT_ENV_FILE`) | Address comparison | Public material only |
| `tools/hdwallet-gen/derive-daemon.js` | Derivation requests | Derived addresses | Test/operator material; local process only |
| `tools/hdwallet-gen/derive-ton.js` | Test phrase | TON address | Dummy or operator test material in CI |
| `tools/hdwallet-gen/derive.js` | Test phrase | Derived addresses | Dummy or operator test material in CI |
| `tools/hdwallet-gen/env-file.js` | Env file path | Parsed public config | Public material only |
| `tools/hdwallet-gen/extended-key.js` | Extended keys | Parsed key parts | Public material in CI |
| `tools/hdwallet-gen/generate.js` | Offline terminal session | Phrase + data key shown once, encrypted bundle in `~/.chameleonkit/secrets` | Offline flow above; key by pipe (`CHAMELEONKIT_DATA_KEY_FD`) |
| `tools/hdwallet-gen/package-lock.json` | — | Locked dependency tree | No secrets |
| `tools/hdwallet-gen/package.json` | — | Package manifest | No secrets |
| `tools/hdwallet-gen/recovery-rehearsal.js` | Disposable test phrase | Address reproduction record | Disposable material only |
| `tools/icon-service/icon-service.mjs` | Icon requests | Served chain/token icons | No secrets |
| `tools/icon-service/icon-service.test.mjs` | Fixtures | Test results | No secrets |
| `tools/mainnet-fees/fees.mjs` | Public RPC fee data | Fee estimates | Read-only network |
| `tools/mainnet-guards/mainnet-guards.mjs` | Transaction parameters | Guard verdicts | No keys |
| `tools/mainnet-signing/local-signing.mjs` | Unsigned transaction + temporary unfunded credentials | Locally signed transaction + pre-broadcast checklist | No broadcast path, no network call; credentials stay local |
| `tools/mainnet-tx/unsigned-tx.mjs` | Transaction parameters | Unsigned transaction | No keys |
| `tools/make_wallet.py` | Generator subprocess output | Verified encrypted recovery artefact + public xpub/address config | Standalone wrapper; public JSON validated before writing config |
| `tools/package.json` | — | Package manifest | No secrets |
| `tools/price-feed-demo.mjs` | Public price APIs | Price demo output | Read-only network |
| `tools/autosweep-relayer/README.md` | — | Relayer setup/operation guide | Names environment variables only; no values |
| `tools/autosweep-relayer/api/index.mjs` | HTTP requests (serverless entry) | Relayer API responses | Gas-only relayer key from environment; never a seed or collection key |
| `tools/autosweep-relayer/package.json` | — | Package manifest | No secrets |
| `tools/autosweep-relayer/src/crypto.mjs` | Hashes, signatures, transaction fields | Keccak-256/secp256k1/RLP signing primitives | Signs with the gas-only relayer key supplied by the caller |
| `tools/autosweep-relayer/src/fetch-timeout.mjs` | RPC/TronGrid fetch operations, timeout config | Bounded fetch with one deadline for connect, headers and body parse | No secrets |
| `tools/autosweep-relayer/src/relayer.mjs` | Invoice/deposit requests, chain balances, environment config | CREATE2 deposit addresses, scheduled sweeps to the immutable collection wallet | Gas-only relayer key from environment; mainnet refused without explicit unaudited-mainnet acknowledgement |
| `tools/autosweep-relayer/src/schedule.mjs` | Funded-balance records | Sweep schedule decisions | No secrets |
| `tools/autosweep-relayer/src/server.mjs` | HTTP requests, environment config, state file | Relayer API responses, persisted schedule state | Gas-only relayer key and API key from environment |
| `tools/autosweep-relayer/src/tron.mjs` | Tron balances/config from environment | Tron sweep transactions | Gas-only relayer key from environment |
| `tools/autosweep-relayer/test/relayer.test.mjs` | Fixtures | Test results | Disposable test keys only |
| `tools/autosweep-relayer/test/schedule.test.mjs` | Fixtures | Test results | No secrets |
| `tools/autosweep-relayer/test/server.test.mjs` | Fixtures | Test results | Disposable test keys only |
| `tools/autosweep-relayer/test/tron.test.mjs` | Fixtures | Test results | Disposable test keys only |
| `tools/autosweep-relayer/vercel.json` | — | Serverless deployment config | No secrets |
| `tools/api-key-server/README.md` | — | Optional server setup/operation guide | Names environment variables only; no values |
| `tools/api-key-server/package.json` | — | Package manifest | No secrets |
| `tools/api-key-server/src/hash-key.mjs` | `chk_` key on stdin, optional pepper from environment | Enrolment hash on stdout | Key read from stdin, never echoed or stored; only its hash is printed |
| `tools/api-key-server/src/server.mjs` | HTTP requests, enrolled key hashes and optional pepper from environment | Verify/watch-address responses | Holds key hashes only; never a seed, xpub or private key; presented keys never logged |
| `tools/api-key-server/src/verify.mjs` | Presented `chk_` key, enrolled hashes | Verification result | Hashes compared in constant time; non-key material refused |
| `tools/api-key-server/test/verify.test.mjs` | Fixtures | Test results | Constructed test keys only, never printed |
