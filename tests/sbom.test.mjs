// B42/B56/B80: the SBOM is non-vacuous, carries lockfile hashes,
// and records viem as MIT (its src/LICENSE), not NOASSERTION.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

describe('generate-sbom', () => {
  test('components, hashes and the viem licence record', () => {
    const text = execFileSync(
      'node',
      [join(root, 'scripts/generate-sbom.mjs')],
      { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 },
    );
    const sbom = JSON.parse(text);
    assert.equal(sbom.bomFormat, 'CycloneDX');
    assert.ok(sbom.components.length > 100);
    const viem = sbom.components.find((c) => c.name === 'viem');
    assert.ok(viem, 'viem component present');
    assert.equal(viem.licenses[0].license.name, 'MIT');
    const hashed = sbom.components.filter((c) => c.hashes?.length > 0);
    assert.ok(hashed.length > 100);
    for (const component of hashed.slice(0, 20)) {
      assert.match(component.hashes[0].content, /^[0-9a-f]+$/);
    }
  });
});
