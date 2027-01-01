// Lane Z: DEV-01 faucet directory, DEV-10 RPC fault proxy,
// DEV-11 fixture sanitise/replay, DEV-15 support bundle and
// DEV-31 pull-request preview builds. Each check must refuse
// the drift or leak it exists for, not only pass on the
// committed files.
import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { mkdtempSync, readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import {
  checkFaucetDirectory,
  faucetsFor,
} from '../scripts/check-faucet-directory.mjs';
import {
  createFaultProxy,
  parseFaultProxyArgs,
} from '../scripts/rpc-fault-proxy.mjs';
import {
  checkFixture,
  createReplayServer,
  sanitiseValue,
} from '../scripts/fixture-tool.mjs';
import {
  buildSupportBundle,
  checkSupportBundle,
} from '../scripts/support-bundle.mjs';

function listen(server) {
  return new Promise((resolveListen) => {
    server.listen(0, '127.0.0.1', () =>
      resolveListen(`http://127.0.0.1:${server.address().port}`),
    );
  });
}

function close(server) {
  return new Promise((resolveClose) => server.close(resolveClose));
}

async function postJson(url, body) {
  const response = await fetch(url, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body),
  });
  return { status: response.status, headers: response.headers, text: await response.text() };
}

describe('DEV-01 faucet directory', () => {
  const directory = JSON.parse(
    readFileSync(new URL('../scripts/faucet-directory.json', import.meta.url), 'utf8'),
  );
  const registry = JSON.parse(
    readFileSync(new URL('../registry/chains.json', import.meta.url), 'utf8'),
  );
  const testnetIds = registry.testnets.map((chain) => chain.id);

  test('committed directory validates against the registry', () => {
    const { failures, covered, total } = checkFaucetDirectory(directory, testnetIds);
    assert.deepEqual(failures, []);
    assert.equal(total, testnetIds.length);
    assert.ok(covered > 0 && covered < total);
  });

  test('lookup puts the native gas faucet before stablecoin entries', () => {
    const entries = faucetsFor(directory, 'eth');
    assert.ok(entries.length > 1);
    assert.equal(entries[0].asset, 'native');
    assert.equal(entries.at(-1).asset, 'usdc');
    assert.deepEqual(faucetsFor(directory, 'btc'), []);
  });

  test('unknown chain, http URL and duplicate entries are refused', () => {
    const mutated = structuredClone(directory);
    mutated.chains.nope = [
      { name: 'X', url: 'http://example.invalid', asset: 'native', requirement: 'none stated here' },
    ];
    mutated.chains.eth.push(mutated.chains.eth[0]);
    const { failures } = checkFaucetDirectory(mutated, testnetIds);
    assert.ok(failures.some((f) => f.includes('not a registry testnet')));
    assert.ok(failures.some((f) => f.includes('must be https')));
    assert.ok(failures.some((f) => f.includes('duplicate')));
  });
});

describe('DEV-10 RPC fault proxy', () => {
  test('argument validation refuses bad upstream and fault', () => {
    assert.throws(() => parseFaultProxyArgs(['--upstream', 'ftp://x.invalid']));
    assert.throws(() =>
      parseFaultProxyArgs(['--upstream', 'http://127.0.0.1:1', '--fault', 'chaos']),
    );
    assert.throws(() =>
      parseFaultProxyArgs(['--upstream', 'http://127.0.0.1:1', '--fail-every', '0']),
    );
  });

  test('forwards untouched, then injects each fault deterministically', async () => {
    const upstream = createServer((request, response) => {
      response.writeHead(200, { 'content-type': 'application/json' });
      response.end(JSON.stringify({ jsonrpc: '2.0', id: 1, result: '0x1' }));
    });
    const upstreamUrl = await listen(upstream);
    try {
      for (const fault of ['http-500', 'http-429', 'malformed', 'rpc-error']) {
        const proxy = createFaultProxy(
          parseFaultProxyArgs([
            '--upstream', upstreamUrl, '--port', '0',
            '--fault', fault, '--fail-every', '2',
          ]),
        );
        const proxyUrl = await listen(proxy);
        try {
          const first = await postJson(proxyUrl, { jsonrpc: '2.0', id: 1, method: 'eth_chainId' });
          assert.equal(JSON.parse(first.text).result, '0x1', `${fault}: first request forwards`);
          const second = await postJson(proxyUrl, { jsonrpc: '2.0', id: 1, method: 'eth_chainId' });
          if (fault === 'http-500') assert.equal(second.status, 500);
          if (fault === 'http-429') {
            assert.equal(second.status, 429);
            assert.equal(second.headers.get('retry-after'), '1');
          }
          if (fault === 'malformed') assert.throws(() => JSON.parse(second.text));
          if (fault === 'rpc-error') assert.equal(JSON.parse(second.text).error.code, -32000);
          assert.equal(proxy.faultProxyStats.faults, 1);
          assert.equal(proxy.faultProxyStats.forwarded, 1);
        } finally {
          await close(proxy);
        }
      }
      const dropProxy = createFaultProxy(
        parseFaultProxyArgs(['--upstream', upstreamUrl, '--port', '0', '--fault', 'drop']),
      );
      const dropUrl = await listen(dropProxy);
      try {
        await assert.rejects(postJson(dropUrl, { jsonrpc: '2.0', id: 1, method: 'eth_chainId' }));
      } finally {
        await close(dropProxy);
      }
    } finally {
      await close(upstream);
    }
  });
});

describe('DEV-11 fixture sanitise and replay', () => {
  const raw = {
    version: 1,
    entries: [
      {
        request: { method: 'eth_chainId', params: [] },
        response: { jsonrpc: '2.0', id: 1, result: '0xaa36a7' },
      },
      {
        request: {
          method: 'eth_getBalance',
          params: ['0x0000000000000000000000000000000000000000', 'latest'],
          apiKey: 'provider-key-value',
          endpoint: 'https://rpc.example.invalid/v3?api_key=provider-key-value',
          headers: { authorization: 'Bearer provider-key-value' },
        },
        response: { jsonrpc: '2.0', id: 2, result: '0x0' },
      },
    ],
  };

  test('sanitisation removes keys and bearer tokens, keeps public data', () => {
    const sanitised = sanitiseValue(raw);
    const text = JSON.stringify(sanitised);
    assert.ok(!text.includes('provider-key-value'));
    assert.ok(text.includes('0xaa36a7'));
    assert.deepEqual(checkFixture(sanitised), []);
  });

  test('an unsanitised or duplicate fixture is refused', () => {
    assert.ok(checkFixture(raw).some((f) => f.includes('unsanitised')));
    const duplicate = sanitiseValue(raw);
    duplicate.entries.push(duplicate.entries[0]);
    assert.ok(checkFixture(duplicate).some((f) => f.includes('duplicate')));
  });

  test('replay answers recorded calls and errors on a miss', async () => {
    const server = createReplayServer(sanitiseValue(raw));
    const url = await listen(server);
    try {
      const hit = await postJson(url, { jsonrpc: '2.0', id: 9, method: 'eth_chainId', params: [] });
      assert.equal(JSON.parse(hit.text).result, '0xaa36a7');
      assert.equal(JSON.parse(hit.text).id, 9);
      const miss = await postJson(url, { jsonrpc: '2.0', id: 10, method: 'eth_blockNumber', params: [] });
      assert.match(JSON.parse(miss.text).error.message, /fixture miss/);
    } finally {
      await close(server);
    }
  });
});

describe('DEV-15 support bundle', () => {
  test('bundle carries versions and hashes, never environment values', () => {
    const root = mkdtempSync(join(tmpdir(), 'chameleonkit-support-'));
    mkdirSync(join(root, 'apps/web'), { recursive: true });
    writeFileSync(join(root, 'package.json'), JSON.stringify({ name: 'root-pkg', version: '1.0.0', engines: { node: '>=22 <23' } }));
    writeFileSync(join(root, 'apps/web/package.json'), JSON.stringify({ name: 'web-pkg', version: '2.0.0' }));
    const env = {
      CI: 'true',
      VITE_PROVIDER_KEY: 'provider-key-value',
      SOME_SECRET: 'another-secret-value',
    };
    const bundle = buildSupportBundle({
      root,
      env,
      now: new Date('2026-12-30T00:00:00.000Z'),
    });
    const text = JSON.stringify(bundle);
    assert.ok(!text.includes('provider-key-value'));
    assert.ok(!text.includes('another-secret-value'));
    assert.equal(bundle.environment.viteVariableCount, 1);
    assert.equal(bundle.environment.present.CI, true);
    assert.match(bundle.files['package.json'], /^[0-9a-f]{64}$/);
    assert.equal(bundle.files['package-lock.json'], null);
    assert.deepEqual(checkSupportBundle(bundle, env), []);
  });

  test('a bundle containing an environment value is refused', () => {
    const bundle = {
      version: 1,
      generatedAt: '2026-12-30T00:00:00.000Z',
      runtime: { node: 'v22.0.0' },
      note: 'provider-key-value',
    };
    assert.ok(
      checkSupportBundle(bundle, { KEY: 'provider-key-value' }).some((f) =>
        f.includes('environment value'),
      ),
    );
  });
});

describe('DEV-31 pull-request preview builds', () => {
  const workflow = readFileSync(
    new URL('../.github/workflows/pr-preview.yml', import.meta.url),
    'utf8',
  );

  test('preview is a read-only artefact build, never a deploy', () => {
    assert.match(workflow, /pull_request:/);
    assert.match(workflow, /permissions:\n  contents: read/);
    assert.ok(!/contents: write|pages: write|deploy/i.test(workflow.replace(/nothing is deployed|never a publishable|no preview host|Hosting a live preview[^\n]*/g, '')));
    assert.match(workflow, /upload-artifact@[0-9a-f]{40}/);
    assert.match(workflow, /retention-days: 7/);
    assert.match(workflow, /runs-on: ubuntu-24\.04/);
    assert.match(workflow, /timeout-minutes: 20/);
    for (const line of workflow.split('\n')) {
      if (line.includes('uses:')) {
        assert.match(line, /@[0-9a-f]{40}\b/, `unpinned action: ${line}`);
      }
    }
  });
});
