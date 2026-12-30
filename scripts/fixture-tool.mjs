#!/usr/bin/env node
// fixture-tool.mjs — DEV-11 fixture capture, sanitisation
// and replay utility.
//
// A recorded RPC exchange is only safe to commit after the
// credentials in it are removed: provider keys hide in URL
// paths and query strings, Authorization headers, and JSON
// fields. This tool owns that step and the replay half:
//
//   node scripts/fixture-tool.mjs sanitise raw.json fixture.json
//   node scripts/fixture-tool.mjs check fixture.json
//   node scripts/fixture-tool.mjs replay fixture.json --port 8547
//
// Fixture shape: { version: 1, entries: [{ request:
// { method, params }, response }] } where response is the
// recorded JSON-RPC response object. Sanitisation replaces
// the value of every sensitively named field, every sensitive
// URL query parameter and every Bearer token with
// "[redacted]"; it deliberately does not redact bare hashes
// or addresses, which are the public data a fixture exists
// to pin. Replay answers an exact method+params match from
// the fixture on loopback and returns a JSON-RPC error for
// anything unrecorded, so a test can never silently reach a
// live endpoint through the replay server.
import { createServer } from 'node:http';
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

export const REDACTED = '[redacted]';

const SENSITIVE_KEY =
  /(api[-_]?key|secret|token|authorization|password|passphrase|mnemonic|private[-_]?key|seed|xprv|credential)/i;
const BEARER = /Bearer\s+[A-Za-z0-9._~+/=-]+/g;

/** Sanitise one string: Bearer tokens and URL query secrets. */
export function sanitiseString(value) {
  let result = value.replace(BEARER, `Bearer ${REDACTED}`);
  try {
    const url = new URL(result);
    let changed = false;
    for (const name of [...url.searchParams.keys()]) {
      if (SENSITIVE_KEY.test(name)) {
        url.searchParams.set(name, REDACTED);
        changed = true;
      }
    }
    if (url.username || url.password) {
      url.username = '';
      url.password = '';
      changed = true;
    }
    if (changed) result = url.toString();
  } catch {
    // Not a URL; the Bearer pass above is the whole job.
  }
  return result;
}

/** Deep-sanitise any JSON value. Returns a new value. */
export function sanitiseValue(value) {
  if (typeof value === 'string') return sanitiseString(value);
  if (Array.isArray(value)) return value.map(sanitiseValue);
  if (typeof value === 'object' && value !== null) {
    const result = {};
    for (const [key, entry] of Object.entries(value)) {
      result[key] = SENSITIVE_KEY.test(key)
        ? REDACTED
        : sanitiseValue(entry);
    }
    return result;
  }
  return value;
}

/** Validate the fixture shape. Returns failure strings. */
export function checkFixture(fixture) {
  const failures = [];
  if (fixture?.version !== 1) failures.push('fixture version must be 1');
  if (!Array.isArray(fixture?.entries) || fixture.entries.length === 0) {
    failures.push('fixture entries must be a non-empty array');
    return failures;
  }
  const keys = new Set();
  fixture.entries.forEach((entry, index) => {
    if (typeof entry?.request?.method !== 'string') {
      failures.push(`entries[${index}]: request.method is required`);
    }
    if (!('response' in (entry ?? {}))) {
      failures.push(`entries[${index}]: response is required`);
    }
    const key = replayKey(entry?.request?.method, entry?.request?.params);
    if (keys.has(key)) {
      failures.push(`entries[${index}]: duplicate request ${entry?.request?.method}`);
    }
    keys.add(key);
  });
  // A fixture that still changes under sanitisation was never
  // sanitised; refuse it rather than replaying a secret.
  if (JSON.stringify(sanitiseValue(fixture)) !== JSON.stringify(fixture)) {
    failures.push('fixture still contains unsanitised values; run sanitise');
  }
  return failures;
}

/** Stable replay key for a method + params pair. */
export function replayKey(method, params) {
  return `${method}\n${stableStringify(params ?? null)}`;
}

function stableStringify(value) {
  if (Array.isArray(value)) {
    return `[${value.map(stableStringify).join(',')}]`;
  }
  if (typeof value === 'object' && value !== null) {
    const keys = Object.keys(value).sort();
    return `{${keys
      .map((key) => `${JSON.stringify(key)}:${stableStringify(value[key])}`)
      .join(',')}}`;
  }
  return JSON.stringify(value);
}

/**
 * Create (but do not listen) the replay server. Exact
 * method+params matches answer with the recorded response
 * (id rewritten to the caller's); anything else is a
 * JSON-RPC error, never a live call.
 */
export function createReplayServer(fixture) {
  const byKey = new Map(
    fixture.entries.map((entry) => [
      replayKey(entry.request.method, entry.request.params),
      entry.response,
    ]),
  );
  return createServer((request, response) => {
    const chunks = [];
    request.on('data', (chunk) => chunks.push(chunk));
    request.on('end', () => {
      let call;
      try {
        call = JSON.parse(Buffer.concat(chunks).toString('utf8'));
      } catch {
        response.writeHead(400, { 'content-type': 'application/json' });
        response.end(
          JSON.stringify({
            jsonrpc: '2.0',
            id: null,
            error: { code: -32700, message: 'parse error' },
          }),
        );
        return;
      }
      const recorded = byKey.get(replayKey(call?.method, call?.params));
      response.writeHead(200, { 'content-type': 'application/json' });
      if (recorded === undefined) {
        response.end(
          JSON.stringify({
            jsonrpc: '2.0',
            id: call?.id ?? null,
            error: {
              code: -32000,
              message: `fixture miss: ${call?.method ?? '(no method)'} not recorded`,
            },
          }),
        );
        return;
      }
      response.end(
        JSON.stringify({ ...recorded, id: call?.id ?? recorded.id ?? null }),
      );
    });
  });
}

function readFixture(path) {
  return JSON.parse(readFileSync(path, 'utf8'));
}

function main() {
  const [mode, input, output] = process.argv.slice(2);
  if (mode === 'sanitise' && input && output) {
    const sanitised = sanitiseValue(readFixture(input));
    const failures = checkFixture(sanitised);
    if (failures.length > 0) {
      for (const failure of failures) console.error(failure);
      process.exit(1);
    }
    writeFileSync(output, `${JSON.stringify(sanitised, null, 2)}\n`);
    console.log(`fixture-tool: sanitised ${sanitised.entries.length} entries`);
    return;
  }
  if (mode === 'check' && input) {
    const failures = checkFixture(readFixture(input));
    if (failures.length > 0) {
      for (const failure of failures) console.error(failure);
      process.exit(1);
    }
    console.log('fixture-tool: fixture is valid and sanitised');
    return;
  }
  if (mode === 'replay' && input) {
    const fixture = readFixture(input);
    const failures = checkFixture(fixture);
    if (failures.length > 0) {
      for (const failure of failures) console.error(failure);
      process.exit(1);
    }
    const portFlag = process.argv.indexOf('--port');
    const port = portFlag === -1 ? 8547 : Number(process.argv[portFlag + 1]);
    const server = createReplayServer(fixture);
    server.listen(port, '127.0.0.1', () => {
      console.log(
        `fixture-tool: replaying ${fixture.entries.length} entries on ` +
          `http://127.0.0.1:${server.address().port}`,
      );
    });
    return;
  }
  console.error(
    'usage: fixture-tool.mjs sanitise <in.json> <out.json> | ' +
      'check <fixture.json> | replay <fixture.json> [--port N]',
  );
  process.exit(1);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
