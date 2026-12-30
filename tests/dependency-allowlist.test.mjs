// F127: the new-dependency guard refuses a direct dependency that
// is not on the allow-list, and a stale entry for one that is gone.
import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import {
  checkDependencyAllowlist,
  directDependencies,
} from '../scripts/check-dependency-allowlist.mjs';

describe('dependency allow-list (F127)', () => {
  test('collects every dependency field, sorted and unique', () => {
    const manifest = {
      dependencies: { react: '1', '@scure/bip39': '1' },
      devDependencies: { vitest: '1', react: '1' },
      overrides: { 'cross-spawn': '1' },
    };
    assert.deepEqual(directDependencies(manifest), [
      '@scure/bip39',
      'cross-spawn',
      'react',
      'vitest',
    ]);
  });

  test('a listed manifest passes', () => {
    const failures = checkDependencyAllowlist(
      { 'package.json': { dependencies: { react: '1' } } },
      { 'package.json': ['react'] },
    );
    assert.deepEqual(failures, []);
  });

  test('an unlisted new dependency fails and names itself', () => {
    const failures = checkDependencyAllowlist(
      { 'package.json': { dependencies: { react: '1', 'left-pad': '1' } } },
      { 'package.json': ['react'] },
    );
    assert.equal(failures.length, 1);
    assert.match(failures[0], /"left-pad" is not on the allow-list/);
  });

  test('a stale entry for a removed dependency fails', () => {
    const failures = checkDependencyAllowlist(
      { 'package.json': { dependencies: {} } },
      { 'package.json': ['react'] },
    );
    assert.equal(failures.length, 1);
    assert.match(failures[0], /"react" is stale/);
  });

  test('a manifest missing from the allow-list file fails', () => {
    const failures = checkDependencyAllowlist(
      { 'apps/web/package.json': { dependencies: {} } },
      {},
    );
    assert.equal(failures.length, 1);
    assert.match(failures[0], /not in the allow-list file/);
  });

  test('unsorted or duplicated entries fail', () => {
    const failures = checkDependencyAllowlist(
      { 'package.json': { dependencies: { a: '1', b: '1' } } },
      { 'package.json': ['b', 'a', 'a'] },
    );
    assert.ok(failures.some((f) => /duplicate/.test(f)));
    assert.ok(failures.some((f) => /not sorted/.test(f)));
  });
});
