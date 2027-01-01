// W-securityBestPractices: tests proving the secure-randomness and
// key-storage settings the docs claim. Source-level on purpose: these
// are settings a refactor could silently weaken (a Math.random id, a
// lowered PBKDF2 count, a stored vault key), and each assertion names
// the file that must keep carrying the setting.
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const webSrc = join(root, 'apps/web/src');

function sourceFiles(dir) {
  const out = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) out.push(...sourceFiles(path));
    else if (/\.(ts|tsx)$/.test(entry.name) && !/\.test\.(ts|tsx)$/.test(entry.name)) {
      out.push(path);
    }
  }
  return out;
}

const read = (rel) => readFileSync(join(root, rel), 'utf8');

describe('secure randomness (W-securityBestPractices)', () => {
  test('Math.random survives only as retry jitter and broadcast nonces', () => {
    // Every remaining call site is timing jitter or a cross-tab
    // change nonce — never an id, token, salt, IV or key material.
    // A new file appearing here fails until its use is justified and
    // recorded in this list.
    const allowed = new Set([
      'apps/web/src/state/wallet-context.tsx',
      'apps/web/src/wallet/adapters/types.ts',
      'apps/web/src/wallet/price-feed-types.ts',
      'apps/web/src/wallet/price-feed.ts',
      'apps/web/src/wallet/price-helpers.ts',
      'apps/web/src/wallet/retry.ts',
      'apps/web/src/wallet/vault.ts',
    ]);
    const found = new Set();
    for (const file of sourceFiles(webSrc)) {
      // Call sites and injected defaults (`= Math.random,`); prose
      // mentions in comments do not match.
      if (/Math\.random\s*[(),;]/.test(readFileSync(file, 'utf8'))) {
        found.add(relative(root, file));
      }
    }
    assert.deepEqual([...found].sort(), [...allowed].sort());
  });

  test('local record ids come from crypto.getRandomValues', () => {
    const guards = read('apps/web/src/wallet/guards.ts');
    assert.match(guards, /export function secureRandomId/);
    assert.match(guards, /getRandomValues\.call\(globalThis\.crypto, bytes\)/);
    for (const rel of [
      'apps/web/src/wallet/address-book.ts',
      'apps/web/src/wallet/price-alerts.ts',
    ]) {
      assert.match(read(rel), /return secureRandomId\(\);/, rel);
    }
  });
});

describe('key-storage settings (W-securityBestPractices)', () => {
  test('vault KDF and cipher constants stay at the documented strength', () => {
    const vault = read('apps/web/src/wallet/vault.ts');
    assert.match(vault, /export const PBKDF2_ITERATIONS = 600_000;/);
    assert.match(vault, /const SALT_BYTES = 16;/);
    assert.match(vault, /const PBKDF2_HASH = 'SHA-256';/);
    assert.match(vault, /crypto\.getRandomValues\(new Uint8Array\(SALT_BYTES\)\)/);
    assert.match(vault, /crypto\.getRandomValues\(new Uint8Array\(IV_BYTES\)\)/);
    const cryptoModule = read('apps/web/src/wallet/vault-crypto.ts');
    assert.match(cryptoModule, /export const IV_BYTES = 12;/);
    assert.match(cryptoModule, /export const VAULT_CIPHER = 'AES-GCM';/);
    assert.match(cryptoModule, /export const VAULT_KEY_BITS = 256;/);
  });

  test('no code path stores the raw vault key', () => {
    const vault = read('apps/web/src/wallet/vault.ts');
    assert.match(vault, /export function removeLegacyStoredKey/);
    // The legacy key name may only be read for deletion, never written.
    assert.doesNotMatch(vault, /setItem\(\s*LEGACY_VAULT_KEY_STORAGE_KEY/);
    assert.doesNotMatch(vault, /setItem\(\s*'chameleonkit-vault-key'/);
    for (const file of sourceFiles(webSrc)) {
      const text = readFileSync(file, 'utf8');
      assert.doesNotMatch(
        text,
        /setItem\([^)]*vault-key/,
        relative(root, file),
      );
    }
  });
});
