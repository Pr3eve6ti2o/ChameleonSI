// H06/B77/B80: vector fixtures ship in the tree with expected
// counts asserted, so a missing or truncated fixture file fails
// loudly instead of silently lowering a pass count. Counts are
// unique fixtures, counted once.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const vectors = JSON.parse(
  readFileSync(join(root, 'test/fixture-oracle-vectors.json'), 'utf8'),
);

describe('fixture-oracle vectors', () => {
  test('expected counts are present and non-zero', () => {
    assert.deepEqual(Object.keys(vectors.FIXTURES).sort(), [
      'btc',
      'eth',
      'trx',
    ]);
    for (const chain of Object.values(vectors.FIXTURES)) {
      assert.equal(Object.keys(chain).length, 3);
    }
    assert.equal(Object.keys(vectors.NEGATIVE).length, 15);
  });

  test('every negative fixture is a full-length extended key', () => {
    for (const value of Object.values(vectors.NEGATIVE)) {
      assert.equal(value.length, 111);
    }
  });
});
