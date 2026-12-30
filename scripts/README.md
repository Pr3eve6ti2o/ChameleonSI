# `scripts/`

Build, test and validation entry points for the repo: the wallet builder pipeline, the registry validator, the doc/AI-entry generators, and the gates CI runs. 68 tracked files: this README, 50 build/gate/generator scripts, 8 test files, 2 files under `generate-templates/`, and 7 JSON data files (`secret-history-baseline.json`, `dependency-allowlist.json`, `mcp-allowlist.json`, `unused-baseline.json`, `mock-scenarios.json`, `preview-config.json`, `test-vector-pack.json`).
Build, test and validation entry points for the repo: the wallet builder pipeline, the registry validator, the doc/AI-entry generators, and the gates CI runs. 70 tracked files: this README, 51 build/gate/generator scripts, 8 test files, 2 files under `generate-templates/`, and 8 JSON data files (`secret-history-baseline.json`, `dependency-allowlist.json`, `mcp-allowlist.json`, `unused-baseline.json`, `mock-scenarios.json`, `preview-config.json`, `test-vector-pack.json`, `faucet-directory.json`).

Builder pipeline:

- `build-wallet.mjs` — one prompt: classify → generate → verify → report.
- `build-platforms.mjs`, `generate-project.mjs` — platform builds; scaffold `generated/<profile-id>`.
- `classify-request.mjs`, `plan-build.mjs`, `request-safety.mjs`, `gate-verdict.mjs`, `build-verdict.mjs` — request classification, planning and verdicts.

Gates and checks (see `docs/DOCUMENTATION.md` and `CONTRIBUTING.md` for the conventions):

- `validate-registry.mjs` — registry JSON against schemas + cross-checks; prints `OK: 10 files, 158 entries validated`.
- `quality-gates.mjs` — the web quality gates.
- `check-wallet-cycles.mjs` — import-graph cycles + layer rules for `apps/web/src`.
- `secret-scan.mjs` — no secrets in the staged diff; `secret-scan-history.mjs` — the same over history (main plus gh-pages, A-SC3), against `secret-history-baseline.json`.
- `check-live-claim.mjs` — no present-tense live-build claim carries a stale build hash, and the README keeps its unpinned live claim.
- `check-guide-citations.mjs` — `file:line` citations in the spec resolve and are in range; drifted/absent counts warn.
- `check-doc-manifest.mjs` — ADR/toolchain claims match `apps/web/package.json`.
- `check-capability-claims.mjs` — capability counts re-derived from the registry; the barred claim stays absent.
- `check-external-links.mjs` — external documentation links (weekly workflow; internal links are `tools/check-links.py`).
- `probe-endpoints.mjs` — scheduled registry RPC liveness + CORS probe; EVM endpoints must answer `eth_chainId` for their registry chain.
- `check-live-prices.mjs`, `check-lockfiles.mjs`, `check-pinned-dependencies.js` — price-feed, lockfile and pinned-dependency checks.
- `check-notices.mjs`, `check-captcha-licences.mjs` — third-party notices shipped; vendored captcha licence texts present and recorded.
- `check-docs-drift.mjs` — scripts, workflows and `npm run` references stay documented (DEV-35).
- `check-dependency-allowlist.mjs` — direct dependencies stay on the reviewed allow-list in `dependency-allowlist.json` (F127).
- `check-mcp-config.mjs` — committed MCP servers stay on the allow-list in `mcp-allowlist.json`, pinned and non-signing (F140).
- `check-security-txt.mjs` — deployed `security.txt` fields and expiry horizon (OPS-17).
- `check-fork-upstream.mjs` — vendored bigint-buffer fork re-review when upstream moves (A-SC22; weekly audit, `--offline` for manifest only).
- `check-ci-tool-installs.mjs` — every CI tool install is hash-locked or checksum-verified (A-SC11).
- `check-captcha-vendor-pins.mjs` — captcha vendored files match their SHA-256 pins in `captcha/vendors-manifest.json` (A-SC21).
- `check-android-allowlist.mjs`, `check-version-skew.mjs`, `check-wallet-core-disposal.mjs` — Android manifest allowlist, qualified pin set, Wallet Core disposal.
- `check-mock-scenarios.mjs` — every mocked-network host in the E2E fixture is listed in `mock-scenarios.json` with priced/unpriced price profiles (DEV-08/DEV-09).
- `check-preview-config.mjs` — every build-time `VITE_` variable is classified in `preview-config.json` and documented in `apps/web/.env.example`; preview-only flags stay unset in tracked env files (DEV-37).
- `check-test-vector-pack.mjs` — derivation/parser vector files pinned by SHA-256 in `test-vector-pack.json`; a vector edit needs a manifest update in the same change (F129).
- `build-version-stamp.mjs` — writes `dist/build-version.json` (package version + commit, no timestamp) during the web build (DEV-32).
- `publish-gate.mjs` — the fail-closed publish gate.
- `verify-token-bitget.mjs` — Bitget token verification.
- `report-unused.mjs` — unused-dependency and dead-code report for the root and web packages; `--check` gates against `unused-baseline.json` (DEV-21).
- `lockfile-digest.mjs` — package-level review digest of lockfile changes against a git ref (DEV-38).
- `build-hashes.mjs` — deterministic SHA-256 manifest of a built directory, with `--verify` (F134).
- `check-workflows.mjs` — GitHub Actions hygiene: SHA-pinned actions, read-only permissions, pinned runners, job timeouts (GD-20).
- `check-fixtures.mjs` — E2E manifest against the spec files on disk, mocked-by-default network fixtures, fixture-oracle vectors shape (DEV-12).
- `check-devcontainer.mjs` — the devcontainer matches the Node/Python pins and runs the repo setup (GD-24).

Local setup:

- `doctor.mjs` — environment doctor against `engines`/`.nvmrc` and the committed lockfiles; `--setup` is the one-command install (`npm run setup`), `--dry-run` prints the plan (GD-25).
- `pre-commit.mjs` — fast staged-file checks (forbidden paths, secret scan, JSON/syntax, scoped checkers); `--install` writes the git hook, only when asked (DEV-23).
- `coverage-report.mjs` — coverage report with a changed-file view: Node built-in coverage table or Istanbul `coverage-final.json` in, changed source files missing from coverage named, `--min-line` gate (DEV-22; `npm run coverage:changed`).
- `test-timing-report.mjs` — slowest tests, latest-run failures and flaky tests (pass + fail across runs) from JUnit XML reports (DEV-36; `npm run test:timing`).
- `check-faucet-directory.mjs` — devnet faucet directory in `faucet-directory.json` bound to the registry testnets; `--chain <id>` looks one network up (DEV-01).
- `rpc-fault-proxy.mjs` — loopback RPC fault-injection proxy for local development: delay, HTTP 500/429, malformed JSON, JSON-RPC error or dropped connection, deterministically every Nth request (DEV-10).
- `fixture-tool.mjs` — fixture sanitisation (keys, Bearer tokens and URL query secrets redacted), validation and loopback replay of recorded RPC exchanges (DEV-11).
- `support-bundle.mjs` — privacy-safe support bundle export: allow-listed versions, manifest hashes and environment presence only, never values or wallet data (DEV-15).

Generators:

- `generate-llms-txt.mjs` — generates `apps/web/public/llms.txt` + `llms-full.txt`; `--check` is the freshness gate (never hand-edit the generated files).
- `generate-sbom.mjs` — CycloneDX bill of materials from the committed lockfiles; fails if a component has no recorded licence.
- `generate-bundled-notices.mjs` — bundled-dependency notices shipped in the published site (A-SC30); `--check` is the freshness gate.
- `generate-capability-matrix.mjs` — per-chain capability matrix (`docs/CAPABILITY-MATRIX.md`) from `registry/capabilities.json`; `--check` is the freshness gate (DEV-19).
- `generate-changelog.mjs` — grouped changelog draft for a commit range, for hand-finishing into `CHANGELOG.md`; never edits the changelog itself (DEV-33; `npm run changelog:generate`).
- `generate-templates/` — template generation.

Tests in this directory: `build-wallet.test.mjs`, `plan-build.test.mjs`, `validate-registry.test.mjs`, `verify-token-bitget.test.mjs`, `probe-endpoints.test.mjs`, `publish-gate.test.mjs`, `check-wallet-core-disposal.test.mjs`, `crypto-architecture.test.js`. scripts/setup.mjs and scripts/run-test-suites.mjs no longer exist (removed 2026-12-02 as dead code).
