// Clean-room invoice / webhook / payout patterns for the optional
// auto-sweep module. Original Chameleonkit code implementing widely used
// payment-gateway behaviours (idempotent external IDs, explicit
// invoice states, HMAC webhooks acknowledged with HTTP 202,
// reserve-before-call payouts, per-chain adapters). No third-party
// gateway code is copied here; see docs/AUTO-SWEEP.md for the
// licence boundary that makes that distinction matter.
//
// Pure and unreachable from the app entry, like autosweep.ts and
// payment-webhook.ts: no network, no timers, no persistence, no
// keys. A merchant server supplies storage and transport; this
// module supplies the decisions, so they can be unit-tested and
// dry-run before any money moves.
//
// Safety invariants:
// - An external ID is an idempotency key. Replaying it with the
//   same parameters returns the original record and performs no
//   new work; replaying it with different parameters is a
//   conflict, never a silent second invoice or payout.
// - Threshold-paid (accepting less than the invoiced amount) is
//   merchant opt-in only, never a silent default. The default
//   policy is exact-amount, matching the payer page.
// - A webhook is delivered only when the receiver answers HTTP
//   202. Any other status, or a network failure, retries.
// - A payout is reserved in the store before the chain call is
//   made, so a crash or a duplicate request can never submit
//   twice under one external ID.
// - Chain adapters expose addresses, balances and sweep
//   submission only. There is deliberately no method that can
//   return a seed, a private key or a wallet dump.

import { signWebhook } from './payment-webhook';

const INTEGER_STRING = /^(0|[1-9][0-9]*)$/;
const MAX_EXTERNAL_ID_LENGTH = 128;

function requireExternalId(externalId: string): string {
  const id = externalId.trim();
  if (id === '') throw new Error('externalId is required');
  if (id.length > MAX_EXTERNAL_ID_LENGTH) {
    throw new Error(`externalId must be at most ${MAX_EXTERNAL_ID_LENGTH} characters`);
  }
  return id;
}

function requirePositiveBaseUnits(value: string, field: string): bigint {
  if (!INTEGER_STRING.test(value)) {
    throw new Error(`${field} must be an integer string (base units)`);
  }
  const amount = BigInt(value);
  if (amount === 0n) throw new Error(`${field} must be greater than zero`);
  return amount;
}

// --- Invoice creation: idempotent on externalId -------------------

export interface AutosweepInvoice {
  /** Merchant-supplied idempotency key, unique per merchant. */
  externalId: string;
  chain: string;
  /** Token contract / mint, or null for the native coin. */
  token: string | null;
  /** Base units, integer string — never a float. */
  expectedBaseUnits: string;
  depositAddress: string;
  callbackUrl: string | null;
  createdAtMs: number;
}

export interface CreateInvoiceInput {
  externalId: string;
  chain: string;
  token: string | null;
  expectedBaseUnits: string;
  callbackUrl?: string | null;
  createdAtMs: number;
}

export interface CreateInvoiceResult {
  invoice: AutosweepInvoice;
  /** False when an identical invoice already existed (a replay). */
  created: boolean;
  invoices: AutosweepInvoice[];
}

function sameInvoiceParams(
  invoice: AutosweepInvoice,
  input: CreateInvoiceInput,
  externalId: string,
): boolean {
  return (
    invoice.externalId === externalId &&
    invoice.chain === input.chain &&
    invoice.token === input.token &&
    invoice.expectedBaseUnits === input.expectedBaseUnits &&
    invoice.callbackUrl === (input.callbackUrl ?? null)
  );
}

/**
 * Create an invoice, or return the existing one on replay.
 * `deriveDepositAddress` runs only for a genuinely new invoice,
 * so a retried create can never mint a second deposit address
 * for the same order. Reusing the external ID with different
 * chain, token, amount or callback URL throws: that is a
 * merchant bug, and guessing which invoice the payer should pay
 * would risk paying the wrong one. (Changing what an order
 * costs means a new external ID; addresses already shown to a
 * payer keep being watched under the old invoice.)
 */
export function createInvoiceIdempotent(
  existing: readonly AutosweepInvoice[],
  input: CreateInvoiceInput,
  deriveDepositAddress: (externalId: string) => string,
): CreateInvoiceResult {
  const externalId = requireExternalId(input.externalId);
  if (input.chain.trim() === '') throw new Error('chain is required');
  requirePositiveBaseUnits(input.expectedBaseUnits, 'expectedBaseUnits');
  if (!Number.isFinite(input.createdAtMs) || input.createdAtMs < 0) {
    throw new Error('createdAtMs must be a non-negative timestamp');
  }
  const prior = existing.find((i) => i.externalId === externalId);
  if (prior !== undefined) {
    if (!sameInvoiceParams(prior, input, externalId)) {
      throw new Error(
        `externalId ${externalId} already exists with different parameters`,
      );
    }
    return { invoice: prior, created: false, invoices: [...existing] };
  }
  const depositAddress = deriveDepositAddress(externalId);
  if (depositAddress.trim() === '') {
    throw new Error('deriveDepositAddress returned an empty address');
  }
  const invoice: AutosweepInvoice = {
    externalId,
    chain: input.chain,
    token: input.token,
    expectedBaseUnits: input.expectedBaseUnits,
    depositAddress,
    callbackUrl: input.callbackUrl ?? null,
    createdAtMs: input.createdAtMs,
  };
  return { invoice, created: true, invoices: [...existing, invoice] };
}

// --- Invoice payment state: UNPAID / PARTIAL / PAID / OVERPAID ----

export type InvoicePaymentStatus = 'UNPAID' | 'PARTIAL' | 'PAID' | 'OVERPAID';

export interface InvoicePaymentPolicy {
  /**
   * Lowest fraction of the invoiced amount that still counts as
   * PAID, in basis points (10000 = exact amount, the default).
   * Anything below 10000 accepts underpayment and therefore
   * requires `acknowledgeThresholdPaid`.
   */
  lowerThresholdBps?: number;
  /**
   * Highest fraction that still counts as plain PAID, in basis
   * points (10000 = any excess is OVERPAID, the default).
   */
  upperThresholdBps?: number;
  /** Required opt-in before underpayment can count as PAID. */
  acknowledgeThresholdPaid?: boolean;
  /** Confirmations required before PAID/OVERPAID is settled. */
  requiredConfirmations?: number;
}

export interface InvoicePaymentAssessment {
  status: InvoicePaymentStatus;
  /** Exact shortfall, for a Partial remainder QR. Never negative. */
  remainingBaseUnits: string;
  /** Exact excess over the invoiced amount. Never negative. */
  excessBaseUnits: string;
  /** True when PAID only because of an opted-in lower threshold. */
  thresholdPaid: boolean;
  /** True when the confirmation requirement is met. */
  confirmed: boolean;
  /**
   * True only for PAID/OVERPAID with enough confirmations. This
   * is the only state a merchant should fulfil on — never
   * before on-chain confirmation.
   */
  settled: boolean;
}

function validatePolicy(policy: InvoicePaymentPolicy): Required<InvoicePaymentPolicy> {
  const lower = policy.lowerThresholdBps ?? 10_000;
  const upper = policy.upperThresholdBps ?? 10_000;
  const requiredConfirmations = policy.requiredConfirmations ?? 1;
  if (!Number.isInteger(lower) || lower < 1 || lower > 10_000) {
    throw new Error('lowerThresholdBps must be an integer in 1..10000');
  }
  if (!Number.isInteger(upper) || upper < 10_000 || upper > 100_000) {
    throw new Error('upperThresholdBps must be an integer in 10000..100000');
  }
  if (lower < 10_000 && policy.acknowledgeThresholdPaid !== true) {
    throw new Error(
      'lowerThresholdBps below 10000 accepts underpayment as PAID; ' +
        'set acknowledgeThresholdPaid only as an explicit merchant policy',
    );
  }
  if (!Number.isInteger(requiredConfirmations) || requiredConfirmations < 0) {
    throw new Error('requiredConfirmations must be a non-negative integer');
  }
  return {
    lowerThresholdBps: lower,
    upperThresholdBps: upper,
    acknowledgeThresholdPaid: policy.acknowledgeThresholdPaid ?? false,
    requiredConfirmations,
  };
}

/**
 * Classify an invoice from amounts actually received (base
 * units, bigint — fee-on-transfer tokens are judged on what
 * arrived, not what was sent). Comparisons cross-multiply in
 * bigint, so thresholds are exact at any magnitude.
 */
export function classifyInvoicePayment(
  expectedBaseUnits: bigint,
  receivedBaseUnits: bigint,
  confirmations: number = 0,
  policy: InvoicePaymentPolicy = {},
): InvoicePaymentAssessment {
  if (expectedBaseUnits <= 0n) throw new Error('expectedBaseUnits must be greater than zero');
  if (receivedBaseUnits < 0n) throw new Error('receivedBaseUnits must not be negative');
  if (!Number.isInteger(confirmations) || confirmations < 0) {
    throw new Error('confirmations must be a non-negative integer');
  }
  const p = validatePolicy(policy);
  const scaled = receivedBaseUnits * 10_000n;
  let status: InvoicePaymentStatus;
  if (receivedBaseUnits === 0n) status = 'UNPAID';
  else if (scaled < expectedBaseUnits * BigInt(p.lowerThresholdBps)) status = 'PARTIAL';
  else if (scaled <= expectedBaseUnits * BigInt(p.upperThresholdBps)) status = 'PAID';
  else status = 'OVERPAID';
  const confirmed = confirmations >= p.requiredConfirmations;
  return {
    status,
    remainingBaseUnits: (receivedBaseUnits < expectedBaseUnits
      ? expectedBaseUnits - receivedBaseUnits
      : 0n
    ).toString(),
    excessBaseUnits: (receivedBaseUnits > expectedBaseUnits
      ? receivedBaseUnits - expectedBaseUnits
      : 0n
    ).toString(),
    thresholdPaid: status === 'PAID' && receivedBaseUnits < expectedBaseUnits,
    confirmed,
    settled: (status === 'PAID' || status === 'OVERPAID') && confirmed,
  };
}

// --- Webhooks: HMAC-signed, retried until HTTP 202 ----------------

export interface WebhookDelivery {
  body: string;
  headers: Record<string, string>;
}

/**
 * Build one signed delivery. The signature is the existing
 * payment-webhook scheme — HMAC-SHA256 over
 * "<timestamp>.<rawBody>" with a server-generated per-endpoint
 * secret (never derived from a seed phrase, never a chk_ key) —
 * so receivers verify with `verifyWebhook`. The event ID rides
 * as an idempotency key: receivers dedupe on it, because
 * delivery is at-least-once by design.
 */
export function buildWebhookDelivery(
  secret: string,
  timestampSeconds: number,
  eventId: string,
  rawBody: string,
): WebhookDelivery {
  if (eventId.trim() === '') throw new Error('eventId is required');
  return {
    body: rawBody,
    headers: {
      'content-type': 'application/json',
      'chameleonkit-signature': signWebhook(secret, timestampSeconds, rawBody),
      'chameleonkit-event-id': eventId,
    },
  };
}

export interface WebhookDeliveryState {
  eventId: string;
  attempts: number;
  state: 'pending' | 'acked' | 'dead';
  /** Delay before the next attempt; 0 when acked or dead. */
  nextDelaySeconds: number;
}

export interface WebhookRetryPolicy {
  /** First retry delay. Default 60s. */
  baseDelaySeconds?: number;
  /** Backoff cap. Default 3600s. */
  maxDelaySeconds?: number;
  /**
   * Attempts after which the delivery dead-letters for operator
   * attention. Default 0 = retry until the receiver answers
   * 202, however long that takes.
   */
  maxAttempts?: number;
}

export const WEBHOOK_ACK_STATUS = 202;

/**
 * Advance a delivery after one attempt. Only HTTP 202
 * acknowledges: the receiver returns it after durably recording
 * the event (and claiming its ID), which is what makes
 * retry-until-202 safe. A 200/204, a redirect, a 4xx/5xx or a
 * network failure (`httpStatus: null`) all retry — first after
 * 60s, then doubling to the cap. With the default policy there
 * is no attempt limit; an operator who sets one gets a `dead`
 * state to alert on, never a silently dropped event.
 */
export function webhookDeliveryAttempt(
  delivery: WebhookDeliveryState,
  httpStatus: number | null,
  policy: WebhookRetryPolicy = {},
): WebhookDeliveryState {
  if (delivery.state !== 'pending') return delivery;
  const base = policy.baseDelaySeconds ?? 60;
  const cap = policy.maxDelaySeconds ?? 3600;
  const maxAttempts = policy.maxAttempts ?? 0;
  if (!Number.isFinite(base) || base <= 0) throw new Error('baseDelaySeconds must be positive');
  if (!Number.isFinite(cap) || cap < base) throw new Error('maxDelaySeconds must be at least baseDelaySeconds');
  if (!Number.isInteger(maxAttempts) || maxAttempts < 0) {
    throw new Error('maxAttempts must be a non-negative integer');
  }
  const attempts = delivery.attempts + 1;
  if (httpStatus === WEBHOOK_ACK_STATUS) {
    return { ...delivery, attempts, state: 'acked', nextDelaySeconds: 0 };
  }
  if (maxAttempts > 0 && attempts >= maxAttempts) {
    return { ...delivery, attempts, state: 'dead', nextDelaySeconds: 0 };
  }
  return {
    ...delivery,
    attempts,
    state: 'pending',
    nextDelaySeconds: Math.min(cap, base * 2 ** (attempts - 1)),
  };
}

// --- Payouts: reserve before the chain call -----------------------

export type PayoutState =
  /** Reserved in the store; chain call not yet made (or crashed). */
  | 'reserved'
  /** Chain accepted the submission; txHash recorded. */
  | 'submitted'
  /** Submission outcome unknown (e.g. timeout after broadcast). */
  | 'unknown'
  /** Definite pre-broadcast failure, recorded by the operator. */
  | 'failed';

export interface PayoutRecord {
  /** Merchant-supplied idempotency key, unique per merchant. */
  externalId: string;
  chain: string;
  token: string | null;
  /** Fixed collection destination for auto-sweep payouts. */
  destination: string;
  amountBaseUnits: string;
  state: PayoutState;
  txHash: string | null;
}

export interface PayoutInput {
  externalId: string;
  chain: string;
  token: string | null;
  destination: string;
  amountBaseUnits: string;
}

/**
 * Storage contract. `reserve` MUST be atomic on externalId
 * (unique constraint / INSERT ... ON CONFLICT DO NOTHING) and
 * MUST commit before returning: the whole pattern rests on the
 * reservation existing before any chain call, so a crash between
 * reserve and submit leaves a visible `reserved` record instead
 * of an untracked second submission.
 */
export interface PayoutStore {
  reserve(record: PayoutRecord): Promise<{ record: PayoutRecord; created: boolean }>;
  update(externalId: string, patch: Partial<PayoutRecord>): Promise<PayoutRecord>;
}

export interface PayoutExecutionResult {
  record: PayoutRecord;
  /** True only when this call actually made the chain submission. */
  submittedByThisCall: boolean;
}

function samePayoutParams(record: PayoutRecord, input: PayoutInput, externalId: string): boolean {
  return (
    record.externalId === externalId &&
    record.chain === input.chain &&
    record.token === input.token &&
    record.destination === input.destination &&
    record.amountBaseUnits === input.amountBaseUnits
  );
}

/**
 * Execute a payout exactly once per external ID:
 * 1. Reserve first. Only the caller that created the
 *    reservation may submit; everyone else gets the existing
 *    record back untouched (in-progress, submitted, unknown or
 *    failed — none of them auto-resubmit).
 * 2. Submit once, then record the tx hash.
 * 3. If submit throws, the outcome is `unknown`, not `failed`:
 *    the transaction may have broadcast before the error.
 *    Reconcile by looking the payment up on-chain; never retry
 *    blindly under the same external ID. A genuinely new
 *    attempt uses a new external ID.
 * Reusing the external ID with different parameters throws
 * before anything is submitted.
 */
export async function executePayoutIdempotent(
  store: PayoutStore,
  input: PayoutInput,
  submit: (record: PayoutRecord) => Promise<{ txHash: string }>,
): Promise<PayoutExecutionResult> {
  const externalId = requireExternalId(input.externalId);
  if (input.chain.trim() === '') throw new Error('chain is required');
  if (input.destination.trim() === '') throw new Error('destination is required');
  requirePositiveBaseUnits(input.amountBaseUnits, 'amountBaseUnits');
  const { record, created } = await store.reserve({
    externalId,
    chain: input.chain,
    token: input.token,
    destination: input.destination,
    amountBaseUnits: input.amountBaseUnits,
    state: 'reserved',
    txHash: null,
  });
  if (!samePayoutParams(record, input, externalId)) {
    throw new Error(`externalId ${externalId} already exists with different parameters`);
  }
  if (!created) return { record, submittedByThisCall: false };
  try {
    const { txHash } = await submit(record);
    if (txHash.trim() === '') throw new Error('submit returned an empty txHash');
    const updated = await store.update(externalId, { state: 'submitted', txHash });
    return { record: updated, submittedByThisCall: true };
  } catch (error) {
    await store.update(externalId, { state: 'unknown' });
    throw error;
  }
}

// --- Per-chain adapter interface ----------------------------------

export interface SweepSubmission {
  externalId: string;
  /** Deposit / forwarder address being swept. */
  from: string;
  token: string | null;
  /** Immutable collection destination. Adapters must not reroute. */
  destination: string;
}

/**
 * The whole surface a chain integration needs for auto-sweep:
 * predict a deposit address, read a balance, count
 * confirmations, submit a sweep to the fixed destination, and
 * (optionally) report the gas/relayer balance. Adapters never
 * receive a seed phrase, vault key or collection-wallet private
 * key — the relayer key they hold can only pay gas — and there
 * is no export/dump method to add one through.
 */
export interface AutosweepChainAdapter {
  chain: string;
  predictDepositAddress(externalId: string): Promise<string> | string;
  getBalance(address: string, token: string | null): Promise<bigint>;
  getConfirmations(txHash: string): Promise<number>;
  submitSweep(submission: SweepSubmission): Promise<{ txHash: string }>;
  relayerBalance?(): Promise<bigint>;
}

const ADAPTER_REQUIRED_METHODS = [
  'predictDepositAddress',
  'getBalance',
  'getConfirmations',
  'submitSweep',
] as const;

/** Method names that would break the adapter boundary if present. */
const ADAPTER_FORBIDDEN_METHODS = [
  'dumpWallet',
  'exportPrivateKey',
  'exportSeed',
  'getSeed',
  'getPrivateKey',
  'signWithSeed',
] as const;

/**
 * Runtime shape check for adapters loaded from configuration or
 * plugins. Returns a list of problems (empty = ok). An adapter
 * exposing a key-export method is refused outright, however it
 * was registered.
 */
export function validateChainAdapter(adapter: unknown): string[] {
  if (typeof adapter !== 'object' || adapter === null) {
    return ['adapter is not an object'];
  }
  const candidate = adapter as Record<string, unknown>;
  const problems: string[] = [];
  if (typeof candidate.chain !== 'string' || candidate.chain.trim() === '') {
    problems.push('chain is required');
  }
  for (const method of ADAPTER_REQUIRED_METHODS) {
    if (typeof candidate[method] !== 'function') {
      problems.push(`${method} is required`);
    }
  }
  for (const method of ADAPTER_FORBIDDEN_METHODS) {
    if (method in candidate) {
      problems.push(`${method} is forbidden: adapters never expose key material`);
    }
  }
  return problems;
}
