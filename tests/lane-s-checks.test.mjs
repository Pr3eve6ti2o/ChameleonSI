// Lane S (2026-12-30): A-SC30 bundled notices, A-SC22 fork
// upstream, OPS-17 security.txt, DEV-35 docs drift. GD-21 (CI
// npm caching) is workflow YAML, verified by parsing ci.yml here.
import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  bundledComponents,
  expectedBundledNotices,
  renderBundledNotices,
} from '../scripts/generate-bundled-notices.mjs';
import {
  checkForkUpstream,
  compareVersions,
  validateForkManifest,
} from '../scripts/check-fork-upstream.mjs';
import { validateSecurityTxt } from '../scripts/check-security-txt.mjs';
import {
  checkDocsDrift,
  missingNpmScripts,
  undocumentedScripts,
  undocumentedWorkflows,
} from '../scripts/check-docs-drift.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

describe('A-SC30 bundled notices', () => {
  test('production set only, deduped, local packages resolved', () => {
    const lock = {
      packages: {
        '': { name: 'web' },
        'node_modules/react': { version: '19.0.0', license: 'MIT' },
        'node_modules/react/node_modules/scheduler': {
          version: '0.27.0',
          license: 'MIT',
        },
        'node_modules/vitest': { version: '3.0.0', license: 'MIT', dev: true },
        'node_modules/bigint-buffer': { resolved: '../../packages/bigint-buffer' },
      },
    };
    const components = bundledComponents(lock, () => ({
      version: '1.1.6',
      license: 'Apache-2.0',
    }));
    assert.deepEqual(
      components.map((c) => `${c.name}@${c.version}`),
      ['bigint-buffer@1.1.6', 'react@19.0.0', 'scheduler@0.27.0'],
    );
    assert.match(renderBundledNotices(components), /3 bundled packages/);
  });

  test('a component without a licence fails instead of listing blank', () => {
    const lock = {
      packages: { 'node_modules/mystery': { version: '1.0.0' } },
    };
    assert.throws(() => bundledComponents(lock, () => null), /no licence/);
  });

  test('shipped list matches the real lockfile', () => {
    const shipped = readFileSync(
      join(root, 'apps/web/public/BUNDLED-NOTICES.txt'),
      'utf8',
    );
    assert.equal(shipped, expectedBundledNotices(root));
    assert.match(shipped, /react@/);
    assert.doesNotMatch(shipped, /vitest@/);
  });
});

describe('A-SC22 fork upstream', () => {
  const pkg = {
    name: 'bigint-buffer',
    version: '1.1.6',
    chameleonkitFork: {
      upstreamPackage: 'bigint-buffer',
      baseVersion: '1.1.5',
      reviewedUpstreamVersion: '1.1.5',
      advisory: 'GHSA-3gc7-fjrx-p6mg',
    },
  };
  const notes = 'advisory GHSA-3gc7-fjrx-p6mg recorded';

  test('version comparison', () => {
    assert.ok(compareVersions('1.1.6', '1.1.5') > 0);
    assert.equal(compareVersions('1.1.5', '1.1.5'), 0);
    assert.ok(compareVersions('1.2.0', '1.10.0') < 0);
  });

  test('manifest provenance validated', () => {
    assert.deepEqual(validateForkManifest(pkg, notes), []);
    assert.ok(validateForkManifest({ name: 'x', version: '1.0.0' }, notes).length > 0);
    assert.ok(validateForkManifest(pkg, 'no advisory here').length > 0);
  });

  test('upstream moving past the reviewed version fails', async () => {
    assert.deepEqual(
      await checkForkUpstream({ pkg, patchNotes: notes, fetchLatest: async () => '1.1.5' }),
      [],
    );
    const failures = await checkForkUpstream({
      pkg,
      patchNotes: notes,
      fetchLatest: async () => '1.1.7',
    });
    assert.equal(failures.length, 1);
    assert.match(failures[0], /re-review the fork/);
  });
});

describe('OPS-17 security.txt', () => {
  const good = [
    'Contact: https://example.com/security',
    'Expires: 2027-12-16T00:00:00.000Z',
    'Policy: https://example.com/policy',
  ].join('\n');

  test('valid file passes', () => {
    assert.deepEqual(validateSecurityTxt(good, new Date('2026-12-30')), []);
  });

  test('expiring, missing and non-https fields fail', () => {
    assert.ok(
      validateSecurityTxt(good, new Date('2027-11-01')).some((f) =>
        f.includes('renew'),
      ),
    );
    assert.ok(validateSecurityTxt('Contact: https://x.example').length >= 2);
    assert.ok(
      validateSecurityTxt(good.replace('https://example.com/security', 'http://x'))
        .some((f) => f.includes('not an https')),
    );
  });

  test('shipped file is valid today', () => {
    const shipped = readFileSync(
      join(root, 'apps/web/public/.well-known/security.txt'),
      'utf8',
    );
    assert.deepEqual(validateSecurityTxt(shipped), []);
  });
});

describe('DEV-35 docs drift', () => {
  test('undocumented scripts and workflows are named', () => {
    assert.deepEqual(
      undocumentedScripts(['a.mjs', 'b.mjs', 'b.test.mjs'], 'a.mjs only'),
      ['b.mjs'],
    );
    assert.deepEqual(undocumentedWorkflows(['ci.yml', 'x.yml'], 'ci.yml'), ['x.yml']);
  });

  test('npm run references must exist', () => {
    assert.deepEqual(
      missingNpmScripts(
        { 'docs/X.md': 'run `npm run build` then `npm run nope`' },
        new Set(['build']),
      ),
      ['nope (in docs/X.md)'],
    );
  });

  test('the real tree is drift-clean', () => {
    assert.deepEqual(checkDocsDrift(root), []);
  });
});

describe('GD-21 CI npm caching', () => {
  test('every installing job caches npm keyed by its lockfiles', () => {
    const ci = readFileSync(join(root, '.github/workflows/ci.yml'), 'utf8');
    const caches = ci.match(/cache: 'npm'/g) ?? [];
    // node-tests, root-tests, docs-checks, web, e2e, quality-gates.
    assert.equal(caches.length, 6);
    for (const lockfile of [
      'package-lock.json',
      'apps/web/package-lock.json',
      'tools/hdwallet-gen/package-lock.json',
    ]) {
      assert.ok(ci.includes(`cache-dependency-path: ${lockfile}`) || ci.includes(`\n            ${lockfile}`));
    }
    // Cancellation half of GD-21 (A-SC10) stays in place.
    assert.match(ci, /cancel-in-progress:/);
  });
});
