// Aggregation scheduling and balance reconciliation for the optional
// auto-sweep module. Original Chameleonkit code implementing the functional
// scheduling pattern a self-hosted collection gateway needs:
//
// - Payments to one deposit address aggregate over a window (EVM
//   60 minutes, Tron 6 hours by default — Tron energy/bandwidth makes
//   frequent small sweeps expensive) instead of sweeping per payment.
//   One pending schedule per (chain, forwarder, token); later payments
//   in the window reuse it and do not extend it.
// - A due schedule is leased (due time pushed by the retry backoff)
//   before any RPC check, so a hung chain cannot hold the head of the
//   dispatch batch and starve every other chain.
// - Worth is judged on live price at dispatch time, never on a stale
//   snapshot: dust below the floor (default $1) is dropped before any
//   deploy gas is spent, and a missing price defers instead of
//   misjudging a funded balance as dust.
// - A periodic reconciliation pass compares observed balances with
//   active schedules and recreates any schedule that was missed
//   (crash, schedule-write failure, late top-up after a sweep). A
//   balance whose latest sweep failed terminally is NOT auto-retried
//   — a blacklisted token or permanent revert would burn gas every
//   round — it waits for an operator requeue. Skipped rows rotate to
//   the back of the queue so they cannot starve later gaps.
//
// Pure decisions only: no network, timers, persistence or keys. A
// merchant server or the relayer supplies storage and transport.
// See docs/AUTO-SWEEP.md.

export type AutosweepFamily = 'evm' | 'tron';
export type AutosweepUsage = 'invoice' | 'deposit';

export const AUTOSWEEP_DEFAULTS = {
  /** Aggregation window after a confirmed EVM payment. */
  evmDelayMs: 60 * 60 * 1000,
  /** Aggregation window after a confirmed Tron payment. */
  tronDelayMs: 360 * 60 * 1000,
  /** Lease / retry backoff for a schedule that cannot run yet. */
  retryBackoffMs: 10 * 60 * 1000,
  /** Minimum balance worth sweeping, micro-USD. 0 disables. */
  minWorthMicroUsd: 1_000_000n,
  /** Schedules dispatched (or reconciled) per round. */
  batchLimit: 32,
  /** Wait after a manual deploy/sweep before trusting chain state. */
  manualRefreshDelayMs: 60 * 1000,
} as const;

export type SweepScheduleState = 'pending' | 'bound' | 'failed' | 'succeeded';

export interface SweepSchedule {
  id: string;
  chainId: string;
  family: AutosweepFamily;
  usage: AutosweepUsage;
  /** Deposit/forwarder address holding the balance. */
  forwarder: string;
  /** Token contract, or null for the chain native coin. */
  token: string | null;
  state: SweepScheduleState;
  dueAtMs: number;
  createdAtMs: number;
  attempts: number;
}

export interface ScheduleInput {
  chainId: string;
  family: AutosweepFamily;
  usage: AutosweepUsage;
  forwarder: string;
  token: string | null;
}

function scheduleKey(s: ScheduleInput): string {
  return [
    s.chainId,
    s.forwarder.toLowerCase(),
    s.token === null ? 'native' : s.token.toLowerCase(),
  ].join(':');
}

let scheduleCounter = 0;
function nextScheduleId(nowMs: number): string {
  scheduleCounter += 1;
  return `sweep-${nowMs}-${scheduleCounter}`;
}

export function aggregationDelayMs(
  family: AutosweepFamily,
  overrides: { evmDelayMs?: number; tronDelayMs?: number } = {},
): number {
  const delay = family === 'tron'
    ? (overrides.tronDelayMs ?? AUTOSWEEP_DEFAULTS.tronDelayMs)
    : (overrides.evmDelayMs ?? AUTOSWEEP_DEFAULTS.evmDelayMs);
  if (!Number.isFinite(delay) || delay < 0) {
    throw new Error('aggregation delay must be a non-negative number of milliseconds');
  }
  return delay;
}

/**
 * Ensure one pending schedule for this forwarder/token. A confirmed
 * payment calls this; a second payment inside the window returns the
 * existing schedule unchanged, so the whole accumulated balance
 * sweeps once. A schedule already bound to a sweep transaction does
 * not block the next window.
 */
export function ensurePendingSchedule(
  existing: readonly SweepSchedule[],
  input: ScheduleInput,
  nowMs: number,
  overrides: { evmDelayMs?: number; tronDelayMs?: number; dueNow?: boolean } = {},
): { schedule: SweepSchedule; created: boolean; schedules: SweepSchedule[] } {
  if (input.forwarder.trim() === '') throw new Error('forwarder is required');
  if (input.chainId.trim() === '') throw new Error('chainId is required');
  const key = scheduleKey(input);
  const prior = existing.find(
    (s) => s.state === 'pending' && scheduleKey(s) === key,
  );
  if (prior !== undefined) {
    return { schedule: prior, created: false, schedules: [...existing] };
  }
  const schedule: SweepSchedule = {
    id: nextScheduleId(nowMs),
    chainId: input.chainId,
    family: input.family,
    usage: input.usage,
    forwarder: input.forwarder,
    token: input.token,
    state: 'pending',
    dueAtMs: overrides.dueNow
      ? nowMs
      : nowMs + aggregationDelayMs(input.family, overrides),
    createdAtMs: nowMs,
    attempts: 0,
  };
  return { schedule, created: true, schedules: [...existing, schedule] };
}

export interface DueObservation {
  /** Balance read from chain, base units. */
  balance: bigint;
  /** Live worth in micro-USD, or null when no price is available. */
  worthMicroUsd: bigint | null;
  priceAvailable: boolean;
  deployed: boolean;
  autoCollectEnabled: boolean;
  /** False when the balance read itself failed (RPC outage). */
  balanceRefreshOk: boolean;
}

export type DueAction =
  | 'sweep'
  | 'deploy-first'
  | 'skip-disabled'
  | 'defer'
  | 'delete-zero'
  | 'delete-dust';

export interface DueEvaluation {
  action: DueAction;
  reason: string;
  /** Updated schedule, or null when the pending schedule is deleted. */
  schedule: SweepSchedule | null;
}

/**
 * Decide one due schedule, in the only safe order: the per-chain
 * auto-collect switch first (disabled means the platform spends no
 * gas on deploy or sweep; the schedule is kept for re-enable or a
 * manual sweep), then balance truth, then the dust floor, and only
 * then the deploy gate — deploying a forwarder for a dust balance
 * burns gas for a sweep that will never run.
 */
export function evaluateDueSchedule(
  schedule: SweepSchedule,
  observation: DueObservation,
  nowMs: number,
  policy: { minWorthMicroUsd?: bigint; retryBackoffMs?: number } = {},
): DueEvaluation {
  const backoff = policy.retryBackoffMs ?? AUTOSWEEP_DEFAULTS.retryBackoffMs;
  const leased: SweepSchedule = {
    ...schedule,
    dueAtMs: nowMs + backoff,
    attempts: schedule.attempts + 1,
  };
  if (!observation.autoCollectEnabled) {
    return {
      action: 'skip-disabled',
      reason: 'auto-collect disabled for this chain; schedule kept',
      schedule: leased,
    };
  }
  if (!observation.balanceRefreshOk) {
    return {
      action: 'defer',
      reason: 'balance refresh failed; retry after backoff',
      schedule: leased,
    };
  }
  if (observation.balance <= 0n) {
    return {
      action: 'delete-zero',
      reason: 'zero balance; a later payment creates a new schedule',
      schedule: null,
    };
  }
  const floor = policy.minWorthMicroUsd ?? AUTOSWEEP_DEFAULTS.minWorthMicroUsd;
  if (floor > 0n) {
    if (!observation.priceAvailable || observation.worthMicroUsd === null) {
      return {
        action: 'defer',
        reason: 'price unavailable; cannot judge dust, retry after backoff',
        schedule: leased,
      };
    }
    if (observation.worthMicroUsd < floor) {
      return {
        action: 'delete-dust',
        reason: 'balance worth below the sweep floor; later payments re-schedule',
        schedule: null,
      };
    }
  }
  if (!observation.deployed) {
    return {
      action: 'deploy-first',
      reason: 'forwarder not deployed yet; deploy, then expedite this schedule',
      schedule: leased,
    };
  }
  return { action: 'sweep', reason: 'funded, deployed and above the floor', schedule: leased };
}

/**
 * Pick the due batch in due order and lease each entry (due time
 * pushed by the backoff) before the caller makes any RPC call. A
 * schedule whose checks hang or fail is already out of the batch
 * head; the next round picks up the deferred remainder.
 */
export function planDispatch(
  schedules: readonly SweepSchedule[],
  nowMs: number,
  policy: { limit?: number; retryBackoffMs?: number } = {},
): { leased: SweepSchedule[]; deferred: SweepSchedule[] } {
  const limit = Math.max(0, policy.limit ?? AUTOSWEEP_DEFAULTS.batchLimit);
  const backoff = policy.retryBackoffMs ?? AUTOSWEEP_DEFAULTS.retryBackoffMs;
  const due = schedules
    .filter((s) => s.state === 'pending' && s.dueAtMs <= nowMs)
    .sort((a, b) => a.dueAtMs - b.dueAtMs || a.createdAtMs - b.createdAtMs);
  return {
    leased: due.slice(0, limit).map((s) => ({ ...s, dueAtMs: nowMs + backoff })),
    deferred: due.slice(limit),
  };
}

/**
 * Pull pending schedules to now: after a forwarder deployment
 * confirms (its deferred sweep need not wait out the backoff), after
 * a chain's auto-collect is re-enabled, or when a pre-funded native
 * balance is found at deployment time.
 */
export function expediteSchedules(
  schedules: readonly SweepSchedule[],
  nowMs: number,
  filter: { forwarder?: string; chainId?: string } = {},
): SweepSchedule[] {
  return schedules.map((s) => {
    if (s.state !== 'pending') return s;
    if (filter.forwarder !== undefined
      && s.forwarder.toLowerCase() !== filter.forwarder.toLowerCase()) return s;
    if (filter.chainId !== undefined && s.chainId !== filter.chainId) return s;
    return s.dueAtMs > nowMs ? { ...s, dueAtMs: nowMs } : s;
  });
}

export interface ObservedBalance extends ScheduleInput {
  balance: bigint;
  worthMicroUsd: bigint | null;
  priceAvailable: boolean;
  /** Queue position key: oldest first; skipped rows rotate to now. */
  updatedAtMs: number;
}

export interface ReconcileResult {
  created: SweepSchedule[];
  blockedFailed: ObservedBalance[];
  dustSkipped: ObservedBalance[];
  /** Balances with rotation applied to skipped/blocked rows. */
  balances: ObservedBalance[];
}

/**
 * Safety net: every positive observed balance with no pending/bound
 * schedule gets a due-now schedule, so a missed schedule write never
 * strands funds. Two exceptions, both rotated to the back of the
 * queue so a batch limit cannot starve later gaps:
 * - latest finished sweep failed: no automatic retry (permanent
 *   revert would burn gas each round); operator requeues manually.
 * - dust at live price: not recreated; a price rise or a later
 *   payment brings it back through this same pass.
 * A missing price creates the schedule anyway; dispatch re-checks
 * worth with a live price before spending gas.
 */
export function reconcileBalanceGaps(
  balances: readonly ObservedBalance[],
  schedules: readonly SweepSchedule[],
  nowMs: number,
  policy: { limit?: number; minWorthMicroUsd?: bigint } = {},
): ReconcileResult {
  const limit = Math.max(0, policy.limit ?? AUTOSWEEP_DEFAULTS.batchLimit);
  const floor = policy.minWorthMicroUsd ?? AUTOSWEEP_DEFAULTS.minWorthMicroUsd;
  const ordered = [...balances]
    .filter((b) => b.balance > 0n)
    .sort((a, b) => a.updatedAtMs - b.updatedAtMs);
  const created: SweepSchedule[] = [];
  const blockedFailed: ObservedBalance[] = [];
  const dustSkipped: ObservedBalance[] = [];
  const rotated = new Map<ObservedBalance, ObservedBalance>();
  let current: SweepSchedule[] = [...schedules];

  for (const balance of ordered.slice(0, limit)) {
    const key = scheduleKey(balance);
    const matching = current.filter((s) => scheduleKey(s) === key);
    if (matching.some((s) => s.state === 'pending' || s.state === 'bound')) {
      continue;
    }
    const latestFinished = matching
      .filter((s) => s.state === 'failed' || s.state === 'succeeded')
      .sort((a, b) => b.createdAtMs - a.createdAtMs)[0];
    if (latestFinished?.state === 'failed') {
      blockedFailed.push(balance);
      rotated.set(balance, { ...balance, updatedAtMs: nowMs });
      continue;
    }
    if (floor > 0n && balance.priceAvailable
      && balance.worthMicroUsd !== null && balance.worthMicroUsd < floor) {
      dustSkipped.push(balance);
      rotated.set(balance, { ...balance, updatedAtMs: nowMs });
      continue;
    }
    const result = ensurePendingSchedule(current, balance, nowMs, { dueNow: true });
    current = result.schedules;
    if (result.created) created.push(result.schedule);
  }
  return {
    created,
    blockedFailed,
    dustSkipped,
    balances: balances.map((b) => rotated.get(b) ?? b),
  };
}

/** Operator recovery: a terminally failed sweep requeues due-now. */
export function requeueFailedSchedule(
  schedule: SweepSchedule,
  nowMs: number,
): SweepSchedule | null {
  if (schedule.state !== 'failed') return null;
  return {
    ...schedule,
    id: nextScheduleId(nowMs),
    state: 'pending',
    dueAtMs: nowMs,
    createdAtMs: nowMs,
    attempts: 0,
  };
}

/**
 * Which token a sweep targets. Only the chain's own native coin
 * sweeps native; the same symbol as a token on another chain (ETH
 * as a BEP-20/TRC-20) must sweep that token contract, or the token
 * balance would sit in the forwarder forever while native sweeps
 * report success on an empty balance.
 */
export function collectTokenForAsset(input: {
  assetSymbol: string;
  chainNativeSymbol: string;
  tokenAddress: string;
}): string | null {
  if (input.assetSymbol === input.chainNativeSymbol) return null;
  if (input.tokenAddress.trim() === '') {
    throw new Error(
      `${input.assetSymbol} has no token contract on this chain; cannot schedule a sweep`,
    );
  }
  return input.tokenAddress;
}

/**
 * EVM native payments are detected from the forwarder's receive
 * event, so a native forwarder is deployed before its address is
 * shown. Token payments are visible from the token's transfer log
 * and Tron TRX is observed off-chain, so those addresses can be
 * shown first and deployed at sweep time.
 */
export function shouldPredeployForwarder(
  family: AutosweepFamily,
  isChainNative: boolean,
): boolean {
  return family === 'evm' && isChainNative;
}

export interface ManualRefreshJob {
  key: string;
  forwarder: string;
  deployTxHash: string | null;
  dueAtMs: number;
}

/**
 * After a merchant deploys or sweeps a forwarder with their own
 * wallet (auto-collect disabled), chain state is re-read after a
 * settling delay and trusted over any caller claim. Jobs dedupe per
 * forwarder, and per normalised deploy hash so a replacement
 * transaction is not swallowed by the original's job.
 */
export function manualRefreshJob(
  forwarder: string,
  deployTxHash: string | null,
  nowMs: number,
): ManualRefreshJob {
  const normalised = deployTxHash === null
    ? null
    : `0x${deployTxHash.toLowerCase().replace(/^0x/, '')}`;
  return {
    key: normalised === null
      ? `manual-refresh:${forwarder.toLowerCase()}`
      : `manual-refresh:${forwarder.toLowerCase()}:deploy:${normalised}`,
    forwarder,
    deployTxHash: normalised,
    dueAtMs: nowMs + AUTOSWEEP_DEFAULTS.manualRefreshDelayMs,
  };
}
