import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  hashApiKey,
  isWellFormedApiKey,
  looksLikeSecretMaterial,
  parseEnrolledHashes,
  verifyApiKey,
} from '../src/verify.mjs';
import { createApiKeyServer, loadConfig } from '../src/server.mjs';

// Constructed test credential: correct shape, never a real key, and
// assertions check properties only — the value is never printed.
const TEST_KEY = `chk_${'A'.repeat(43)}`;
const LEGACY_TEST_KEY = `bwk_${'A'.repeat(43)}`;
const OTHER_KEY = `chk_${'B'.repeat(43)}`;
const PEPPER = 'test-pepper-0123456789';

test('key format matches the wallet derivation shape', () => {
  assert.equal(isWellFormedApiKey(TEST_KEY), true);
  assert.equal(isWellFormedApiKey(LEGACY_TEST_KEY), true);
  assert.equal(isWellFormedApiKey('chk_short'), false);
  assert.equal(isWellFormedApiKey(`chk_${'A'.repeat(44)}`), false);
  assert.equal(isWellFormedApiKey(`chk_${'!'.repeat(43)}`), false);
  assert.equal(isWellFormedApiKey(''), false);
  assert.equal(isWellFormedApiKey(null), false);
});

test('hashing refuses non-key material', () => {
  assert.throws(() => hashApiKey('word '.repeat(24).trim()));
  assert.throws(() => hashApiKey(`xpub${'1'.repeat(100)}`));
  assert.throws(() => hashApiKey(''));
});

test('hash is deterministic, pepper-separated and not the key', () => {
  const plain = hashApiKey(TEST_KEY);
  assert.match(plain, /^[0-9a-f]{64}$/);
  assert.equal(hashApiKey(TEST_KEY), plain);
  assert.notEqual(hashApiKey(OTHER_KEY), plain);
  assert.notEqual(hashApiKey(TEST_KEY, PEPPER), plain);
  assert.equal(plain.includes(TEST_KEY), false);
});

test('verify accepts the enrolled key and refuses everything else', () => {
  const records = parseEnrolledHashes(
    JSON.stringify([
      { id: 'shop-1', hash: hashApiKey(TEST_KEY, PEPPER) },
      { id: 'old', hash: hashApiKey(OTHER_KEY, PEPPER), revoked: true },
    ]),
  );
  assert.equal(verifyApiKey(TEST_KEY, records, PEPPER), 'shop-1');
  // Legacy prefix, same body: verifies against the chk_ enrolment.
  assert.equal(verifyApiKey(LEGACY_TEST_KEY, records, PEPPER), 'shop-1');
  assert.equal(verifyApiKey(OTHER_KEY, records, PEPPER), null); // revoked
  assert.equal(verifyApiKey(TEST_KEY, records), null); // wrong pepper
  assert.equal(verifyApiKey('chk_short', records, PEPPER), null);
  assert.equal(verifyApiKey('', records, PEPPER), null);
});

test('enrolled-hash parsing fails closed', () => {
  assert.throws(() => parseEnrolledHashes(''));
  assert.throws(() => parseEnrolledHashes('not-a-hash'));
  assert.throws(() => parseEnrolledHashes('[]'));
  assert.throws(() =>
    parseEnrolledHashes(
      JSON.stringify([
        { id: 'a', hash: hashApiKey(TEST_KEY) },
        { id: 'a', hash: hashApiKey(OTHER_KEY) },
      ]),
    ),
  );
  const bare = parseEnrolledHashes(hashApiKey(TEST_KEY));
  assert.equal(bare[0].id, 'key-1');
  assert.equal(verifyApiKey(TEST_KEY, bare), 'key-1');
});

test('watch-only guard refuses secret-shaped values', () => {
  assert.equal(looksLikeSecretMaterial(TEST_KEY), true);
  assert.equal(looksLikeSecretMaterial(`xprv${'1'.repeat(100)}`), true);
  assert.equal(looksLikeSecretMaterial('alpha '.repeat(12).trim()), true);
  assert.equal(looksLikeSecretMaterial('0x0000000000000000000000000000000000000000'), false);
});

test('server verifies over HTTP and refuses secret material', async () => {
  const config = loadConfig({
    CHAMELEONKIT_API_KEY_HASHES: JSON.stringify([
      { id: 'shop-1', hash: hashApiKey(TEST_KEY, PEPPER) },
    ]),
    CHAMELEONKIT_API_KEY_PEPPER: PEPPER,
    PORT: '0',
  });
  const server = createApiKeyServer(config);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  try {
    const health = await fetch(`${base}/healthz`);
    assert.equal(health.status, 200);
    assert.deepEqual(await health.json(), { ok: true, authConfigured: true });

    const noAuth = await fetch(`${base}/v1/verify`, { method: 'POST' });
    assert.equal(noAuth.status, 401);

    const wrong = await fetch(`${base}/v1/verify`, {
      method: 'POST',
      headers: { authorization: `Bearer ${OTHER_KEY}` },
    });
    assert.equal(wrong.status, 401);

    const ok = await fetch(`${base}/v1/verify`, {
      method: 'POST',
      headers: { authorization: `Bearer ${TEST_KEY}` },
    });
    assert.equal(ok.status, 200);
    assert.deepEqual(await ok.json(), { verified: true, keyId: 'shop-1' });

    const registered = await fetch(`${base}/v1/watch-addresses`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${TEST_KEY}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        chain: 'ethereum',
        address: '0x0000000000000000000000000000000000000000',
      }),
    });
    assert.equal(registered.status, 201);

    const secret = await fetch(`${base}/v1/watch-addresses`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${TEST_KEY}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({ chain: 'ethereum', address: TEST_KEY }),
    });
    assert.equal(secret.status, 400);
  } finally {
    server.close();
  }
});

test('config fails closed without hashes or with a short pepper', () => {
  assert.throws(() => loadConfig({}));
  assert.throws(() =>
    loadConfig({ CHAMELEONKIT_API_KEY_HASHES: hashApiKey(TEST_KEY), CHAMELEONKIT_API_KEY_PEPPER: 'short' }),
  );
});
