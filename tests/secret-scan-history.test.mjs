// A065/B80: the full-history scanner passes a clean scratch
// repository and fails on a planted canary secret, reporting the
// commit and file only. The canary is built by concatenation so
// this test file itself stays clean under the working-tree scan.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, test } from 'node:test';
import {
  defaultRefs,
  scanHistory,
} from '../scripts/secret-scan-history.mjs';

function git(root, args) {
  execFileSync('git', ['-C', root, ...args], { encoding: 'utf8' });
}

describe('scanHistory()', () => {
  test('clean history passes with non-zero counts', () => {
    const root = mkdtempSync(join(tmpdir(), 'chameleonkit-history-'));
    git(root, ['init', '-q']);
    git(root, ['config', 'user.email', 'test@example.com']);
    git(root, ['config', 'user.name', 'Test']);
    writeFileSync(join(root, 'a.txt'), 'hello\n');
    git(root, ['add', 'a.txt']);
    git(root, ['commit', '-qm', 'clean']);
    const result = scanHistory(root);
    assert.ok(result.commits > 0);
    assert.ok(result.addedLines > 0);
    assert.deepEqual(result.hits, []);
  });

  test('a planted canary in history is found', () => {
    const root = mkdtempSync(join(tmpdir(), 'chameleonkit-history-'));
    git(root, ['init', '-q']);
    git(root, ['config', 'user.email', 'test@example.com']);
    git(root, ['config', 'user.name', 'Test']);
    const canary = 'xpr' + 'v' + '9'.repeat(110);
    writeFileSync(join(root, 'b.txt'), `key ${canary}\n`);
    git(root, ['add', 'b.txt']);
    git(root, ['commit', '-qm', 'canary']);
    const result = scanHistory(root);
    assert.equal(result.hits.length, 1);
    assert.match(result.hits[0], /^[0-9a-f]{8} b\.txt$/);
  });

  test('a canary only on gh-pages is found by default (A-SC3)', () => {
    const root = mkdtempSync(join(tmpdir(), 'chameleonkit-history-'));
    git(root, ['init', '-q']);
    git(root, ['config', 'user.email', 'test@example.com']);
    git(root, ['config', 'user.name', 'Test']);
    writeFileSync(join(root, 'a.txt'), 'hello\n');
    git(root, ['add', 'a.txt']);
    git(root, ['commit', '-qm', 'clean main']);
    git(root, ['checkout', '-qb', 'gh-pages']);
    const canary = 'xpr' + 'v' + '9'.repeat(110);
    writeFileSync(join(root, 'index.html'), `key ${canary}\n`);
    git(root, ['add', 'index.html']);
    git(root, ['commit', '-qm', 'published canary']);
    git(root, ['checkout', '-q', '-']);
    // HEAD-only scan misses it; the default refs include gh-pages.
    assert.deepEqual(scanHistory(root, ['HEAD']).hits, []);
    assert.ok(defaultRefs(root).includes('refs/heads/gh-pages'));
    const result = scanHistory(root);
    assert.equal(result.hits.length, 1);
    assert.match(result.hits[0], /^[0-9a-f]{8} index\.html$/);
  });
});
