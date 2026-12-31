import { describe, expect, it } from 'vitest';
import {
  buildWebhookDelivery,
  classifyInvoicePayment,
  createInvoiceIdempotent,
  executePayoutIdempotent,
  validateChainAdapter,
  webhookDeliveryAttempt,
  type AutosweepInvoice,
  type PayoutRecord,
  type PayoutStore,
  type WebhookDeliveryState,
} from './autosweep-patterns';
import { verifyWebhook } from './payment-webhook';

const invoiceInput = {
  externalId: 'order-42',
  chain: 'base-sepolia',
  token: null,
  expectedBaseUnits: '1000000',
  callbackUrl: 'https://merchant.example/hooks/chameleonkit',
  createdAtMs: 1_700_000_000_000,
};

describe('createInvoiceIdempotent', () => {
  it('creates once; replay returns the same address without deriving again', () => {
    let derivations = 0;
    const derive = (id: string) => {
      derivations += 1;
      return `0xdeposit-${id}`;
    };
    const first = createInvoiceIdempotent([], invoiceInput, derive);
    const replay = createInvoiceIdempotent(first.invoices, invoiceInput, derive);
    expect(first.created).toBe(true);
    expect(replay.created).toBe(false);
    expect(replay.invoice.depositAddress).toBe(first.invoice.depositAddress);
    expect(replay.invoices).toHaveLength(1);
    expect(derivations).toBe(1);
  });

  it('reusing the external ID with different parameters is a conflict', () => {
    const first = createInvoiceIdempotent([], invoiceInput, () => '0xabc');
    for (const changed of [
      { ...invoiceInput, expectedBaseUnits: '2000000' },
      { ...invoiceInput, chain: 'sepolia' },
      { ...invoiceInput, token: '0xtoken' },
      { ...invoiceInput, callbackUrl: 'https://merchant.example/other' },
    ]) {
      expect(() =>
        createInvoiceIdempotent(first.invoices, changed, () => '0xdef'),
      ).toThrow(/different parameters/);
    }
  });

  it('rejects empty external ID and non-integer or zero amounts', () => {
    const derive = () => '0xabc';
    expect(() =>
      createInvoiceIdempotent([], { ...invoiceInput, externalId: '  ' }, derive),
    ).toThrow();
    expect(() =>
      createInvoiceIdempotent([], { ...invoiceInput, expectedBaseUnits: '0.5' }, derive),
    ).toThrow();
    expect(() =>
      createInvoiceIdempotent([], { ...invoiceInput, expectedBaseUnits: '0' }, derive),
    ).toThrow();
  });

  it('different external IDs are different invoices', () => {
    const a = createInvoiceIdempotent([], invoiceInput, (id) => `0x${id}`);
    const b = createInvoiceIdempotent(
      a.invoices,
      { ...invoiceInput, externalId: 'order-43' },
      (id) => `0x${id}`,
    );
    expect(b.created).toBe(true);
    expect(b.invoices).toHaveLength(2);
    const ids = b.invoices.map((i: AutosweepInvoice) => i.externalId);
    expect(ids).toEqual(['order-42', 'order-43']);
  });
});

describe('classifyInvoicePayment', () => {
  it('exact-amount default: UNPAID / PARTIAL / PAID / OVERPAID', () => {
    expect(classifyInvoicePayment(1000n, 0n).status).toBe('UNPAID');
    const partial = classifyInvoicePayment(1000n, 400n);
    expect(partial.status).toBe('PARTIAL');
    expect(partial.remainingBaseUnits).toBe('600');
    expect(partial.excessBaseUnits).toBe('0');
    expect(classifyInvoicePayment(1000n, 999n).status).toBe('PARTIAL');
    expect(classifyInvoicePayment(1000n, 1000n).status).toBe('PAID');
    const over = classifyInvoicePayment(1000n, 1001n);
    expect(over.status).toBe('OVERPAID');
    expect(over.excessBaseUnits).toBe('1');
    expect(over.remainingBaseUnits).toBe('0');
  });

  it('threshold-paid is opt-in only, never a silent default', () => {
    expect(() =>
      classifyInvoicePayment(1000n, 960n, 6, { lowerThresholdBps: 9500 }),
    ).toThrow(/acknowledgeThresholdPaid/);
    const policy = { lowerThresholdBps: 9500, acknowledgeThresholdPaid: true };
    const paid = classifyInvoicePayment(1000n, 960n, 6, policy);
    expect(paid.status).toBe('PAID');
    expect(paid.thresholdPaid).toBe(true);
    expect(paid.remainingBaseUnits).toBe('40');
    expect(classifyInvoicePayment(1000n, 949n, 6, policy).status).toBe('PARTIAL');
    expect(classifyInvoicePayment(1000n, 950n, 6, policy).status).toBe('PAID');
  });

  it('upper threshold widens PAID before OVERPAID', () => {
    const policy = { upperThresholdBps: 10_500 };
    expect(classifyInvoicePayment(1000n, 1050n, 6, policy).status).toBe('PAID');
    expect(classifyInvoicePayment(1000n, 1051n, 6, policy).status).toBe('OVERPAID');
  });

  it('settled requires confirmations; PAID alone never fulfils', () => {
    const seen = classifyInvoicePayment(1000n, 1000n, 0);
    expect(seen.status).toBe('PAID');
    expect(seen.confirmed).toBe(false);
    expect(seen.settled).toBe(false);
    const settled = classifyInvoicePayment(1000n, 1000n, 1);
    expect(settled.settled).toBe(true);
    const deep = classifyInvoicePayment(1000n, 1000n, 5, {
      requiredConfirmations: 6,
    });
    expect(deep.settled).toBe(false);
  });

  it('threshold maths is exact at large magnitudes', () => {
    const expected = 10n ** 30n;
    const policy = { lowerThresholdBps: 9500, acknowledgeThresholdPaid: true };
    expect(classifyInvoicePayment(expected, (expected * 95n) / 100n, 6, policy).status).toBe('PAID');
    expect(
      classifyInvoicePayment(expected, (expected * 95n) / 100n - 1n, 6, policy).status,
    ).toBe('PARTIAL');
  });

  it('rejects invalid amounts and policies', () => {
    expect(() => classifyInvoicePayment(0n, 0n)).toThrow();
    expect(() => classifyInvoicePayment(1000n, -1n)).toThrow();
    expect(() =>
      classifyInvoicePayment(1000n, 1000n, 1, { lowerThresholdBps: 10_001 }),
    ).toThrow();
    expect(() =>
      classifyInvoicePayment(1000n, 1000n, 1, { upperThresholdBps: 9999 }),
    ).toThrow();
  });
});

describe('webhook retry until 202', () => {
  const pending: WebhookDeliveryState = {
    eventId: 'evt_1',
    attempts: 0,
    state: 'pending',
    nextDelaySeconds: 0,
  };

  it('only 202 acknowledges; 200/204/4xx/5xx/network all retry', () => {
    for (const status of [200, 204, 301, 400, 404, 500, null]) {
      const next = webhookDeliveryAttempt(pending, status);
      expect(next.state, String(status)).toBe('pending');
      expect(next.nextDelaySeconds).toBe(60);
    }
    const acked = webhookDeliveryAttempt(pending, 202);
    expect(acked.state).toBe('acked');
    expect(acked.nextDelaySeconds).toBe(0);
  });

  it('backoff doubles from 60s to the cap and never gives up by default', () => {
    let delivery = pending;
    const delays: number[] = [];
    for (let i = 0; i < 10; i += 1) {
      delivery = webhookDeliveryAttempt(delivery, 503);
      delays.push(delivery.nextDelaySeconds);
    }
    expect(delays).toEqual([60, 120, 240, 480, 960, 1920, 3600, 3600, 3600, 3600]);
    expect(delivery.state).toBe('pending');
    const acked = webhookDeliveryAttempt(delivery, 202);
    expect(acked.state).toBe('acked');
    expect(acked.attempts).toBe(11);
  });

  it('an operator attempt cap dead-letters instead of dropping silently', () => {
    let delivery = pending;
    for (let i = 0; i < 3; i += 1) {
      delivery = webhookDeliveryAttempt(delivery, null, { maxAttempts: 3 });
    }
    expect(delivery.state).toBe('dead');
    // Terminal states are sticky.
    expect(webhookDeliveryAttempt(delivery, 202).state).toBe('dead');
  });

  it('signed delivery verifies with the existing webhook scheme', () => {
    const delivery = buildWebhookDelivery(
      'server-secret',
      1_700_000_000,
      'evt_1',
      '{"type":"payment.completed"}',
    );
    expect(delivery.headers['chameleonkit-event-id']).toBe('evt_1');
    expect(
      verifyWebhook(
        'server-secret',
        delivery.headers['chameleonkit-signature'] as string,
        delivery.body,
        1_700_000_100,
      ),
    ).toBe(true);
    expect(() => buildWebhookDelivery('', 1_700_000_000, 'evt_1', '{}')).toThrow();
  });
});

function memoryPayoutStore(): PayoutStore & { records: Map<string, PayoutRecord> } {
  const records = new Map<string, PayoutRecord>();
  return {
    records,
    async reserve(record) {
      const prior = records.get(record.externalId);
      if (prior !== undefined) return { record: prior, created: false };
      records.set(record.externalId, record);
      return { record, created: true };
    },
    async update(externalId, patch) {
      const prior = records.get(externalId) as PayoutRecord;
      const updated = { ...prior, ...patch };
      records.set(externalId, updated);
      return updated;
    },
  };
}

const payoutInput = {
  externalId: 'sweep-order-42',
  chain: 'base-sepolia',
  token: null,
  destination: '0x1111111111111111111111111111111111111111',
  amountBaseUnits: '1000000',
};

describe('executePayoutIdempotent (reserve before call)', () => {
  it('reserves before submitting, then records the tx hash', async () => {
    const store = memoryPayoutStore();
    let stateAtSubmit: string | undefined;
    const result = await executePayoutIdempotent(store, payoutInput, async (record) => {
      stateAtSubmit = store.records.get(record.externalId)?.state;
      return { txHash: '0xtx1' };
    });
    expect(stateAtSubmit).toBe('reserved');
    expect(result.submittedByThisCall).toBe(true);
    expect(result.record.state).toBe('submitted');
    expect(result.record.txHash).toBe('0xtx1');
  });

  it('replay never submits twice under one external ID', async () => {
    const store = memoryPayoutStore();
    let submissions = 0;
    const submit = async () => {
      submissions += 1;
      return { txHash: '0xtx1' };
    };
    await executePayoutIdempotent(store, payoutInput, submit);
    const replay = await executePayoutIdempotent(store, payoutInput, submit);
    expect(submissions).toBe(1);
    expect(replay.submittedByThisCall).toBe(false);
    expect(replay.record.txHash).toBe('0xtx1');
  });

  it('a concurrent loser sees the reservation and does not submit', async () => {
    const store = memoryPayoutStore();
    await store.reserve({ ...payoutInput, state: 'reserved', txHash: null });
    let submissions = 0;
    const result = await executePayoutIdempotent(store, payoutInput, async () => {
      submissions += 1;
      return { txHash: '0xtx2' };
    });
    expect(submissions).toBe(0);
    expect(result.record.state).toBe('reserved');
    expect(result.submittedByThisCall).toBe(false);
  });

  it('submit failure records unknown, and unknown never auto-resubmits', async () => {
    const store = memoryPayoutStore();
    await expect(
      executePayoutIdempotent(store, payoutInput, async () => {
        throw new Error('connection reset after broadcast');
      }),
    ).rejects.toThrow(/connection reset/);
    expect(store.records.get(payoutInput.externalId)?.state).toBe('unknown');
    let submissions = 0;
    const replay = await executePayoutIdempotent(store, payoutInput, async () => {
      submissions += 1;
      return { txHash: '0xtx3' };
    });
    expect(submissions).toBe(0);
    expect(replay.record.state).toBe('unknown');
  });

  it('reusing the external ID with a different destination conflicts', async () => {
    const store = memoryPayoutStore();
    await executePayoutIdempotent(store, payoutInput, async () => ({ txHash: '0xtx1' }));
    let submissions = 0;
    await expect(
      executePayoutIdempotent(
        store,
        { ...payoutInput, destination: '0x9999999999999999999999999999999999999999' },
        async () => {
          submissions += 1;
          return { txHash: '0xtx9' };
        },
      ),
    ).rejects.toThrow(/different parameters/);
    expect(submissions).toBe(0);
  });
});

describe('validateChainAdapter', () => {
  const adapter = {
    chain: 'base-sepolia',
    predictDepositAddress: (id: string) => `0x${id}`,
    getBalance: async () => 0n,
    getConfirmations: async () => 1,
    submitSweep: async () => ({ txHash: '0xtx' }),
  };

  it('accepts the minimal sweep surface', () => {
    expect(validateChainAdapter(adapter)).toEqual([]);
  });

  it('refuses adapters that expose key material', () => {
    for (const forbidden of ['dumpWallet', 'exportPrivateKey', 'getSeed']) {
      const problems = validateChainAdapter({ ...adapter, [forbidden]: () => 'x' });
      expect(problems.join(' '), forbidden).toContain('forbidden');
    }
  });

  it('reports missing methods and chain', () => {
    const problems = validateChainAdapter({ chain: '' });
    expect(problems.length).toBeGreaterThanOrEqual(5);
    expect(validateChainAdapter(null)).toEqual(['adapter is not an object']);
  });
});
