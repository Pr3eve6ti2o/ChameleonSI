// Lane U script tests: DEV-19 capability matrix, DEV-21 unused
// report, F134 build hashes, DEV-38 lockfile digest.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { renderCapabilityMatrix } from '../scripts/generate-capability-matrix.mjs';
import { packageNameOf } from '../scripts/report-unused.mjs';
import { hashDirectory, renderManifest } from '../scripts/build-hashes.mjs';
import { diffLockfiles } from '../scripts/lockfile-digest.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

describe('generate-capability-matrix (DEV-19)', () => {
  test('renders sorted chains, short labels and totals', () => {
    const text = renderCapabilityMatrix({
      version: 4,
      updated: '2026-12-25',
      chainSupport: {
        eth: { operations: { create: 'IMPLEMENTED_AND_VERIFIED', history: 'NOT_SUPPORTED' } },
        btc: { operations: { create: 'DOCUMENTED_NOT_TESTED' } },
      },
    });
    assert.match(text, /\| btc \| documented \|/);
    assert.match(text, /\| eth \| verified \|/);
    assert.match(text, /- create: documented 1, verified 1 \(of 2\)/);
    assert.match(text, /- history: missing 1, — 1 \(of 2\)/);
  });

  test('committed matrix is current', () => {
    const out = execFileSync(
      'node',
      [join(root, 'scripts/generate-capability-matrix.mjs'), '--check'],
      { encoding: 'utf8' },
    );
    assert.match(out, /capability-matrix: OK/);
  });
});

describe('report-unused (DEV-21)', () => {
  test('packageNameOf handles scoped, subpath and relative specifiers', () => {
    assert.equal(packageNameOf('@noble/curves/secp256k1.js'), '@noble/curves');
    assert.equal(packageNameOf('react/jsx-runtime'), 'react');
    assert.equal(packageNameOf('./local'), null);
    assert.equal(packageNameOf('/absolute'), null);
  });

  test('baseline check passes on the committed tree', () => {
    const out = execFileSync(
      'node',
      [join(root, 'scripts/report-unused.mjs'), '--check'],
      { encoding: 'utf8' },
    );
    assert.match(out, /unused report: OK/);
  });
});

describe('build-hashes (F134)', () => {
  test('manifest is deterministic, sorted and content-addressed', () => {
    const dir = mkdtempSync(join(tmpdir(), 'chameleonkit-hashes-'));
    mkdirSync(join(dir, 'sub'));
    writeFileSync(join(dir, 'b.txt'), 'bee');
    writeFileSync(join(dir, 'sub/a.txt'), 'aye');
    const first = renderManifest(dir);
    const second = renderManifest(dir);
    assert.deepEqual(first, second);
    assert.deepEqual(
      first.files.map((f) => f.path),
      ['b.txt', 'sub/a.txt'],
    );
    assert.equal(first.fileCount, 2);
    assert.equal(first.totalBytes, 6);
    for (const file of first.files) assert.match(file.sha256, /^[0-9a-f]{64}$/);
    writeFileSync(join(dir, 'b.txt'), 'changed');
    assert.notEqual(hashDirectory(dir)[0].sha256, first.files[0].sha256);
  });
});

describe('lockfile-digest (DEV-38)', () => {
  const lock = (entries) => ({
    packages: Object.fromEntries(
      entries.map(([name, version, licence]) => [
        `node_modules/${name}`,
        { version, license: licence },
      ]),
    ),
  });

  test('reports added, removed, version and licence changes', () => {
    const diff = diffLockfiles(
      lock([['a', '1.0.0', 'MIT'], ['b', '2.0.0', 'MIT'], ['c', '3.0.0', 'MIT']]),
      lock([['a', '1.0.1', 'MIT'], ['c', '3.0.0', 'Apache-2.0'], ['d', '4.0.0', 'ISC']]),
    );
    assert.deepEqual(diff.added.map((e) => e.name), ['d']);
    assert.deepEqual(diff.removed.map((e) => e.name), ['b']);
    assert.deepEqual(diff.changed.map((e) => e.name), ['a', 'c']);
    assert.equal(diff.changed[1].to.licence, 'Apache-2.0');
  });

  test('identical lockfiles diff to nothing', () => {
    const same = lock([['a', '1.0.0', 'MIT']]);
    assert.deepEqual(diffLockfiles(same, same), { added: [], removed: [], changed: [] });
  });
});
