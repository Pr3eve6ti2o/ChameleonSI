// probe-endpoints.mjs — scheduled endpoint + browser-CORS probe for
// the chain registry (audit rows A053/A060, 2026-12-26).
//
// Reads registry/chains.json and, for every rpcEndpoint (or the
// --chains subset), records:
//   - CORS: access-control-allow-origin from the OPTIONS preflight
//     OR from the actual response. Simple GET endpoints (mempool-
//     shaped APIs) need no preflight in a browser, and some serve
//     CORS only on real paths, not on a redirecting base path —
//     either header proves the browser can read the response.
//   - Liveness: POST eth_chainId for EVM chains (evmChainId set) and
//     verify the returned chain id equals the registry's — an
//     endpoint answering for the wrong chain is a failure, not a
//     pass. GET otherwise; HTTP status plus a short body class.
//     401/403/429/5xx and unreachable are failures; a 404/405 from a
//     non-EVM base path still proves the service is up.
// No keys, no credentials, dummy origin only. Exit code is non-zero
// when any probed endpoint fails liveness or lacks CORS, so a
// scheduled run surfaces drift instead of a dated one-off probe.
//
// Usage:
//   node scripts/probe-endpoints.mjs [--chains ronin,zetachain]
//     [--offset N] [--limit N] [--timeout-ms 8000] [--json]
// --offset/--limit slice the target list so a run can be chunked.

import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

/** Parse an eth_chainId JSON-RPC result ("0x1") to a number, else null. */
export function parseChainIdResult(text) {
  try {
    const parsed = JSON.parse(text);
    const result = parsed?.result;
    if (typeof result !== 'string' || !/^0x[0-9a-fA-F]+$/.test(result)) {
      return null;
    }
    return Number.parseInt(result, 16);
  } catch {
    return null;
  }
}

export function classifyProbe({
  status,
  allowOrigin,
  responseAllowOrigin = null,
  bodyClass,
  expectedChainId = null,
  reportedChainId = null,
}) {
  const cors =
    (typeof allowOrigin === 'string' && allowOrigin.length > 0) ||
    (typeof responseAllowOrigin === 'string' &&
      responseAllowOrigin.length > 0);
  let live;
  if (bodyClass === 'unreachable' || status === 0) {
    live = false;
  } else if (expectedChainId !== null) {
    // EVM: only a 200 eth_chainId answer for THIS chain is live.
    live =
      status >= 200 &&
      status < 300 &&
      bodyClass === 'json-rpc-result' &&
      reportedChainId === expectedChainId;
  } else {
    live =
      status < 500 && status !== 401 && status !== 403 && status !== 429;
  }
  return { live, cors, ok: live && cors };
}

export function probeTargets(chains, onlyIds) {
  const targets = [];
  for (const chain of chains) {
    if (onlyIds && !onlyIds.includes(chain.id)) continue;
    for (const url of chain.rpcEndpoints ?? []) {
      targets.push({
        chainId: chain.id,
        evm: chain.evmChainId != null,
        evmChainId: chain.evmChainId ?? null,
        url,
      });
    }
  }
  return targets;
}

/**
 * Bounded-concurrency map preserving input order. The registry has
 * ~190 endpoints; probing sequentially at an 8s timeout can outrun
 * the scheduled workflow window, so the schedule runs 12 at a time
 * (wave 2, A053). Order is preserved so reports diff cleanly.
 */
export async function mapWithConcurrency(items, limit, worker) {
  const results = new Array(items.length);
  let nextIndex = 0;
  const runners = Array.from(
    { length: Math.max(1, Math.min(limit, items.length)) },
    async () => {
      while (nextIndex < items.length) {
        const index = nextIndex;
        nextIndex += 1;
        results[index] = await worker(items[index], index);
      }
    },
  );
  await Promise.all(runners);
  return results;
}

async function probeOne(target, timeoutMs) {
  let allowOrigin = null;
  let responseAllowOrigin = null;
  let status = 0;
  let bodyClass;
  let reportedChainId = null;
  try {
    const preflight = await fetch(target.url, {
      method: 'OPTIONS',
      headers: {
        Origin: 'https://probe.invalid',
        'Access-Control-Request-Method': 'POST',
      },
      signal: AbortSignal.timeout(timeoutMs),
    });
    allowOrigin = preflight.headers.get('access-control-allow-origin');
  } catch {
    // Preflight failure is recorded through allowOrigin staying null;
    // the actual response may still carry CORS (simple requests).
  }
  try {
    const response = target.evm
      ? await fetch(target.url, {
          method: 'POST',
          headers: {
            'content-type': 'application/json',
            Origin: 'https://probe.invalid',
          },
          body: JSON.stringify({
            jsonrpc: '2.0',
            id: 1,
            method: 'eth_chainId',
            params: [],
          }),
          signal: AbortSignal.timeout(timeoutMs),
        })
      : await fetch(target.url, {
          method: 'GET',
          headers: { Origin: 'https://probe.invalid' },
          signal: AbortSignal.timeout(timeoutMs),
        });
    status = response.status;
    responseAllowOrigin = response.headers.get(
      'access-control-allow-origin',
    );
    const text = await response.text();
    bodyClass = text.includes('"result"')
      ? 'json-rpc-result'
      : text.includes('"error"')
        ? 'json-rpc-error'
        : 'other';
    if (target.evm) reportedChainId = parseChainIdResult(text);
  } catch {
    bodyClass = 'unreachable';
  }
  // Mempool/esplora-shaped bases (…/api) redirect the bare base to
  // API docs without CORS, while the paths the adapters actually
  // call (…/api/blocks/0, …/api/address/…) serve
  // access-control-allow-origin: *. Probe one real adapter path
  // before declaring CORS missing.
  if (!allowOrigin && !responseAllowOrigin && bodyClass !== 'unreachable') {
    try {
      const base = new URL(target.url);
      if (base.pathname.replace(/\/$/, '').endsWith('/api')) {
        const real = await fetch(`${target.url.replace(/\/$/, '')}/blocks/0`, {
          method: 'GET',
          headers: { Origin: 'https://probe.invalid' },
          signal: AbortSignal.timeout(timeoutMs),
        });
        responseAllowOrigin = real.headers.get(
          'access-control-allow-origin',
        );
        await real.text();
      }
    } catch {
      // Recorded through responseAllowOrigin staying null.
    }
  }
  const effectiveAllowOrigin = allowOrigin ?? responseAllowOrigin;
  return {
    ...target,
    status,
    allowOrigin: effectiveAllowOrigin,
    bodyClass,
    reportedChainId,
    ...classifyProbe({
      status,
      allowOrigin,
      responseAllowOrigin,
      bodyClass,
      expectedChainId: target.evmChainId,
      reportedChainId,
    }),
  };
}

function positiveIntArg(args, name, fallback) {
  const index = args.indexOf(name);
  if (index < 0) return fallback;
  const value = Number(args[index + 1]);
  if (!Number.isSafeInteger(value) || value < 0 || (name !== '--offset' && value === 0)) {
    console.error(`probe-endpoints: ${name} needs a positive integer`);
    process.exit(2);
  }
  return value;
}

async function main(argv) {
  const args = argv.slice(2);
  const value = (name) => {
    const index = args.indexOf(name);
    return index >= 0 ? args[index + 1] : undefined;
  };
  const onlyIds = value('--chains')?.split(',').filter(Boolean);
  const offset = positiveIntArg(args, '--offset', 0);
  const limit = positiveIntArg(args, '--limit', Infinity);
  const timeoutMs = positiveIntArg(args, '--timeout-ms', 8000);
  const registryPath = join(
    dirname(fileURLToPath(import.meta.url)),
    '..',
    'registry',
    'chains.json',
  );
  const parsed = JSON.parse(readFileSync(registryPath, 'utf8'));
  const chains = Array.isArray(parsed) ? parsed : parsed.chains;
  if (onlyIds) {
    const known = new Set(chains.map((chain) => chain.id));
    const unknown = onlyIds.filter((id) => !known.has(id));
    if (unknown.length > 0) {
      console.error(
        `probe-endpoints: unknown chain id(s): ${unknown.join(', ')}`,
      );
      process.exit(2);
    }
  }
  const targets = probeTargets(chains, onlyIds).slice(
    offset,
    limit === Infinity ? undefined : offset + limit,
  );
  if (targets.length === 0) {
    console.error('probe-endpoints: no targets selected');
    process.exit(2);
  }
  const concurrency = positiveIntArg(args, '--concurrency', 12);
  const results = await mapWithConcurrency(targets, concurrency, (target) =>
    probeOne(target, timeoutMs),
  );
  const failed = results.filter((result) => !result.ok);
  if (args.includes('--json')) {
    console.log(JSON.stringify({ probed: results.length, failed: failed.length, results }, null, 2));
  } else {
    for (const result of results) {
      console.log(
        `${result.ok ? 'OK  ' : 'FAIL'} ${result.chainId} ${result.url} status=${result.status} cors=${result.allowOrigin ?? 'none'} body=${result.bodyClass}` +
          (result.evm
            ? ` chainId=${result.reportedChainId ?? 'none'} expected=${result.evmChainId}`
            : ''),
      );
    }
    console.log(`probed ${results.length}, failed ${failed.length}`);
  }
  process.exitCode = failed.length > 0 ? 1 : 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  await main(process.argv);
}
