// Lane V: DEV-08/DEV-09 mock scenario catalog, DEV-37 preview
// configuration classification, DEV-32 build version stamp and
// F129 test-vector pack pins. Each check must refuse the drift it
// exists for, not only pass on the committed files.
import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import {
  checkMockScenarios,
  fixtureHosts,
} from '../scripts/check-mock-scenarios.mjs';
import {
  checkPreviewConfig,
  documentedVariables,
  referencedVariables,
} from '../scripts/check-preview-config.mjs';
import { buildVersionStamp } from '../scripts/build-version-stamp.mjs';
import {
  checkTestVectorPack,
  sha256,
} from '../scripts/check-test-vector-pack.mjs';

const FIXTURE = `
  if (host === 'api.coingecko.com') { /* /simple/price */ }
  if (host === 'api.trongrid.io') { /* /wallet/getaccount */ }
  function evmResult() {}
`;

function catalog() {
  return {
    scenarios: [
      {
        id: 'price-coingecko',
        kind: 'price',
        hosts: ['api.coingecko.com'],
        markers: ['/simple/price'],
        proves: 'CoinGecko simple-price shape parses at the fixture price.',
        doesNotProve: 'Live CoinGecko coverage or real prices.',
      },
      {
        id: 'rest-tron',
        kind: 'rest',
        hosts: ['api.trongrid.io'],
        markers: ['/wallet/getaccount'],
        proves: 'TronGrid account shape answers for TRON balance flows.',
        doesNotProve: 'Live TronGrid limits or account state.',
      },
      {
        id: 'rpc-evm',
        kind: 'rpc',
        hosts: [],
        markers: ['evmResult'],
        proves: 'EVM JSON-RPC answers deterministically for balance flows.',
        doesNotProve: 'That any real RPC endpoint answers today.',
      },
    ],
  };
}

describe('mock scenario catalog (DEV-08/DEV-09)', () => {
  test('extracts fixture host branches', () => {
    assert.deepEqual(fixtureHosts(FIXTURE), [
      'api.coingecko.com',
      'api.trongrid.io',
    ]);
  });

  test('a catalog covering every fixture host passes', () => {
    assert.deepEqual(checkMockScenarios(catalog(), FIXTURE), []);
  });

  test('an undocumented fixture host fails', () => {
    const source = `${FIXTURE}\n if (host === 'api.new.example') {}`;
    const failures = checkMockScenarios(catalog(), source);
    assert.equal(failures.length, 1);
    assert.match(failures[0], /api\.new\.example has no scenario/);
  });

  test('a vanished marker fails as a stale claim', () => {
    const broken = catalog();
    broken.scenarios[0].markers = ['/gone'];
    const failures = checkMockScenarios(broken, FIXTURE);
    assert.match(failures.join('\n'), /marker "\/gone" is not in the fixture/);
  });

  test('a price host without a price profile fails', () => {
    const broken = catalog();
    broken.scenarios[0].kind = 'rest';
    const failures = checkMockScenarios(broken, FIXTURE);
    assert.match(failures.join('\n'), /no price profile \(DEV-09\)/);
  });
});

describe('preview configuration classification (DEV-37)', () => {
  const classification = {
    variables: {
      VITE_ENABLE_UNVERIFIED_PATHS: {
        kind: 'flag',
        scope: 'preview-only',
        default: 'off unless 1 or true',
      },
      VITE_RAMP_HOST_API_KEY: {
        kind: 'key',
        scope: 'production',
        default: 'unset: Ramp buy path hidden',
      },
      VITE_WALLETCONNECT_PROJECT_ID: {
        kind: 'test-only',
        scope: 'test-only',
        default: 'never read; named only by a negative test',
      },
    },
  };
  const referenced = [
    'VITE_ENABLE_UNVERIFIED_PATHS',
    'VITE_RAMP_HOST_API_KEY',
    'VITE_WALLETCONNECT_PROJECT_ID',
  ];
  const documented = ['VITE_ENABLE_UNVERIFIED_PATHS', 'VITE_RAMP_HOST_API_KEY'];

  test('collects referenced and documented names', () => {
    assert.deepEqual(
      referencedVariables('a VITE_X_KEY b VITE_X_KEY VITE_Y'),
      ['VITE_X_KEY', 'VITE_Y'],
    );
    assert.deepEqual(documentedVariables('# c\nVITE_X_KEY=\nVITE_Y=1\n'), [
      'VITE_X_KEY',
      'VITE_Y',
    ]);
  });

  test('a classified, documented set passes', () => {
    assert.deepEqual(
      checkPreviewConfig(classification, referenced, documented, {
        'apps/web/.env.example': 'VITE_ENABLE_UNVERIFIED_PATHS=\n',
      }),
      [],
    );
  });

  test('an unclassified referenced variable fails', () => {
    const failures = checkPreviewConfig(
      classification,
      [...referenced, 'VITE_NEW_FLAG'],
      documented,
    );
    assert.match(failures.join('\n'), /VITE_NEW_FLAG is referenced/);
  });

  test('a classified variable missing from .env.example fails', () => {
    const failures = checkPreviewConfig(classification, referenced, [
      'VITE_RAMP_HOST_API_KEY',
    ]);
    assert.match(failures.join('\n'), /not documented in apps\/web\/\.env\.example/);
  });

  test('a tracked env file setting a preview-only variable fails', () => {
    const failures = checkPreviewConfig(classification, referenced, documented, {
      'apps/web/.env.example': 'VITE_ENABLE_UNVERIFIED_PATHS=1\n',
    });
    assert.match(failures.join('\n'), /sets preview-only/);
  });

  test('documenting a test-only variable as real fails', () => {
    const failures = checkPreviewConfig(classification, referenced, [
      ...documented,
      'VITE_WALLETCONNECT_PROJECT_ID',
    ]);
    assert.match(failures.join('\n'), /test-only but documented/);
  });
});

describe('build version stamp (DEV-32)', () => {
  test('stamps version and commit deterministically', () => {
    const commit = 'a'.repeat(40);
    assert.deepEqual(buildVersionStamp('0.1.0', commit), {
      name: 'chameleonkit-web',
      version: '0.1.0',
      commit,
      commitShort: 'aaaaaaaa',
    });
    assert.deepEqual(
      buildVersionStamp('0.1.0', commit),
      buildVersionStamp('0.1.0', commit),
    );
  });

  test('an unknown commit is recorded, never invented', () => {
    assert.equal(buildVersionStamp('0.1.0', null).commit, 'unknown');
    assert.equal(buildVersionStamp('0.1.0', 'not-a-hash').commit, 'unknown');
  });

  test('a malformed package version is refused', () => {
    assert.throws(() => buildVersionStamp('latest', null), /bad package version/);
  });
});

describe('test-vector pack pins (F129)', () => {
  const content = 'expected address vector\n';
  const pack = {
    vectors: [
      {
        id: 'chain-address-vectors',
        path: 'apps/web/src/wallet/lane-c-vectors.test.ts',
        sha256: sha256(content),
        source: 'Per-chain derivation address vectors',
        runsIn: 'web vitest (CI web job)',
      },
    ],
  };
  const ci = 'jobs:\n  web:\n    runs-on: ubuntu-24.04\n';

  test('a pinned, unchanged vector file passes', () => {
    assert.deepEqual(checkTestVectorPack(pack, () => content, ci), []);
  });

  test('a changed vector without a manifest update fails', () => {
    const failures = checkTestVectorPack(pack, () => 'tampered\n', ci);
    assert.match(failures.join('\n'), /changed without a manifest update/);
  });

  test('a missing pinned file fails', () => {
    const failures = checkTestVectorPack(pack, () => null, ci);
    assert.match(failures.join('\n'), /does not exist/);
  });

  test('a runsIn claim naming a job ci.yml lacks fails', () => {
    const failures = checkTestVectorPack(pack, () => content, 'jobs:\n');
    assert.match(failures.join('\n'), /CI web job, which ci\.yml does not define/);
  });
});
