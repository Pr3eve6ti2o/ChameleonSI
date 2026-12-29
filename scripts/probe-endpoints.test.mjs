import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import {
  classifyProbe,
  mapWithConcurrency,
  parseChainIdResult,
  probeTargets,
} from './probe-endpoints.mjs';

describe('probe-endpoints', () => {
  test('classifies live+CORS as ok and missing CORS as failure', () => {
    assert.deepEqual(
      classifyProbe({ status: 200, allowOrigin: '*', bodyClass: 'json-rpc-result' }),
      { live: true, cors: true, ok: true },
    );
    assert.equal(
      classifyProbe({ status: 200, allowOrigin: null, bodyClass: 'json-rpc-result' }).ok,
      false,
    );
    assert.equal(
      classifyProbe({ status: 0, allowOrigin: '*', bodyClass: 'unreachable' }).ok,
      false,
    );
  });

  test('CORS on the actual response counts (simple GET, no preflight)', () => {
    assert.equal(
      classifyProbe({
        status: 200,
        allowOrigin: null,
        responseAllowOrigin: '*',
        bodyClass: 'other',
      }).ok,
      true,
    );
  });

  test('auth/rate-limit/server errors are not live; base-path 404/405 is', () => {
    for (const status of [401, 403, 429, 500, 503]) {
      assert.equal(
        classifyProbe({ status, allowOrigin: '*', bodyClass: 'other' }).live,
        false,
        `status ${status}`,
      );
    }
    for (const status of [200, 404, 405]) {
      assert.equal(
        classifyProbe({ status, allowOrigin: '*', bodyClass: 'other' }).live,
        true,
        `status ${status}`,
      );
    }
  });

  test('EVM liveness requires the registry chain id, not any answer', () => {
    const base = {
      status: 200,
      allowOrigin: '*',
      bodyClass: 'json-rpc-result',
      expectedChainId: 2020,
    };
    assert.equal(classifyProbe({ ...base, reportedChainId: 2020 }).ok, true);
    assert.equal(classifyProbe({ ...base, reportedChainId: 1 }).ok, false);
    assert.equal(classifyProbe({ ...base, reportedChainId: null }).ok, false);
    assert.equal(
      classifyProbe({ ...base, bodyClass: 'json-rpc-error', reportedChainId: 2020 }).ok,
      false,
    );
    assert.equal(
      classifyProbe({ ...base, status: 429, reportedChainId: 2020 }).ok,
      false,
    );
  });

  test('parseChainIdResult reads hex results and rejects the rest', () => {
    assert.equal(parseChainIdResult('{"jsonrpc":"2.0","id":1,"result":"0x7e4"}'), 2020);
    assert.equal(parseChainIdResult('{"error":{"code":-32601}}'), null);
    assert.equal(parseChainIdResult('not json'), null);
    assert.equal(parseChainIdResult('{"result":2020}'), null);
  });

  test('targets carry the EVM flag, chain id and honour the chain filter', () => {
    const chains = [
      { id: 'ronin', evmChainId: 2020, rpcEndpoints: ['https://a.example'] },
      { id: 'starknet', evmChainId: null, rpcEndpoints: ['https://b.example'] },
    ];
    assert.deepEqual(probeTargets(chains, ['ronin']), [
      { chainId: 'ronin', evm: true, evmChainId: 2020, url: 'https://a.example' },
    ]);
    assert.equal(probeTargets(chains)[1].evm, false);
    assert.equal(probeTargets(chains)[1].evmChainId, null);
  });

  test('bounded concurrency preserves order and the limit', async () => {
    let inFlight = 0;
    let peak = 0;
    const items = Array.from({ length: 40 }, (_, i) => i);
    const results = await mapWithConcurrency(items, 5, async (item) => {
      inFlight += 1;
      peak = Math.max(peak, inFlight);
      await new Promise((resolve) => setTimeout(resolve, item % 3));
      inFlight -= 1;
      return item * 2;
    });
    assert.deepEqual(results, items.map((item) => item * 2));
    assert.ok(peak <= 5, `peak concurrency ${peak} exceeds limit 5`);
    assert.ok(peak > 1, 'probe must actually run concurrently');
    assert.deepEqual(await mapWithConcurrency([], 12, async () => 1), []);
  });
});
