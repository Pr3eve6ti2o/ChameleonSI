// A116/B80: external-link extraction is exact and non-vacuous.
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, test } from 'node:test';
import {
  collectExternalUrls,
  extractExternalUrls,
} from '../scripts/check-external-links.mjs';

describe('extractExternalUrls()', () => {
  test('extracts, trims punctuation and dedupes', () => {
    const urls = extractExternalUrls(
      'See [a](https://example.com/a), https://example.com/b. ' +
        'Again https://example.com/a and mailto:x@example.com.',
    );
    assert.deepEqual(urls, [
      'https://example.com/a',
      'https://example.com/b',
    ]);
  });

  test('collects across markdown files with a source file each', () => {
    const root = mkdtempSync(join(tmpdir(), 'chameleonkit-links-'));
    writeFileSync(join(root, 'a.md'), 'https://example.com/one\n');
    writeFileSync(join(root, 'b.md'), 'https://example.com/two\n');
    const byUrl = collectExternalUrls(root);
    assert.equal(byUrl.size, 2);
    assert.equal(byUrl.get('https://example.com/one'), 'a.md');
  });
});
