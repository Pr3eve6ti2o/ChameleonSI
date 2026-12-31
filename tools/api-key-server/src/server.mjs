#!/usr/bin/env node
// Optional self-hostable chk_ verification server (A-L4). Zero
// dependencies, Node >= 22. NOT required by ChameleonSI: the default
// deployment has no server. Run this only if you choose to operate
// your own watch-only merchant server.
//
// Configuration (environment only; no key material in argv, which
// other processes can read):
//   CHAMELEONKIT_API_KEY_HASHES   enrolled hashes: comma-separated SHA-256
//                         hex, or a JSON array of {id, hash, revoked?}
//   CHAMELEONKIT_API_KEY_PEPPER   optional server-only pepper (>= 16 chars);
//                         must match the pepper used at enrolment
//   HOST                  default 127.0.0.1 (put a TLS reverse
//                         proxy in front before exposing remotely;
//                         a chk_ key over plain HTTP is a leaked key)
//   PORT                  default 8787
//
// Endpoints:
//   GET  /healthz                 -> { ok, authConfigured }
//   POST /v1/verify               Authorization: Bearer chk_...
//                                 -> { verified: true, keyId } | 401
//   POST /v1/watch-addresses      same auth; JSON { chain, address }
//                                 example protected route, in-memory
//                                 only, watch-only (secret-shaped
//                                 values are refused)
//
// The presented key and the enrolled hashes are never logged.
import { createServer } from 'node:http';
import { pathToFileURL } from 'node:url';
import {
  isWellFormedApiKey,
  looksLikeSecretMaterial,
  parseEnrolledHashes,
  verifyApiKey,
} from './verify.mjs';

const MAX_BODY_BYTES = 16_384;
// Fixed-window limit per client address: verification is cheap, but
// an unauthenticated endpoint still gets a ceiling.
const RATE_LIMIT = 60;
const RATE_WINDOW_MS = 60_000;

export function loadConfig(env = process.env) {
  const records = parseEnrolledHashes(
    env.CHAMELEONKIT_API_KEY_HASHES ?? env.BAWA_API_KEY_HASHES ?? '',
  );
  const pepper =
    env.CHAMELEONKIT_API_KEY_PEPPER ?? env.BAWA_API_KEY_PEPPER ?? '';
  if (pepper !== '' && pepper.length < 16) {
    throw new Error('CHAMELEONKIT_API_KEY_PEPPER must be at least 16 characters.');
  }
  const port = Number(env.PORT ?? '8787');
  if (!Number.isInteger(port) || port < 0 || port > 65_535) {
    throw new Error('PORT must be an integer between 0 and 65535.');
  }
  return { records, pepper, host: env.HOST ?? '127.0.0.1', port };
}

function sendJson(res, status, body) {
  const payload = JSON.stringify(body);
  res.writeHead(status, {
    'content-type': 'application/json',
    'content-length': Buffer.byteLength(payload),
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
  });
  res.end(payload);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        reject(new Error('body too large'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

export function createApiKeyServer(config) {
  const { records, pepper } = config;
  const watchAddresses = [];
  const windows = new Map();

  function rateLimited(client) {
    const now = Date.now();
    const window = windows.get(client);
    if (window === undefined || now - window.start >= RATE_WINDOW_MS) {
      windows.set(client, { start: now, count: 1 });
      return false;
    }
    window.count += 1;
    return window.count > RATE_LIMIT;
  }

  function authenticate(req) {
    // A key in the URL would land in proxy and browser logs.
    if ((req.url ?? '').includes('chk_') || (req.url ?? '').includes('bwk_'))
      return null;
    const header = req.headers.authorization ?? '';
    const match = /^Bearer ([^ ]+)$/.exec(header);
    if (match === null || !isWellFormedApiKey(match[1])) return null;
    return verifyApiKey(match[1], records, pepper);
  }

  return createServer(async (req, res) => {
    try {
      const url = new URL(req.url ?? '/', 'http://localhost');
      if (req.method === 'GET' && url.pathname === '/healthz') {
        sendJson(res, 200, { ok: true, authConfigured: records.length > 0 });
        return;
      }
      if (req.method !== 'POST' || !['/v1/verify', '/v1/watch-addresses'].includes(url.pathname)) {
        sendJson(res, 404, { error: 'not found' });
        return;
      }
      if (rateLimited(req.socket.remoteAddress ?? 'unknown')) {
        sendJson(res, 429, { error: 'too many requests' });
        return;
      }
      const keyId = authenticate(req);
      if (keyId === null) {
        // One generic refusal: malformed, unknown and revoked keys
        // are indistinguishable to the caller.
        sendJson(res, 401, { verified: false, error: 'unauthorised' });
        return;
      }
      if (url.pathname === '/v1/verify') {
        sendJson(res, 200, { verified: true, keyId });
        return;
      }
      let body;
      try {
        body = JSON.parse(await readBody(req));
      } catch {
        sendJson(res, 400, { error: 'invalid JSON body' });
        return;
      }
      const chain = body?.chain;
      const address = body?.address;
      if (
        typeof chain !== 'string' ||
        typeof address !== 'string' ||
        chain.trim() === '' ||
        address.trim() === '' ||
        chain.length > 64 ||
        address.length > 256 ||
        looksLikeSecretMaterial(chain) ||
        looksLikeSecretMaterial(address)
      ) {
        sendJson(res, 400, {
          error: 'chain and a watch-only address are required; secret material is refused',
        });
        return;
      }
      // Example only: in-memory, lost on restart. A real merchant
      // server persists this in its own store and watches the
      // address; it still never holds seed material.
      watchAddresses.push({ keyId, chain, address });
      sendJson(res, 201, { registered: true, keyId, chain, address });
    } catch {
      sendJson(res, 500, { error: 'internal error' });
    }
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  let config;
  try {
    config = loadConfig();
  } catch (error) {
    console.error(`api-key-server: ${error.message}`);
    process.exit(1);
  }
  createApiKeyServer(config).listen(config.port, config.host, () => {
    console.log(
      `api-key-server listening on ${config.host}:${config.port} ` +
        `(${config.records.length} enrolled key hash(es), pepper ${config.pepper ? 'on' : 'off'})`,
    );
  });
}
