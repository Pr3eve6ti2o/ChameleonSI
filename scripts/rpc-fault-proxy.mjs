#!/usr/bin/env node
// rpc-fault-proxy.mjs — DEV-10 RPC fault-injection proxy for
// local development.
//
// Wallet code must survive a misbehaving RPC endpoint: slow
// answers, HTTP 500/429, malformed JSON, JSON-RPC errors and
// dropped connections. Reproducing those against a real
// provider is flaky and can burn a rate limit, so this proxy
// sits between the app and one upstream endpoint on loopback
// and injects one deterministic fault. It binds 127.0.0.1
// only, forwards method, path, body and non-host headers
// unchanged when no fault fires, and never logs bodies or
// headers (an upstream URL or header can carry a key).
//
//   node scripts/rpc-fault-proxy.mjs \
//     --upstream https://example.invalid/rpc \
//     --port 8546 --fault http-429 --fail-every 3
//
// Faults: none, delay (--delay-ms), http-500, http-429,
// malformed, rpc-error, drop. --fail-every N fires the fault
// on every Nth request and forwards the rest, which is how a
// failover path is exercised deterministically.
import { createServer } from 'node:http';
import { fileURLToPath } from 'node:url';

export const FAULTS = [
  'none',
  'delay',
  'http-500',
  'http-429',
  'malformed',
  'rpc-error',
  'drop',
];

/** Parse and validate CLI arguments. Throws on bad input. */
export function parseFaultProxyArgs(argv) {
  const options = { port: 8546, fault: 'none', delayMs: 2000, failEvery: 1 };
  for (let i = 0; i < argv.length; i += 1) {
    const flag = argv[i];
    const value = argv[i + 1];
    if (flag === '--upstream') options.upstream = value;
    else if (flag === '--port') options.port = Number(value);
    else if (flag === '--fault') options.fault = value;
    else if (flag === '--delay-ms') options.delayMs = Number(value);
    else if (flag === '--fail-every') options.failEvery = Number(value);
    else throw new Error(`unknown argument: ${flag}`);
    i += 1;
  }
  let upstream;
  try {
    upstream = new URL(options.upstream);
  } catch {
    throw new Error('--upstream must be a valid http(s) URL');
  }
  if (upstream.protocol !== 'http:' && upstream.protocol !== 'https:') {
    throw new Error('--upstream must be a valid http(s) URL');
  }
  if (!FAULTS.includes(options.fault)) {
    throw new Error(`--fault must be one of: ${FAULTS.join(', ')}`);
  }
  if (!Number.isInteger(options.port) || options.port < 0 || options.port > 65535) {
    throw new Error('--port must be an integer between 0 and 65535');
  }
  if (!Number.isFinite(options.delayMs) || options.delayMs < 0) {
    throw new Error('--delay-ms must be a non-negative number');
  }
  if (!Number.isInteger(options.failEvery) || options.failEvery < 1) {
    throw new Error('--fail-every must be a positive integer');
  }
  options.upstream = upstream.toString();
  return options;
}

function readBody(request) {
  return new Promise((resolveBody, reject) => {
    const chunks = [];
    request.on('data', (chunk) => chunks.push(chunk));
    request.on('end', () => resolveBody(Buffer.concat(chunks)));
    request.on('error', reject);
  });
}

function jsonRpcId(body) {
  try {
    const parsed = JSON.parse(body.toString('utf8'));
    return parsed?.id ?? null;
  } catch {
    return null;
  }
}

/**
 * Create (but do not listen) the fault-injection proxy.
 * `fetchImpl` is injectable for tests; production uses the
 * global fetch. The returned server counts requests on
 * `server.faultProxyStats` for test assertions.
 */
export function createFaultProxy(options, fetchImpl = fetch) {
  const stats = { requests: 0, faults: 0, forwarded: 0 };
  const server = createServer(async (request, response) => {
    stats.requests += 1;
    const fires =
      options.fault !== 'none' && stats.requests % options.failEvery === 0;
    const body = await readBody(request).catch(() => Buffer.alloc(0));
    if (fires) {
      stats.faults += 1;
      if (options.fault === 'drop') {
        request.socket.destroy();
        return;
      }
      if (options.fault === 'delay') {
        await new Promise((resolveDelay) =>
          setTimeout(resolveDelay, options.delayMs),
        );
      } else if (options.fault === 'http-500') {
        response.writeHead(500, { 'content-type': 'text/plain' });
        response.end('injected fault: http-500');
        return;
      } else if (options.fault === 'http-429') {
        response.writeHead(429, {
          'content-type': 'text/plain',
          'retry-after': '1',
        });
        response.end('injected fault: http-429');
        return;
      } else if (options.fault === 'malformed') {
        response.writeHead(200, { 'content-type': 'application/json' });
        response.end('{"jsonrpc":"2.0","result":');
        return;
      } else if (options.fault === 'rpc-error') {
        response.writeHead(200, { 'content-type': 'application/json' });
        response.end(
          JSON.stringify({
            jsonrpc: '2.0',
            id: jsonRpcId(body),
            error: { code: -32000, message: 'injected fault: rpc-error' },
          }),
        );
        return;
      }
    }
    stats.forwarded += 1;
    const headers = { ...request.headers };
    delete headers.host;
    delete headers['content-length'];
    try {
      const upstreamResponse = await fetchImpl(options.upstream, {
        method: request.method,
        headers,
        body: body.length > 0 ? body : undefined,
      });
      const payload = Buffer.from(await upstreamResponse.arrayBuffer());
      const responseHeaders = {};
      upstreamResponse.headers.forEach((value, name) => {
        if (name !== 'content-length' && name !== 'transfer-encoding') {
          responseHeaders[name] = value;
        }
      });
      response.writeHead(upstreamResponse.status, responseHeaders);
      response.end(payload);
    } catch {
      // The upstream is unreachable; say so without echoing the
      // URL, which can carry a provider key in its path.
      response.writeHead(502, { 'content-type': 'text/plain' });
      response.end('fault proxy: upstream unreachable');
    }
  });
  server.faultProxyStats = stats;
  return server;
}

function main() {
  let options;
  try {
    options = parseFaultProxyArgs(process.argv.slice(2));
  } catch (error) {
    console.error(`rpc-fault-proxy: ${error.message}`);
    process.exit(1);
  }
  const server = createFaultProxy(options);
  server.listen(options.port, '127.0.0.1', () => {
    const { port } = server.address();
    console.log(
      `rpc-fault-proxy: http://127.0.0.1:${port} fault=${options.fault} ` +
        `fail-every=${options.failEvery} delay-ms=${options.delayMs}`,
    );
  });
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
