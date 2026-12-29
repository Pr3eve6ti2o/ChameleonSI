// Stored-mode scheduling decisions for the auto-sweep relayer.
//
// Original implementation of the aggregation pattern: a confirmed
// payment schedules one sweep after a window (EVM 60 minutes, Tron
// 6 hours by default) so later payments to the same address sweep
// together; dust below a worth floor is dropped before deploy gas
// is spent; a missing price defers instead of misjudging dust; a
// terminally reverted sweep blocks automatic retry until an
// operator requeues it; transient failures back off. The pure
// TypeScript mirror for builder servers is
// apps/web/src/wallet/autosweep-schedule.ts — keep the two in step.

export const SCHEDULE_DEFAULTS = {
  evmDelayMs: 60 * 60 * 1000,
  tronDelayMs: 360 * 60 * 1000,
  retryBackoffMs: 10 * 60 * 1000,
  manualRefreshDelayMs: 60 * 1000,
};

export function recordKey(record) {
  return [
    record.externalId,
    String(record.chainId),
    record.usage ?? 'invoice',
    record.token ? record.token.toLowerCase() : 'native',
  ].join(':');
}

/**
 * One stored record per (externalId, chain, usage, token): native
 * and token balances on one deposit address schedule separately,
 * and replaying a creation returns the existing record.
 */
export function ensureRecord(records, input, nowMs) {
  const key = recordKey(input);
  const existing = records.find((r) => recordKey(r) === key);
  if (existing) return { record: existing, created: false, records: [...records] };
  const record = {
    status: 'waiting',
    dueAtMs: null,
    attempts: 0,
    txs: [],
    ...input,
    updatedAtMs: nowMs,
  };
  return { record, created: true, records: [...records, record] };
}

/**
 * Observe a balance and decide: schedule (first funded sighting),
 * wait (inside the aggregation window), due (sweep now), waiting
 * (zero balance, schedule cleared), delete-dust, defer (price
 * unavailable), skip-disabled (chain auto-collect off; schedule
 * kept for re-enable or manual sweep), blocked-failed.
 */
export function observeBalance(record, balance, nowMs, options = {}) {
  const delayMs = options.delayMs
    ?? (record.family === 'tron' ? SCHEDULE_DEFAULTS.tronDelayMs : SCHEDULE_DEFAULTS.evmDelayMs);
  const backoff = options.retryBackoffMs ?? SCHEDULE_DEFAULTS.retryBackoffMs;
  const updated = { ...record, updatedAtMs: nowMs };
  if (record.status === 'failed') {
    return { action: 'blocked-failed', record: updated };
  }
  if (balance <= 0n) {
    return {
      action: 'waiting',
      record: { ...updated, status: 'waiting', dueAtMs: null },
    };
  }
  if (options.autoCollectEnabled === false) {
    return { action: 'skip-disabled', record: updated };
  }
  const floor = options.minWorthMicroUsd ?? 0n;
  if (floor > 0n) {
    if (options.priceAvailable === false || options.worthMicroUsd == null) {
      return {
        action: 'defer',
        record: { ...updated, status: 'scheduled', dueAtMs: nowMs + backoff },
      };
    }
    if (options.worthMicroUsd < floor) {
      return {
        action: 'delete-dust',
        record: { ...updated, status: 'waiting', dueAtMs: null },
      };
    }
  }
  if (record.dueAtMs == null) {
    // A balance found by reconciliation (missed schedule, late
    // top-up after a sweep) is due now; a fresh payment aggregates.
    const dueAtMs = record.reconcileDue ? nowMs : nowMs + delayMs;
    const scheduled = { ...updated, status: 'scheduled', dueAtMs, reconcileDue: false };
    return { action: dueAtMs <= nowMs ? 'due' : 'scheduled', record: scheduled };
  }
  if (record.dueAtMs <= nowMs) {
    return { action: 'due', record: { ...updated, status: 'scheduled' } };
  }
  return { action: 'wait', record: { ...updated, status: 'scheduled' } };
}

/**
 * Fold a sweep outcome back into the stored record. Invoices are
 * terminal once swept; deposit addresses keep watching for the
 * next payment. A revert is terminal-failed (no automatic retry:
 * a blacklisted token would burn gas every round); other errors
 * back off and retry.
 */
export function applySweepResult(record, result, nowMs, options = {}) {
  const backoff = options.retryBackoffMs ?? SCHEDULE_DEFAULTS.retryBackoffMs;
  const updated = { ...record, updatedAtMs: nowMs };
  if (result.action === 'swept') {
    const txs = [...(record.txs ?? []), ...(result.txs ?? [])];
    if (record.usage === 'deposit') {
      return { ...updated, status: 'waiting', dueAtMs: null, txs, lastError: null };
    }
    return { ...updated, status: 'swept', dueAtMs: null, txs, lastError: null };
  }
  if (result.action === 'partial') {
    return {
      ...updated,
      status: 'scheduled',
      dueAtMs: nowMs + backoff,
      txs: [...(record.txs ?? []), ...(result.txs ?? [])],
      lastError: 'partial sweep; remainder re-scheduled',
    };
  }
  if (result.action === 'error') {
    if (result.revert) {
      return { ...updated, status: 'failed', dueAtMs: null, lastError: result.error };
    }
    return {
      ...updated,
      status: 'scheduled',
      dueAtMs: nowMs + backoff,
      attempts: (record.attempts ?? 0) + 1,
      lastError: result.error,
    };
  }
  if (result.action === 'defer' || result.action === 'skip-no-gas') {
    // Transient resource shortage (Tron energy unknown/insufficient,
    // empty gas wallet): keep the schedule, back off, never mark
    // waiting (which would drop the sweep) or failed.
    return {
      ...updated,
      status: 'scheduled',
      dueAtMs: nowMs + backoff,
      attempts: (record.attempts ?? 0) + 1,
      txs: [...(record.txs ?? []), ...(result.txs ?? [])],
      lastError: result.error ?? result.action,
    };
  }
  if (result.action === 'skip-disabled') {
    return updated;
  }
  if (result.action === 'skip') {
    return { ...updated, status: 'waiting', dueAtMs: null };
  }
  return updated;
}

export function requeueRecord(record, nowMs) {
  if (record.status !== 'failed') return null;
  return {
    ...record, status: 'scheduled', dueAtMs: nowMs, attempts: 0,
    lastError: null, updatedAtMs: nowMs,
  };
}

/** Pull scheduled records to now (deploy confirmed, chain re-enabled). */
export function expediteRecords(records, nowMs, filter = {}) {
  return records.map((r) => {
    if (r.status !== 'scheduled' || r.dueAtMs == null || r.dueAtMs <= nowMs) return r;
    if (filter.chainId !== undefined && String(r.chainId) !== String(filter.chainId)) return r;
    if (filter.address !== undefined
      && r.address.toLowerCase() !== filter.address.toLowerCase()) return r;
    return { ...r, dueAtMs: nowMs, updatedAtMs: nowMs };
  });
}

/**
 * Manual deploy/sweep by the merchant's own wallet: re-read chain
 * state after a settling delay, trusting the chain over the
 * caller's claim. Dedupe per address and normalised deploy hash.
 */
export function addManualRefresh(jobs, { address, deployTxHash = null }, nowMs) {
  const normalised = deployTxHash
    ? `0x${String(deployTxHash).toLowerCase().replace(/^0x/, '')}`
    : null;
  const key = normalised
    ? `manual-refresh:${address.toLowerCase()}:deploy:${normalised}`
    : `manual-refresh:${address.toLowerCase()}`;
  const existing = jobs.find((j) => j.key === key);
  if (existing) return { job: existing, created: false, jobs: [...jobs] };
  const job = {
    key,
    address,
    deployTxHash: normalised,
    dueAtMs: nowMs + SCHEDULE_DEFAULTS.manualRefreshDelayMs,
  };
  return { job, created: true, jobs: [...jobs, job] };
}

/**
 * Gas limit from an estimate: 1.2x buffer, a per-kind floor so a
 * low estimate cannot starve the call, and a ceiling so a wild
 * quote cannot burn the gas wallet. Kinds differ by an order of
 * magnitude: a collect is cheap, deploying a forwarder through
 * the factory needs ~383k gas, and deploying the factory itself
 * (which embeds the forwarder creation code) needs far more — a
 * single 120k/200k fallback under-gassed both deploys. The static
 * fallback is only a last-resort value for direct callers: the
 * relayer itself refuses to broadcast when estimation fails (see
 * Relayer.sendOnce), because a blind under-gassed deploy burns
 * gas and used to mark the invoice terminally failed.
 */
const GAS_KINDS = {
  sweep: { floor: 60_000n, fallback: 200_000n },
  'forwarder-deploy': { floor: 450_000n, fallback: 600_000n },
  'factory-deploy': { floor: 800_000n, fallback: 1_500_000n },
  // Legacy alias: 'deploy' meant the factory deployment (to: null).
  deploy: { floor: 800_000n, fallback: 1_500_000n },
};

export function gasLimitForEstimate(estimate, kind = 'sweep') {
  const { floor, fallback } = GAS_KINDS[kind] ?? GAS_KINDS.sweep;
  if (estimate == null) return fallback;
  const buffered = (BigInt(estimate) * 12n) / 10n;
  const ceiling = 3_000_000n;
  if (buffered < floor) return floor;
  if (buffered > ceiling) return ceiling;
  return buffered;
}

export function isRevertError(error) {
  return /reverted|REVERT/i.test(String(error?.message ?? error));
}
