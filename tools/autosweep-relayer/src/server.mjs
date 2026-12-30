// HTTP API + poll loop for the auto-sweep relayer (stored mode).
// Run: node src/server.mjs            (API + automatic polling)
//      node src/server.mjs deploy-factory 84532
//
// Stored mode is the merchant mode: invoice/deposit records persist
// in a JSON file, confirmed payments aggregate over a window (EVM
// 60 minutes, Tron 6 hours by default), due sweeps run
// automatically, balances are reconciled so a missed schedule or a
// late top-up never strands funds, and a terminally reverted sweep
// waits for an operator requeue instead of burning gas each poll.
import { createServer } from 'node:http';
import { readFileSync, writeFileSync, renameSync, existsSync } from 'node:fs';
import { apiKeyMatches, isEvmAddress, loadConfig, Relayer } from './relayer.mjs';
import {
  addManualRefresh,
  applySweepResult,
  ensureRecord,
  expediteRecords,
  leaseRecords,
  mergeSweptState,
  observeBalance,
  recordKey,
  releaseLease,
  requeueRecord,
} from './schedule.mjs';
import { TronRelayer, isTronAddress, isZeroOrBurnTronAddress, loadTronConfig } from './tron.mjs';

const config = loadConfig();
const relayer = new Relayer(config);
const tronConfig = loadTronConfig();
const tronRelayer = tronConfig ? new TronRelayer(tronConfig) : null;
const statePath = process.env.AUTOSWEEP_STATE ?? './autosweep-state.json';
const pollMs = Number(process.env.AUTOSWEEP_POLL_MS ?? 30000);

function loadState() {
  if (!existsSync(statePath)) {
    return { invoices: [], manualRefreshJobs: [], disabledChains: [] };
  }
  const parsed = JSON.parse(readFileSync(statePath, 'utf8'));
  if (!parsed || !Array.isArray(parsed.invoices)) {
    throw new Error(`state file ${statePath} is corrupt: expected {"invoices":[...]}`);
  }
  parsed.manualRefreshJobs ??= [];
  parsed.disabledChains ??= [];
  return parsed;
}
function saveState(state) {
  // Write-then-rename: a crash mid-write must not truncate the only
  // copy of the invoice list.
  const tmp = `${statePath}.tmp`;
  writeFileSync(tmp, JSON.stringify(state, null, 2));
  renameSync(tmp, statePath);
}

function isTronChainId(chainId) {
  return typeof chainId === 'string' && chainId.startsWith('tron-');
}

function chainEnabled(state, chainId) {
  if (isTronChainId(chainId)) {
    return !(state.disabledChains ?? []).includes(chainId)
      && (tronRelayer ? tronRelayer.isEnabled() : true);
  }
  return relayer.isChainEnabled(chainId)
    && !(state.disabledChains ?? []).includes(Number(chainId));
}

async function predictFor(chainId, externalId, usage) {
  if (isTronChainId(chainId)) {
    if (!tronRelayer) throw new Error('Tron auto-sweep is not configured');
    if (chainId !== `tron-${tronConfig.network}`) {
      throw new Error(`unsupported Tron network ${chainId}; configured: tron-${tronConfig.network}`);
    }
    return tronRelayer.predictVerified(externalId, usage);
  }
  return relayer.predictAddress(chainId, externalId, usage);
}

async function balanceFor(record, { confirmed = true } = {}) {
  if (record.family === 'tron') {
    return tronRelayer.balanceOf(record.address, record.token);
  }
  return relayer.balanceOf(record.chainId, record.address, record.token, { confirmed });
}

async function sweepRecord(record, state = null) {
  if (record.family === 'tron') {
    if (state && tronRelayer) {
      tronRelayer.setEnabled(!(state.disabledChains ?? []).includes(record.chainId)
        && !(tronConfig.disabled));
    }
    return tronRelayer.sweepInvoice({
      externalId: record.externalId, usage: record.usage, token: record.token,
      address: record.address,
    });
  }
  return relayer.sweepInvoice({
    externalId: record.externalId,
    chainId: record.chainId,
    usage: record.usage,
    token: record.token,
    address: record.address,
  });
}

/**
 * Records are stamped with the factory/destination they were
 * issued under. If the operator later changes either, prediction
 * moves and funds at issued addresses would strand silently —
 * so a mismatch is an explicit blocked state with instructions,
 * never a quiet skip. Legacy records without a stamp are caught
 * by the issued-address check inside sweepInvoice.
 */
function recordConfigMismatch(record) {
  if (!record.factory && !record.destination) return null;
  const current = record.family === 'tron'
    ? (tronConfig ? { factory: tronConfig.factory, destination: tronConfig.destination } : null)
    : { factory: config.factory, destination: config.destination };
  if (!current) {
    return `record was issued under Tron factory ${record.factory} but Tron is no longer configured; funds at ${record.address} are NOT swept — restore the Tron configuration or sweep manually`;
  }
  const same = (a, b) => String(a).toLowerCase() === String(b).toLowerCase();
  if ((record.factory && !same(record.factory, current.factory))
    || (record.destination && !same(record.destination, current.destination))) {
    return `factory or destination changed since ${record.address} was issued `
      + `(issued under factory ${record.factory}, destination ${record.destination}; `
      + `now factory ${current.factory}, destination ${current.destination}); `
      + 'funds at the issued address are NOT swept by this configuration — '
      + 'restore the previous configuration and requeue, or sweep it manually';
  }
  return null;
}

function findRecord(state, { externalId, chainId, usage = 'invoice', token = null }) {
  const key = recordKey({ externalId, chainId, usage, token });
  return state.invoices.find((r) => recordKey(r) === key);
}

async function runStoredSweep(state, nowMs = Date.now()) {
  const results = [];
  // Manual-refresh jobs first: chain truth after a merchant's own
  // deploy/sweep expedites or recreates schedules below.
  const remainingJobs = [];
  for (const job of state.manualRefreshJobs) {
    if (job.dueAtMs > nowMs) {
      remainingJobs.push(job);
      continue;
    }
    try {
      const records = state.invoices.filter(
        (r) => r.address.toLowerCase() === job.address.toLowerCase(),
      );
      for (const record of records) {
        // Head balance, not confirmed: with confirmations set, a
        // confirmed read still shows already-swept money and
        // would reschedule a collect for it.
        const balance = await balanceFor(record, { confirmed: false });
        record.lastBalance = balance.toString();
        if (balance > 0n && (record.status === 'waiting' || record.status === 'swept')) {
          record.status = 'scheduled';
          record.dueAtMs = nowMs;
          record.reconcileDue = true;
        }
      }
      state.invoices = expediteRecords(state.invoices, nowMs, { address: job.address });
      results.push({ action: 'manual-refresh', address: job.address });
    } catch (error) {
      remainingJobs.push({
        ...job,
        dueAtMs: nowMs + 10 * 60 * 1000,
        attempts: (job.attempts ?? 0) + 1,
        lastError: String(error.message ?? error),
      });
    }
  }
  state.manualRefreshJobs = remainingJobs;

  // Reconcile a rotating window of swept invoices: a late top-up
  // after a sweep gets a due-now schedule instead of stranding.
  const swept = state.invoices.filter((r) => r.status === 'swept');
  if (swept.length) {
    const cursor = (state.reconcileCursor ?? 0) % swept.length;
    const window = [...swept.slice(cursor), ...swept.slice(0, cursor)].slice(0, 32);
    state.reconcileCursor = (cursor + window.length) % swept.length;
    // Concurrent reads: one hung chain must not stall the window.
    await Promise.all(window.map(async (record) => {
      try {
        const balance = await balanceFor(record, { confirmed: false });
        record.lastBalance = balance.toString();
        if (balance > 0n) {
          record.status = 'scheduled';
          record.dueAtMs = nowMs;
          record.reconcileDue = true;
        }
      } catch { /* next round retries; balance truth is re-read then */ }
    }));
  }

  // Phase 1: observe balances, chains concurrently (sequential
  // within a chain). One hung chain stalls only its own records;
  // its RPC calls are time-bounded and its schedules stay put.
  const started = Date.now();
  const dueIndexes = [];
  const byChain = new Map();
  state.invoices.forEach((record, index) => {
    const key = String(record.chainId);
    if (!byChain.has(key)) byChain.set(key, []);
    byChain.get(key).push(index);
  });
  await Promise.all([...byChain.values()].map(async (indexes) => {
    for (const i of indexes) {
      const record = state.invoices[i];
      const mismatch = recordConfigMismatch(record);
      if (mismatch && record.status !== 'swept') {
        state.invoices[i] = applySweepResult(record, {
          action: 'blocked-config-changed', error: mismatch,
        }, nowMs);
        results.push({
          externalId: record.externalId, chainId: record.chainId,
          address: record.address, action: 'blocked-config-changed', error: mismatch,
        });
        continue;
      }
      if (record.status === 'swept' || record.status === 'failed') {
        if (record.status === 'failed') {
          results.push({
            externalId: record.externalId, chainId: record.chainId,
            action: 'blocked-failed', error: record.lastError ?? 'sweep failed; requeue manually',
          });
        }
        continue;
      }
      let balance;
      try {
        balance = await balanceFor(record);
      } catch (error) {
        // Balance refresh failure defers; it never deletes a schedule.
        const deferred = applySweepResult(record, {
          action: 'error', error: String(error.message ?? error),
        }, nowMs);
        state.invoices[i] = deferred;
        results.push({
          externalId: record.externalId, chainId: record.chainId,
          action: 'defer', error: deferred.lastError,
        });
        continue;
      }
      record.lastBalance = balance.toString();
      const observed = observeBalance(record, balance, nowMs, {
        delayMs: record.family === 'tron' ? config.tronCollectDelayMs : config.collectDelayMs,
        autoCollectEnabled: chainEnabled(state, record.chainId),
        minWorthMicroUsd: config.minWorthMicroUsd,
        worthMicroUsd: record.worthMicroUsd != null ? BigInt(record.worthMicroUsd) : null,
        priceAvailable: record.worthMicroUsd != null,
      });
      state.invoices[i] = observed.record;
      if (observed.action !== 'due') {
        results.push({
          externalId: record.externalId, chainId: record.chainId,
          address: record.address, balance: balance.toString(),
          action: observed.action, dueAtMs: observed.record.dueAtMs,
        });
        continue;
      }
      dueIndexes.push(i);
    }
  }));

  // Phase 2: lease due schedules before any sweep RPC, capped at
  // 64 per run. Leased records are claimed by this dispatch;
  // due records beyond the cap (or under a live lease from a
  // crashed run) defer explicitly, never silently.
  const { records: leasedRecords, leased } = leaseRecords(state.invoices, nowMs, { limit: 64 });
  state.invoices = leasedRecords;
  const leasedKeys = new Set(leased.map((r) => recordKey(r)));
  for (const i of dueIndexes) {
    const record = state.invoices[i];
    if (!leasedKeys.has(recordKey(record))) {
      results.push({
        externalId: record.externalId, chainId: record.chainId,
        action: 'deferred', error: 'batch cap or live lease; next run',
      });
    }
  }

  // Phase 3: dispatch leased sweeps, chains concurrently,
  // sequential within a chain (nonce order). A hung chain burns
  // its own time budget and defers its remainder; other chains
  // sweep meanwhile. Leases are released on every outcome.
  const dispatchByChain = new Map();
  for (const record of leased) {
    const key = String(record.chainId);
    if (!dispatchByChain.has(key)) dispatchByChain.set(key, []);
    dispatchByChain.get(key).push(record);
  }
  await Promise.all([...dispatchByChain.values()].map(async (records) => {
    for (const [position, leasedRecord] of records.entries()) {
      const index = state.invoices.findIndex((r) => recordKey(r) === recordKey(leasedRecord));
      if (position > 0 && Date.now() - started > 40_000) {
        state.invoices[index] = releaseLease(state.invoices[index]);
        results.push({
          externalId: leasedRecord.externalId, chainId: leasedRecord.chainId,
          action: 'deferred', error: 'time budget reached; next run',
        });
        continue;
      }
      let result;
      try {
        result = await sweepRecord(leasedRecord, state);
      } catch (error) {
        result = {
          externalId: leasedRecord.externalId, chainId: leasedRecord.chainId,
          action: error.code === 'CONFIG_CHANGED_STRANDED'
            ? 'blocked-config-changed' : 'error',
          error: String(error.message ?? error),
          revert: Boolean(error.revert),
        };
      }
      state.invoices[index] = releaseLease(
        applySweepResult(leasedRecord, result, nowMs),
      );
      results.push(result);
    }
  }));
  return results;
}

async function handleInner(method, rawPath, body, headers) {
  const url = new URL(rawPath, 'http://x');
  const path = url.pathname;
  const authed = apiKeyMatches(config.apiKey, headers['x-api-key']);
  if (method === 'GET' && path === '/health') {
    return {
      status: 200,
      body: {
        ok: true,
        relayer: config.relayer,
        chains: Object.keys(config.chains).map(Number),
        tron: tronConfig ? `tron-${tronConfig.network}` : null,
      },
    };
  }
  if (!authed) return { status: 401, body: { error: 'missing or wrong x-api-key' } };

  if (method === 'POST' && path === '/invoices') {
    const {
      externalId, chainId, token = null, usage = 'invoice',
      predeploy = false, worthMicroUsd = null,
    } = body ?? {};
    if (typeof externalId !== 'string' || externalId.trim() === '' || externalId.length > 128) {
      return { status: 400, body: { error: 'externalId must be a string of 1..128 characters' } };
    }
    if (usage !== 'invoice' && usage !== 'deposit') {
      return { status: 400, body: { error: "usage must be 'invoice' or 'deposit'" } };
    }
    if (usage === 'invoice' && externalId.startsWith('deposit:')) {
      // Would hash the same salt string as that deposit customer.
      return { status: 400, body: { error: "invoice externalId must not start with 'deposit:' (reserved for deposit addresses)" } };
    }
    const tron = isTronChainId(chainId);
    if (tron && !tronRelayer) {
      return { status: 400, body: { error: 'Tron auto-sweep is not configured' } };
    }
    if (!tron && !config.chains[Number(chainId)]) {
      return { status: 400, body: { error: `unsupported chain ${chainId}; configured: ${Object.keys(config.chains).join(', ')}` } };
    }
    if (token !== null && !(tron ? (isTronAddress(token) && !isZeroOrBurnTronAddress(token)) : isEvmAddress(token))) {
      return { status: 400, body: { error: tron ? 'token must be a TRC-20 address or null' : 'token must be an ERC-20 address or null' } };
    }
    if (worthMicroUsd !== null && !/^(0|[1-9][0-9]*)$/.test(String(worthMicroUsd))) {
      return { status: 400, body: { error: 'worthMicroUsd must be a non-negative integer string' } };
    }
    // Prediction (and optional pre-deploy) happen outside the
    // state lock and outside the sweep queue: a hung chain must
    // not stall invoice creation on other chains, and a long
    // sweep must not stall creation at all. Only the short
    // load-insert-save is serialised.
    const existingReply = () => withStateLock(() => {
      const state = loadState();
      const existing = findRecord(state, { externalId, chainId, usage, token });
      if (!existing) return null;
      const mismatch = recordConfigMismatch(existing);
      if (mismatch) return { status: 409, body: { error: mismatch, record: existing } };
      if (worthMicroUsd !== null) {
        existing.worthMicroUsd = String(worthMicroUsd);
        saveState(state);
      }
      return { status: 200, body: existing };
    });
    const replay = await existingReply();
    if (replay) return replay;
    const address = await predictFor(chainId, externalId, usage);
    const nowMs = Date.now();
    let deployed = null;
    // EVM native forwarders pre-deploy before the address is
    // shown, when the operator opts in. Detection is balance
    // polling either way; this relayer does not subscribe to
    // the forwarder's NativeReceived log.
    if (!tron && token === null && (predeploy || config.predeployNative)
      && chainEnabled(loadState(), chainId)) {
      deployed = await relayer.ensureDeployed(chainId, externalId, usage);
    }
    return withStateLock(() => {
      const state = loadState();
      const existing = findRecord(state, { externalId, chainId, usage, token });
      if (existing) {
        const mismatch = recordConfigMismatch(existing);
        if (mismatch) return { status: 409, body: { error: mismatch, record: existing } };
        return { status: 200, body: existing };
      }
      const { record, records } = ensureRecord(state.invoices, {
        externalId,
        chainId: tron ? chainId : Number(chainId),
        family: tron ? 'tron' : 'evm',
        usage,
        token,
        address,
        // Stamp the issuing configuration so a later factory or
        // destination change blocks loudly instead of stranding
        // funds at this address silently.
        factory: tron ? tronConfig.factory : config.factory,
        destination: tron ? tronConfig.destination : config.destination,
        worthMicroUsd: worthMicroUsd === null ? null : String(worthMicroUsd),
      }, nowMs);
      state.invoices = records;
      if (deployed) {
        record.deployed = true;
        if (BigInt(deployed.initialNativeBalance) > 0n) {
          record.status = 'scheduled';
          record.dueAtMs = nowMs;
          record.reconcileDue = true;
        }
      }
      saveState(state);
      return { status: 201, body: record };
    });
  }

  if (method === 'GET' && path === '/invoices') {
    return { status: 200, body: { invoices: loadState().invoices } };
  }

  if (method === 'GET' && path === '/balances/summary') {
    const state = loadState();
    const funded = state.invoices.filter(
      (r) => r.lastBalance != null && BigInt(r.lastBalance) > 0n && r.status !== 'swept',
    );
    const manual = funded.filter((r) => !chainEnabled(state, r.chainId));
    const worth = (rows) => rows.reduce(
      (sum, r) => sum + (r.worthMicroUsd != null ? BigInt(r.worthMicroUsd) : 0n), 0n,
    ).toString();
    return {
      status: 200,
      body: {
        count: funded.length,
        totalWorthMicroUsd: worth(funded),
        manualCount: manual.length,
        manualTotalWorthMicroUsd: worth(manual),
      },
    };
  }

  if (method === 'GET' && path === '/gas') {
    const evm = {};
    for (const chainId of Object.keys(config.chains)) {
      try {
        evm[chainId] = (await relayer.relayerBalance(chainId)).toString();
      } catch (error) {
        evm[chainId] = { error: String(error.message ?? error) };
      }
    }
    return {
      status: 200,
      body: {
        relayer: config.relayer,
        evm,
        tron: tronRelayer
          ? {
            relayer: tronConfig.relayer,
            balanceSun: (await tronRelayer.relayerBalance()).toString(),
            availableEnergy: await tronRelayer.availableEnergy(),
          }
          : null,
      },
    };
  }

  if (method === 'GET' && path === '/manual-args') {
    const externalId = url.searchParams.get('externalId') ?? '';
    const chainIdRaw = url.searchParams.get('chainId') ?? '';
    const usage = url.searchParams.get('usage') ?? 'invoice';
    const token = url.searchParams.get('token');
    if (!externalId || !chainIdRaw) {
      return { status: 400, body: { error: 'externalId and chainId are required' } };
    }
    if (isTronChainId(chainIdRaw)) {
      if (!tronRelayer) return { status: 400, body: { error: 'Tron auto-sweep is not configured' } };
      if (token !== null && (!isTronAddress(token) || isZeroOrBurnTronAddress(token))) {
        return { status: 400, body: { error: 'token must be a TRC-20 address or null' } };
      }
      const address = await tronRelayer.predictVerified(externalId, usage);
      return {
        status: 200,
        body: {
          externalId, usage, chainId: chainIdRaw, address,
          factory: tronConfig.factory,
          destination: tronConfig.destination,
          token: token ?? null,
          isDeployed: await tronRelayer.isDeployed(address),
          balance: (await tronRelayer.balanceOf(address, token)).toString(),
          autoCollectEnabled: chainEnabled(loadState(), chainIdRaw),
        },
      };
    }
    return {
      status: 200,
      body: await relayer.manualArgs(Number(chainIdRaw), externalId, { usage, token }),
    };
  }

  if (method === 'POST' && path === '/requeue') {
    const { externalId, chainId, usage = 'invoice', token = null } = body ?? {};
    const state = loadState();
    const record = findRecord(state, { externalId, chainId, usage, token });
    if (!record) return { status: 404, body: { error: 'record not found' } };
    const requeued = requeueRecord(record, Date.now());
    if (!requeued) return { status: 409, body: { error: 'only a failed sweep can be requeued' } };
    state.invoices = state.invoices.map((r) => (r === record ? requeued : r));
    saveState(state);
    return { status: 200, body: requeued };
  }

  if (method === 'POST' && path === '/chains') {
    const { chainId, enabled } = body ?? {};
    if (chainId === undefined || typeof enabled !== 'boolean') {
      return { status: 400, body: { error: 'chainId and enabled (boolean) are required' } };
    }
    const state = loadState();
    const key = isTronChainId(chainId) ? chainId : Number(chainId);
    state.disabledChains = (state.disabledChains ?? []).filter((c) => c !== key);
    if (!enabled) state.disabledChains.push(key);
    if (!isTronChainId(chainId)) relayer.setChainEnabled(chainId, enabled);
    else if (tronRelayer) tronRelayer.setEnabled(enabled && !tronConfig.disabled);
    let expedited = 0;
    if (enabled) {
      const before = state.invoices.map((r) => r.dueAtMs);
      state.invoices = expediteRecords(state.invoices, Date.now(), { chainId: key });
      expedited = state.invoices.filter((r, i) => r.dueAtMs !== before[i]).length;
    }
    saveState(state);
    return { status: 200, body: { chainId: key, enabled, expedited } };
  }

  if (method === 'POST' && path === '/manual-refresh') {
    const {
      externalId, chainId, usage = 'invoice', token = null,
      address: suppliedAddress = null, deployTxHash = null,
    } = body ?? {};
    if (deployTxHash !== null && !/^(0x)?[0-9a-fA-F]{64}$/.test(deployTxHash)) {
      return { status: 400, body: { error: 'deployTxHash must be 32 bytes hex' } };
    }
    const state = loadState();
    const record = externalId
      ? findRecord(state, { externalId, chainId, usage, token })
      : null;
    const address = record?.address ?? suppliedAddress;
    if (!address) return { status: 404, body: { error: 'record not found; supply externalId/chainId or address' } };
    const { job, created, jobs } = addManualRefresh(
      state.manualRefreshJobs, { address, deployTxHash }, Date.now(),
    );
    state.manualRefreshJobs = jobs;
    saveState(state);
    return { status: 202, body: { scheduled: true, created, job } };
  }

  // Stateless sweep: caller supplies the invoice list (Vercel mode)
  // and controls timing; or omit it for the stored schedule run.
  if (method === 'POST' && path === '/sweep') {
    const supplied = Array.isArray(body?.invoices) ? body.invoices : null;
    if (supplied) {
      // Stateless callers must not bypass a disabled chain: apply
      // persisted disables (and the env-level Tron disable) here
      // exactly as the stored run does.
      const state = loadState();
      for (const chainId of state.disabledChains ?? []) {
        if (!isTronChainId(chainId)) relayer.setChainEnabled(chainId, false);
      }
      if (tronRelayer) {
        tronRelayer.setEnabled(!(state.disabledChains ?? []).includes(`tron-${tronConfig.network}`)
          && !tronConfig.disabled);
      }
      // Chains concurrently (EVM batch internally per-chain
      // parallel, Tron sequential on its one chain, the two
      // families in parallel): a hung chain must not stall
      // sweeps on every other network. Input order is kept.
      const batch = supplied.slice(0, 64);
      const results = new Array(supplied.length);
      supplied.slice(64).forEach((invoice, i) => {
        results[64 + i] = {
          externalId: invoice.externalId, chainId: invoice.chainId,
          action: 'deferred', error: 'batch cap 64 reached; next run',
        };
      });
      const evmIndexes = batch
        .map((invoice, i) => [invoice, i])
        .filter(([invoice]) => !isTronChainId(invoice.chainId));
      const tronIndexes = batch
        .map((invoice, i) => [invoice, i])
        .filter(([invoice]) => isTronChainId(invoice.chainId));
      await Promise.all([
        (async () => {
          const evmResults = await relayer.sweepAll(evmIndexes.map(([invoice]) => invoice));
          evmIndexes.forEach(([, i], position) => { results[i] = evmResults[position]; });
        })(),
        (async () => {
          for (const [invoice, i] of tronIndexes) {
            try {
              if (!tronRelayer) throw new Error('Tron auto-sweep is not configured');
              results[i] = await tronRelayer.sweepInvoice(invoice);
            } catch (error) {
              results[i] = {
                externalId: invoice.externalId, chainId: invoice.chainId,
                action: 'error',
                error: String(error.message ?? error),
                revert: Boolean(error.revert),
              };
            }
          }
        })(),
      ]);
      return { status: 200, body: { results } };
    }
    const state = loadState();
    // Honour persisted chain disables after a restart.
    for (const chainId of state.disabledChains ?? []) {
      if (!isTronChainId(chainId)) relayer.setChainEnabled(chainId, false);
    }
    const results = await runStoredSweep(state);
    // The sweep did not hold the request queue, so invoices may
    // have been created (or chains toggled) while it ran: merge
    // swept records into current state instead of overwriting it.
    await withStateLock(() => {
      saveState(mergeSweptState(loadState(), state));
    });
    return { status: 200, body: { results } };
  }

  return { status: 404, body: { error: 'not found' } };
}

// Concurrency, split by what actually needs serialising:
// - Sweeps serialise with each other (poll loop vs manual /sweep
//   must never sweep the same invoice twice in parallel), but a
//   sweep — including one stuck on a hung chain — never blocks
//   invoice creation, health or reads.
// - Short state-file mutations serialise through withStateLock;
//   invoice prediction runs outside it, and a finished sweep
//   merges into current state (mergeSweptState) instead of
//   overwriting records created while it ran.
// - Remaining operator mutations (requeue/chains/manual-refresh)
//   keep a small serial queue of their own.
let sweepQueue = Promise.resolve();
let operatorQueue = Promise.resolve();
let stateQueue = Promise.resolve();
function withStateLock(fn) {
  const run = stateQueue.then(fn);
  stateQueue = run.catch(() => {});
  return run;
}
export function handle(method, path, body, headers) {
  const pathname = new URL(path, 'http://x').pathname;
  if (method === 'POST' && pathname === '/sweep') {
    const run = sweepQueue.then(() => handleInner(method, path, body, headers));
    sweepQueue = run.catch(() => {});
    return run;
  }
  if (method === 'POST' && pathname !== '/invoices') {
    const run = operatorQueue.then(() => handleInner(method, path, body, headers));
    operatorQueue = run.catch(() => {});
    return run;
  }
  return handleInner(method, path, body, headers);
}

/**
 * One HTTP request, fully guarded. The API key is checked before
 * the body is read (only /health is public), and the whole handler
 * — body read included — is inside try/catch: an unauthenticated
 * client that aborts mid-body used to kill the process with an
 * uncaught 'aborted' (ECONNRESET) error and stop all sweeps.
 */
export async function serveRequest(req, res) {
  const send = (status, out) => {
    if (res.writableEnded || res.destroyed) return;
    try {
      res.writeHead(status, { 'content-type': 'application/json' });
      res.end(JSON.stringify(out));
    } catch { /* client already gone */ }
  };
  // A reset socket must never surface as an uncaught exception.
  req.on('error', () => {});
  res.on('error', () => {});
  try {
    const path = new URL(req.url ?? '/', 'http://x').pathname;
    const isHealth = req.method === 'GET' && path === '/health';
    if (!isHealth && !apiKeyMatches(config.apiKey, req.headers['x-api-key'])) {
      req.resume();
      send(401, { error: 'missing or wrong x-api-key' });
      return;
    }
    let body = null;
    if (req.method !== 'GET' && req.method !== 'HEAD') {
      const chunks = [];
      let size = 0;
      for await (const chunk of req) {
        size += chunk.length;
        if (size > 1_000_000) {
          send(413, { error: 'request body too large' });
          req.destroy();
          return;
        }
        chunks.push(chunk);
      }
      try { body = chunks.length ? JSON.parse(Buffer.concat(chunks).toString()) : null; } catch { /* handled below */ }
    }
    const { status, body: out } = await handle(req.method, req.url, body, req.headers);
    send(status, out);
  } catch (error) {
    // Aborted/reset requests have nobody left to answer; anything
    // else is a plain 500. Neither may take the process down.
    const aborted = error?.code === 'ECONNRESET'
      || /aborted/i.test(String(error?.message ?? error));
    if (aborted || req.destroyed || res.destroyed) {
      res.destroy();
      return;
    }
    send(500, { error: String(error.message ?? error) });
  }
}

export function createRelayerServer() {
  const server = createServer(serveRequest);
  server.headersTimeout = 15_000;
  server.requestTimeout = 60_000;
  server.keepAliveTimeout = 5_000;
  return server;
}

if (process.argv[2] === 'deploy-factory') {
  const chainId = Number(process.argv[3]);
  if (!chainId) throw new Error('usage: node src/server.mjs deploy-factory <chainId>');
  const result = await relayer.deployFactory(chainId);
  console.log(JSON.stringify(result));
} else if (import.meta.url === `file://${process.argv[1]}`) {
  const port = Number(process.env.PORT ?? 8787);
  // Localhost by default, as the README has always advised; set
  // HOST (or AUTOSWEEP_HOST) explicitly to listen wider, e.g.
  // behind a reverse proxy on a private network.
  const host = process.env.HOST ?? process.env.AUTOSWEEP_HOST ?? '127.0.0.1';
  createRelayerServer().listen(port, host, () => console.log(`autosweep relayer on ${host}:${port}, chains ${Object.keys(config.chains).join(',')}${tronConfig ? `, tron-${tronConfig.network}` : ''}`));

  // Automatic sweeping: poll stored records, aggregate, sweep due.
  // A sweep slower than the poll interval must not queue up
  // redundant runs behind itself.
  let polling = false;
  setInterval(async () => {
    if (polling) return;
    polling = true;
    try {
      const { body } = await handle('POST', '/sweep', null, { 'x-api-key': config.apiKey });
      const swept = body.results.filter((r) => r.action === 'swept').length;
      if (swept) console.log(`swept ${swept} invoice(s)`);
    } catch (error) {
      console.error('poll failed:', error.message);
    } finally {
      polling = false;
    }
  }, pollMs);
}
