// Stored-mode HTTP handler: auth and input validation. No network —
// every case here is rejected before any RPC call is made.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

process.env.AUTOSWEEP_DESTINATION = '0x1111111111111111111111111111111111111111';
process.env.AUTOSWEEP_FACTORY = '0x2222222222222222222222222222222222222222';
process.env.AUTOSWEEP_RELAYER_PRIVATE_KEY = '0x' + '0'.repeat(63) + '1';
process.env.AUTOSWEEP_API_KEY = 'test-api-key-0123456789';
process.env.AUTOSWEEP_STATE = join(mkdtempSync(join(tmpdir(), 'autosweep-')), 'state.json');

const { handle } = await import('../src/server.mjs');
const auth = { 'x-api-key': process.env.AUTOSWEEP_API_KEY };

test('health is public, everything else requires the API key', async () => {
  assert.equal((await handle('GET', '/health', null, {})).status, 200);
  assert.equal((await handle('GET', '/invoices', null, {})).status, 401);
  assert.equal((await handle('GET', '/invoices', null, { 'x-api-key': 'wrong-key-0123456789' })).status, 401);
  assert.equal((await handle('GET', '/invoices', null, auth)).status, 200);
});

test('operator endpoints: chain toggle, requeue, manual refresh, summary', async () => {
  assert.equal((await handle('POST', '/chains', { chainId: 84532, enabled: false }, auth)).status, 200);
  assert.equal((await handle('POST', '/chains', { chainId: 84532, enabled: true }, auth)).status, 200);
  assert.equal((await handle('POST', '/chains', { chainId: 84532 }, auth)).status, 400);
  assert.equal((await handle('POST', '/requeue', { externalId: 'nope', chainId: 84532 }, auth)).status, 404);
  const refresh = await handle('POST', '/manual-refresh', {
    address: '0x1111111111111111111111111111111111111111',
    deployTxHash: 'ABCDEF'.padEnd(64, '0'),
  }, auth);
  assert.equal(refresh.status, 202);
  const again = await handle('POST', '/manual-refresh', {
    address: '0x1111111111111111111111111111111111111111',
    deployTxHash: '0x' + 'abcdef'.padEnd(64, '0'),
  }, auth);
  assert.equal(again.body.created, false, 'manual refresh dedupes by normalised hash');
  assert.equal((await handle('GET', '/balances/summary', null, auth)).status, 200);
  assert.equal((await handle('POST', '/invoices', {
    externalId: 'cust-1', chainId: 'tron-nile', usage: 'deposit',
  }, auth)).status, 400, 'Tron unconfigured is refused, not half-configured');
});

test('invoice creation validates externalId, chain and token before any RPC', async () => {
  for (const body of [
    { chainId: 84532 },
    { externalId: '', chainId: 84532 },
    { externalId: 'x'.repeat(129), chainId: 84532 },
    { externalId: 'order-1', chainId: 1 },
    { externalId: 'order-1', chainId: 84532, token: '0x123' },
    { externalId: 'order-1', chainId: 84532, token: '0x0000000000000000000000000000000000000000' },
  ]) {
    assert.equal((await handle('POST', '/invoices', body, auth)).status, 400, JSON.stringify(body));
  }
});
