import { describe, expect, it } from 'vitest';
import {
  AUTOSWEEP_DEFAULTS,
  collectTokenForAsset,
  ensurePendingSchedule,
  evaluateDueSchedule,
  expediteSchedules,
  manualRefreshJob,
  planDispatch,
  reconcileBalanceGaps,
  requeueFailedSchedule,
  shouldPredeployForwarder,
  type SweepSchedule,
} from './autosweep-schedule';

const NOW = 1_800_000_000_000;
const FORWARDER = '0x1111111111111111111111111111111111111111';
const TOKEN = '0x4444444444444444444444444444444444444444';

function schedule(patch: Partial<SweepSchedule> = {}): SweepSchedule {
  return {
    id: 's1',
    chainId: '84532',
    family: 'evm',
    usage: 'invoice',
    forwarder: FORWARDER,
    token: TOKEN,
    state: 'pending',
    dueAtMs: NOW,
    createdAtMs: NOW - 1000,
    attempts: 0,
    ...patch,
  };
}

describe('aggregation schedules', () => {
  it('defaults to a 60 minute EVM window, 6 hour Tron window, $1 floor', () => {
    expect(AUTOSWEEP_DEFAULTS.evmDelayMs).toBe(60 * 60 * 1000);
    expect(AUTOSWEEP_DEFAULTS.tronDelayMs).toBe(360 * 60 * 1000);
    expect(AUTOSWEEP_DEFAULTS.minWorthMicroUsd).toBe(1_000_000n);
    expect(AUTOSWEEP_DEFAULTS.retryBackoffMs).toBe(10 * 60 * 1000);
  });

  it('one pending schedule per forwarder/token aggregates later payments', () => {
    const first = ensurePendingSchedule([], {
      chainId: '84532', family: 'evm', usage: 'deposit',
      forwarder: FORWARDER, token: TOKEN,
    }, NOW);
    expect(first.created).toBe(true);
    expect(first.schedule.dueAtMs).toBe(NOW + AUTOSWEEP_DEFAULTS.evmDelayMs);
    const second = ensurePendingSchedule(first.schedules, {
      chainId: '84532', family: 'evm', usage: 'deposit',
      forwarder: FORWARDER.toUpperCase().replace('0X', '0x'), token: TOKEN,
    }, NOW + 30 * 60 * 1000);
    expect(second.created).toBe(false);
    expect(second.schedule.dueAtMs).toBe(first.schedule.dueAtMs);
    expect(second.schedules).toHaveLength(1);
    // Native and token on the same deposit address schedule separately.
    const native = ensurePendingSchedule(second.schedules, {
      chainId: '84532', family: 'evm', usage: 'deposit',
      forwarder: FORWARDER, token: null,
    }, NOW);
    expect(native.created).toBe(true);
    expect(native.schedules).toHaveLength(2);
  });

  it('a bound schedule does not block the next aggregation window', () => {
    const bound = schedule({ state: 'bound' });
    const next = ensurePendingSchedule([bound], {
      chainId: '84532', family: 'evm', usage: 'invoice',
      forwarder: FORWARDER, token: TOKEN,
    }, NOW);
    expect(next.created).toBe(true);
    expect(next.schedules).toHaveLength(2);
  });

  it('Tron schedules use the longer default window', () => {
    const r = ensurePendingSchedule([], {
      chainId: 'tron-nile', family: 'tron', usage: 'deposit',
      forwarder: 'TExampleForwarderAddress1111111111', token: null,
    }, NOW);
    expect(r.schedule.dueAtMs).toBe(NOW + AUTOSWEEP_DEFAULTS.tronDelayMs);
  });
});

describe('due evaluation order', () => {
  const funded = {
    balance: 100n, worthMicroUsd: 5_000_000n, priceAvailable: true,
    deployed: true, autoCollectEnabled: true, balanceRefreshOk: true,
  };

  it('disabled chain keeps the schedule and never deploys or sweeps', () => {
    const r = evaluateDueSchedule(schedule(), { ...funded, autoCollectEnabled: false, deployed: false }, NOW);
    expect(r.action).toBe('skip-disabled');
    expect(r.schedule?.state).toBe('pending');
    expect(r.schedule?.dueAtMs).toBe(NOW + AUTOSWEEP_DEFAULTS.retryBackoffMs);
  });

  it('balance refresh failure defers instead of deleting', () => {
    const r = evaluateDueSchedule(schedule(), { ...funded, balanceRefreshOk: false }, NOW);
    expect(r.action).toBe('defer');
    expect(r.schedule).not.toBeNull();
  });

  it('zero balance deletes the pending schedule', () => {
    const r = evaluateDueSchedule(schedule(), { ...funded, balance: 0n }, NOW);
    expect(r.action).toBe('delete-zero');
    expect(r.schedule).toBeNull();
  });

  it('dust below the worth floor is dropped before any deploy gas', () => {
    const r = evaluateDueSchedule(
      schedule(),
      { ...funded, worthMicroUsd: 200_000n, deployed: false },
      NOW,
    );
    expect(r.action).toBe('delete-dust');
    expect(r.schedule).toBeNull();
  });

  it('missing price defers, never misjudges a funded balance as dust', () => {
    const r = evaluateDueSchedule(
      schedule(),
      { ...funded, worthMicroUsd: null, priceAvailable: false },
      NOW,
    );
    expect(r.action).toBe('defer');
    expect(r.reason).toContain('price');
  });

  it('undeployed forwarder deploys first, then sweeps when funded', () => {
    expect(evaluateDueSchedule(schedule(), { ...funded, deployed: false }, NOW).action)
      .toBe('deploy-first');
    expect(evaluateDueSchedule(schedule(), funded, NOW).action).toBe('sweep');
  });

  it('a zero worth floor disables the dust check', () => {
    const r = evaluateDueSchedule(
      schedule(),
      { ...funded, worthMicroUsd: 1n },
      NOW,
      { minWorthMicroUsd: 0n },
    );
    expect(r.action).toBe('sweep');
  });
});

describe('dispatch planning', () => {
  it('leases due schedules in due order, caps the batch, defers the rest', () => {
    const many = Array.from({ length: 40 }, (_, i) =>
      schedule({ id: `s${i}`, forwarder: `0x${String(i).padStart(40, '0')}`, dueAtMs: NOW - i }));
    const plan = planDispatch(many, NOW, { limit: 32 });
    expect(plan.leased).toHaveLength(32);
    expect(plan.leased[0]?.id).toBe('s39');
    expect(plan.leased[0]?.dueAtMs).toBe(NOW + AUTOSWEEP_DEFAULTS.retryBackoffMs);
    expect(plan.deferred).toHaveLength(8);
  });

  it('expediting after deploy or re-enable pulls pending schedules to now', () => {
    const future = schedule({ dueAtMs: NOW + 3_600_000 });
    const bound = schedule({ id: 's2', state: 'bound', dueAtMs: NOW + 3_600_000 });
    const out = expediteSchedules([future, bound], NOW, { forwarder: FORWARDER });
    expect(out[0]?.dueAtMs).toBe(NOW);
    expect(out[1]?.dueAtMs).toBe(NOW + 3_600_000);
  });
});

describe('balance-gap reconciliation', () => {
  const balance = {
    chainId: '84532', family: 'evm' as const, usage: 'deposit' as const,
    forwarder: FORWARDER, token: TOKEN, balance: 100n,
    worthMicroUsd: 5_000_000n, priceAvailable: true, updatedAtMs: NOW - 5000,
  };

  it('creates a due-now schedule for a funded balance with none active', () => {
    const r = reconcileBalanceGaps([balance], [], NOW);
    expect(r.created).toHaveLength(1);
    expect(r.created[0]?.dueAtMs).toBe(NOW);
  });

  it('does nothing when a pending or bound schedule already covers it', () => {
    expect(reconcileBalanceGaps([balance], [schedule()], NOW).created).toHaveLength(0);
    expect(reconcileBalanceGaps([balance], [schedule({ state: 'bound' })], NOW).created)
      .toHaveLength(0);
  });

  it('a latest failed sweep blocks auto-retry until manual requeue', () => {
    const failed = schedule({ state: 'failed' });
    const r = reconcileBalanceGaps([balance], [failed], NOW);
    expect(r.created).toHaveLength(0);
    expect(r.blockedFailed).toHaveLength(1);
    // Blocked rows rotate to the back so they cannot starve later gaps.
    expect(r.balances[0]?.updatedAtMs).toBe(NOW);
    const requeued = requeueFailedSchedule(failed, NOW);
    expect(requeued?.state).toBe('pending');
    expect(requeued?.dueAtMs).toBe(NOW);
    expect(requeueFailedSchedule(schedule(), NOW)).toBeNull();
  });

  it('after a manual retry succeeds, later gaps reconcile again', () => {
    const history = [
      schedule({ id: 'old', state: 'failed', createdAtMs: NOW - 2000 }),
      schedule({ id: 'new', state: 'succeeded', createdAtMs: NOW - 1000 }),
    ];
    expect(reconcileBalanceGaps([balance], history, NOW).created).toHaveLength(1);
  });

  it('dust gaps are skipped and rotated, not recreated every round', () => {
    const r = reconcileBalanceGaps(
      [{ ...balance, worthMicroUsd: 100_000n }], [], NOW,
    );
    expect(r.created).toHaveLength(0);
    expect(r.dustSkipped).toHaveLength(1);
    expect(r.balances[0]?.updatedAtMs).toBe(NOW);
  });

  it('missing price still creates the schedule; dispatch re-checks worth', () => {
    const r = reconcileBalanceGaps(
      [{ ...balance, worthMicroUsd: null, priceAvailable: false }], [], NOW,
    );
    expect(r.created).toHaveLength(1);
  });
});

describe('asset and deployment helpers', () => {
  it('only the chain native coin maps to a native sweep', () => {
    expect(collectTokenForAsset({ assetSymbol: 'ETH', chainNativeSymbol: 'ETH', tokenAddress: '' }))
      .toBeNull();
    // ETH as a token on another chain must sweep the token contract,
    // never the native coin of that chain.
    expect(collectTokenForAsset({ assetSymbol: 'ETH', chainNativeSymbol: 'BNB', tokenAddress: TOKEN }))
      .toBe(TOKEN);
    expect(() => collectTokenForAsset({ assetSymbol: 'USDT', chainNativeSymbol: 'ETH', tokenAddress: '' }))
      .toThrow('token contract');
  });

  it('pre-deploys only EVM native forwarders before exposing the address', () => {
    expect(shouldPredeployForwarder('evm', true)).toBe(true);
    expect(shouldPredeployForwarder('evm', false)).toBe(false);
    expect(shouldPredeployForwarder('tron', true)).toBe(false);
  });

  it('manual refresh waits 60s and dedupes by normalised deploy hash', () => {
    const a = manualRefreshJob(FORWARDER, 'ABCDEF', NOW);
    const b = manualRefreshJob(FORWARDER, '0xabcdef', NOW);
    expect(a.dueAtMs).toBe(NOW + 60_000);
    expect(a.key).toBe(b.key);
    expect(manualRefreshJob(FORWARDER, null, NOW).key).not.toBe(a.key);
  });
});
