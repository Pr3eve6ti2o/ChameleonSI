// Stored-mode HTTP handler: auth and input validation. No network —
// every case here is rejected before any RPC call is made.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { connect } from 'node:net';

process.env.AUTOSWEEP_DESTINATION = '0x1111111111111111111111111111111111111111';
process.env.AUTOSWEEP_FACTORY = '0x2222222222222222222222222222222222222222';
process.env.AUTOSWEEP_RELAYER_PRIVATE_KEY = '0x' + '0'.repeat(63) + '1';
process.env.AUTOSWEEP_API_KEY = 'test-api-key-0123456789';
process.env.AUTOSWEEP_FORWARDER_INIT_CODE_HASH = '0x' + 'ab'.repeat(32);
process.env.AUTOSWEEP_STATE = join(mkdtempSync(join(tmpdir(), 'autosweep-')), 'state.json');

const { handle, createRelayerServer } = await import('../src/server.mjs');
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
    // Invoice id in the deposit salt namespace would collide with
    // that deposit customer's address.
    { externalId: 'deposit:alice', chainId: 84532 },
    { externalId: 'deposit:alice', chainId: 84532, usage: 'invoice' },
  ]) {
    assert.equal((await handle('POST', '/invoices', body, auth)).status, 400, JSON.stringify(body));
  }
});

test('aborted and unauthenticated requests do not crash the server', async () => {
  const server = createRelayerServer();
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  const abortMidBody = (headers) => new Promise((resolve) => {
    const socket = connect(port, '127.0.0.1', () => {
      socket.write(
        'POST /invoices HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\n'
        + `Content-Length: 100\r\n${headers}\r\n{"externalId":"ord`,
      );
      // Close mid-body, as the original crash report did.
      setTimeout(() => { socket.destroy(); resolve(); }, 20);
    });
    socket.on('error', () => {});
  });
  try {
    await abortMidBody(''); // no API key
    await abortMidBody(`x-api-key: ${process.env.AUTOSWEEP_API_KEY}\r\n`);
    // Give the server a moment to (not) die, then prove it serves.
    await new Promise((resolve) => setTimeout(resolve, 50));
    const health = await fetch(`http://127.0.0.1:${port}/health`);
    assert.equal(health.status, 200);
    const noKey = await fetch(`http://127.0.0.1:${port}/invoices`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ externalId: 'order-1', chainId: 84532 }),
    });
    assert.equal(noKey.status, 401);
    const badId = await fetch(`http://127.0.0.1:${port}/invoices`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', ...auth },
      body: JSON.stringify({ externalId: 'deposit:alice', chainId: 84532 }),
    });
    assert.equal(badId.status, 400);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});

test('N-AS-05: factory change blocks issued records loudly, no silent skip', async () => {
  // A record issued under a previous factory: the stored sweep
  // must surface it as blocked (before any RPC), and replaying
  // its creation must conflict instead of returning the stranded
  // address as if nothing changed.
  writeFileSync(process.env.AUTOSWEEP_STATE, JSON.stringify({
    invoices: [{
      externalId: 'order-stranded', chainId: 84532, family: 'evm',
      usage: 'invoice', token: null,
      address: '0x3333333333333333333333333333333333333333',
      factory: '0x9999999999999999999999999999999999999999',
      destination: '0x1111111111111111111111111111111111111111',
      status: 'scheduled', dueAtMs: 0, attempts: 0, txs: [],
    }],
    manualRefreshJobs: [],
    disabledChains: [],
  }));
  const sweep = await handle('POST', '/sweep', null, auth);
  assert.equal(sweep.status, 200);
  const blocked = sweep.body.results.find((r) => r.externalId === 'order-stranded');
  assert.equal(blocked.action, 'blocked-config-changed', JSON.stringify(blocked));
  assert.match(blocked.error, /NOT swept by this configuration/);
  const replay = await handle('POST', '/invoices', {
    externalId: 'order-stranded', chainId: 84532,
  }, auth);
  assert.equal(replay.status, 409);
  assert.match(replay.body.error, /factory or destination changed/);
  // Health and reads answer without queueing behind sweeps.
  assert.equal((await handle('GET', '/health', null, {})).status, 200);
});
