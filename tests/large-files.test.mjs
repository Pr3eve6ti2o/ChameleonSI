// A-SC34: the large-binary gate passes on the current tree and
// the allowlist names exactly the known committed binaries.
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

test('check-large-files passes on the current tree', () => {
  const out = execFileSync(
    process.execPath,
    [join(root, 'scripts/check-large-files.mjs')],
    { cwd: root, encoding: 'utf8' },
  );
  assert.match(out, /none over limit unlisted/);
});

test('allowlist is the APK and the Wallet Core AAR only', () => {
  const script = readFileSync(
    join(root, 'scripts/check-large-files.mjs'),
    'utf8',
  );
  const entries = [...script.matchAll(/"(apps\/[^"]+)"/g)].map((m) => m[1]);
  assert.deepEqual(entries.sort(), [
    'apps/android/ChameleonSI-0.10.88.apk',
    'apps/android/app/libs/wallet-core-4.11.2.aar',
  ]);
});
