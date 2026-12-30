import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  addManualRefresh,
  applySweepResult,
  ensureRecord,
  expediteRecords,
  gasLimitForEstimate,
  leaseRecords,
  mergeSweptState,
  observeBalance,
  releaseLease,
  requeueRecord,
} from '../src/schedule.mjs';

const NOW = 1_800_000_000_000;
const ADDR = '0x1111111111111111111111111111111111111111';
const TOKEN = '0x4444444444444444444444444444444444444444';

function record(patch = {}) {
  return {
    externalId: 'order-1', chainId: 84532, family: 'evm', usage: 'invoice',
    token: null, address: ADDR, status: 'waiting', dueAtMs: null,
    attempts: 0, txs: [], updatedAtMs: NOW, ...patch,
  };
}

test('native and token records for one deposit address coexist', () => {
  const a = ensureRecord([], record({ usage: 'deposit', externalId: 'cust-1' }), NOW);
  const b = ensureRecord(a.records, record({ usage: 'deposit', externalId: 'cust-1', token: TOKEN }), NOW);
  assert.equal(b.created, true);
  assert.equal(b.records.length, 2);
  const replay = ensureRecord(b.records, record({ usage: 'deposit', externalId: 'cust-1' }), NOW);
  assert.equal(replay.created, false);
  assert.equal(replay.records.length, 2);
});

test('funded balance schedules after the aggregation window, then is due', () => {
  const first = observeBalance(record(), 100n, NOW, { delayMs: 3_600_000 });
  assert.equal(first.action, 'scheduled');
  assert.equal(first.record.dueAtMs, NOW + 3_600_000);
  const waiting = observeBalance(first.record, 200n, NOW + 1000, { delayMs: 3_600_000 });
  assert.equal(waiting.action, 'wait');
  assert.equal(waiting.record.dueAtMs, NOW + 3_600_000, 'window does not extend');
  const due = observeBalance(waiting.record, 200n, NOW + 3_600_000, { delayMs: 3_600_000 });
  assert.equal(due.action, 'due');
});

test('zero balance clears the schedule; disabled chain keeps it', () => {
  const scheduled = record({ status: 'scheduled', dueAtMs: NOW });
  const zero = observeBalance(scheduled, 0n, NOW, {});
  assert.equal(zero.action, 'waiting');
  assert.equal(zero.record.dueAtMs, null);
  const disabled = observeBalance(scheduled, 100n, NOW, { autoCollectEnabled: false });
  assert.equal(disabled.action, 'skip-disabled');
  assert.equal(disabled.record.status, 'scheduled');
});

test('dust by worth clears the schedule, missing price defers', () => {
  const dust = observeBalance(record(), 100n, NOW, {
    minWorthMicroUsd: 1_000_000n, worthMicroUsd: 10n, priceAvailable: true,
  });
  assert.equal(dust.action, 'delete-dust');
  const noPrice = observeBalance(record(), 100n, NOW, {
    minWorthMicroUsd: 1_000_000n, worthMicroUsd: null, priceAvailable: false,
  });
  assert.equal(noPrice.action, 'defer');
  assert.equal(noPrice.record.dueAtMs, NOW + 600_000);
});

test('sweep results: invoice terminal, deposit keeps watching, revert blocks', () => {
  const swept = applySweepResult(record(), { action: 'swept', txs: ['0xabc'] }, NOW);
  assert.equal(swept.status, 'swept');
  const deposit = applySweepResult(
    record({ usage: 'deposit' }), { action: 'swept', txs: ['0xabc'] }, NOW,
  );
  assert.equal(deposit.status, 'waiting');
  assert.equal(deposit.dueAtMs, null);
  const reverted = applySweepResult(record(), {
    action: 'error', error: 'transaction 0x1 reverted', revert: true,
  }, NOW);
  assert.equal(reverted.status, 'failed');
  assert.equal(observeBalance(reverted, 100n, NOW, {}).action, 'blocked-failed');
  const requeued = requeueRecord(reverted, NOW);
  assert.equal(requeued.status, 'scheduled');
  assert.equal(requeued.dueAtMs, NOW);
  const transient = applySweepResult(record(), { action: 'error', error: 'RPC HTTP 502' }, NOW);
  assert.equal(transient.status, 'scheduled');
  assert.equal(transient.dueAtMs, NOW + 600_000);
  assert.equal(transient.attempts, 1);
});

test('expedite and manual refresh dedupe', () => {
  const future = record({ status: 'scheduled', dueAtMs: NOW + 3_600_000 });
  assert.equal(expediteRecords([future], NOW, { chainId: 84532 })[0].dueAtMs, NOW);
  const a = addManualRefresh([], { address: ADDR, deployTxHash: 'ABCDEF' }, NOW);
  const b = addManualRefresh(a.jobs, { address: ADDR, deployTxHash: '0xabcdef' }, NOW);
  assert.equal(a.created, true);
  assert.equal(b.created, false);
  assert.equal(b.jobs.length, 1);
  assert.equal(a.job.dueAtMs, NOW + 60_000);
});

test('gas limit buffers the estimate with floor, ceiling and fallback', () => {
  assert.equal(gasLimitForEstimate(100_000n), 120_000n);
  assert.equal(gasLimitForEstimate(10_000n), 60_000n);
  assert.equal(gasLimitForEstimate(10_000_000n), 3_000_000n);
  assert.equal(gasLimitForEstimate(null), 200_000n);
  // Deploys need far more than a collect: a forwarder deploy is
  // ~383k gas, the factory deploy more again. The old 120k/200k
  // fallbacks under-gassed both.
  assert.equal(gasLimitForEstimate(null, 'forwarder-deploy'), 600_000n);
  assert.equal(gasLimitForEstimate(null, 'factory-deploy'), 1_500_000n);
  assert.equal(gasLimitForEstimate(null, 'deploy'), 1_500_000n);
  assert.equal(gasLimitForEstimate(100_000n, 'forwarder-deploy'), 450_000n);
  assert.equal(gasLimitForEstimate(382_686n, 'forwarder-deploy'), 459_223n);
  assert.equal(gasLimitForEstimate(100_000n, 'factory-deploy'), 800_000n);
});

test('energy defer and skip-no-gas back off, skip-disabled keeps schedule', () => {
  const due = record({ status: 'scheduled', dueAtMs: NOW });
  const deferred = applySweepResult(due, { action: 'defer', error: 'energy unknown', txs: ['t1'] }, NOW);
  assert.equal(deferred.status, 'scheduled');
  assert.ok(deferred.dueAtMs > NOW);
  assert.deepEqual(deferred.txs, ['t1']);
  const noGas = applySweepResult(due, { action: 'skip-no-gas', error: 'no gas' }, NOW);
  assert.equal(noGas.status, 'scheduled');
  assert.ok(noGas.dueAtMs > NOW);
  const disabled = applySweepResult(due, { action: 'skip-disabled' }, NOW);
  assert.equal(disabled.status, 'scheduled');
  assert.equal(disabled.dueAtMs, NOW);
});

test('N-AS-07: due schedules lease before dispatch, cap and live leases defer', () => {
  const due = (id) => record({
    externalId: id, status: 'scheduled', dueAtMs: NOW,
  });
  const records = [
    due('a'), due('b'),
    record({ externalId: 'future', status: 'scheduled', dueAtMs: NOW + 60_000 }),
    record({ externalId: 'waiting' }),
    { ...due('leased'), leasedUntilMs: NOW + 60_000, leaseId: 'other' },
  ];
  const { records: out, leased } = leaseRecords(records, NOW, { limit: 1 });
  assert.equal(leased.length, 1, 'batch cap leases one');
  assert.equal(leased[0].externalId, 'a');
  assert.ok(leased[0].leasedUntilMs > NOW);
  assert.equal(out[1].leasedUntilMs, undefined, 'beyond cap stays unleased');
  assert.equal(out[2].leasedUntilMs, undefined, 'not due stays unleased');
  assert.equal(out[4].leaseId, 'other', 'live lease is not stolen');
  const released = releaseLease(leased[0]);
  assert.equal(released.leasedUntilMs, undefined);
  assert.equal(released.leaseId, undefined);
  // Expired lease can be reclaimed.
  const expired = leaseRecords(
    [{ ...due('old'), leasedUntilMs: NOW - 1, leaseId: 'stale' }], NOW, {},
  );
  assert.equal(expired.leased.length, 1);
  assert.notEqual(expired.leased[0].leaseId, 'stale');
});

test('N-AS-07: sweep merge keeps invoices created while the sweep ran', () => {
  const sweptRecord = record({ status: 'swept', dueAtMs: null });
  const createdDuring = record({ externalId: 'order-new', address: TOKEN });
  const merged = mergeSweptState(
    { invoices: [record(), createdDuring], manualRefreshJobs: [{ key: 'j' }], disabledChains: [1] },
    { invoices: [sweptRecord], manualRefreshJobs: [], disabledChains: [], reconcileCursor: 3 },
  );
  assert.equal(merged.invoices.length, 2);
  assert.equal(merged.invoices[0].status, 'swept', 'swept record wins by key');
  assert.equal(merged.invoices[1].externalId, 'order-new', 'concurrent creation kept');
  assert.equal(merged.manualRefreshJobs.length, 1);
  assert.deepEqual(merged.disabledChains, [1]);
});

test('N-AS-04/05: already-swept stays terminal, config change blocks', () => {
  const already = applySweepResult(
    record({ status: 'scheduled', dueAtMs: NOW }),
    { action: 'skip-already-swept' }, NOW,
  );
  assert.equal(already.status, 'swept');
  const deposit = applySweepResult(
    record({ usage: 'deposit', status: 'scheduled', dueAtMs: NOW }),
    { action: 'skip-already-swept' }, NOW,
  );
  assert.equal(deposit.status, 'waiting');
  const blocked = applySweepResult(
    record({ status: 'scheduled', dueAtMs: NOW }),
    { action: 'blocked-config-changed', error: 'factory changed' }, NOW,
  );
  assert.equal(blocked.status, 'failed');
  assert.equal(blocked.lastError, 'factory changed');
  assert.equal(requeueRecord(blocked, NOW).status, 'scheduled',
    'operator can requeue after restoring the previous configuration');
});
