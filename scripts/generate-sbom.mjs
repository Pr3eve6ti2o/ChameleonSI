// generate-sbom.mjs — B42: a CycloneDX software bill of
// materials from the committed npm lockfiles, so a builder can
// see exactly which package versions a build contains.
// Usage: node scripts/generate-sbom.mjs [--out sbom.cdx.json]
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const LOCKFILES = [
  'package-lock.json',
  'apps/web/package-lock.json',
  'tools/hdwallet-gen/package-lock.json',
  'captcha/package-lock.json',
];

// B56: viem's top-level LICENSE is a pointer file, so some
// registries display NOASSERTION; its src/LICENSE is MIT.
// eyes declares the old `licenses: ["MIT"]` array form and
// text-encoding-utf-8 ships an Unlicense LICENSE.md; neither
// reaches the lockfile `license` field, so both are recorded
// here from their licence texts (verified 2026-12-30).
const LICENCE_OVERRIDES = {
  viem: 'MIT',
  eyes: 'MIT',
  'text-encoding-utf-8': 'Unlicense',
};

const components = new Map();
for (const lockfile of LOCKFILES) {
  const path = join(root, lockfile);
  if (!existsSync(path)) {
    console.error(`generate-sbom: missing lockfile ${lockfile}`);
    process.exit(1);
  }
  const lock = JSON.parse(readFileSync(path, 'utf8'));
  for (const [location, entry] of Object.entries(lock.packages ?? {})) {
    if (!location.includes('node_modules/') || !entry.version) continue;
    const name = location.split('node_modules/').pop();
    const key = `${name}@${entry.version}`;
    if (!components.has(key)) {
      components.set(key, {
        type: 'library',
        name,
        version: entry.version,
        purl: `pkg:npm/${name}@${entry.version}`,
        ...((LICENCE_OVERRIDES[name] ?? entry.license)
          ? {
              licenses: [
                { license: { name: LICENCE_OVERRIDES[name] ?? entry.license } },
              ],
            }
          : {}),
        ...(entry.integrity
          ? {
              hashes: [
                {
                  alg: entry.integrity.startsWith('sha512-')
                    ? 'SHA-512'
                    : 'SHA-1',
                  content: Buffer.from(
                    entry.integrity.split('-').slice(1).join('-'),
                    'base64',
                  ).toString('hex'),
                },
              ],
            }
          : {}),
        properties: [{ name: 'chameleonkit:lockfile', value: lockfile }],
      });
    }
  }
}

const unlicensed = [...components.values()].filter(
  (component) => !component.licenses,
);
if (unlicensed.length > 0) {
  console.error(
    'generate-sbom: no recorded licence for ' +
      unlicensed.map((c) => `${c.name}@${c.version}`).join(', ') +
      ' — read the package licence text and add a LICENCE_OVERRIDES entry',
  );
  process.exit(1);
}

const sbom = {
  bomFormat: 'CycloneDX',
  specVersion: '1.5',
  version: 1,
  metadata: {
    component: { type: 'application', name: 'chameleonkit' },
    tools: [{ name: 'scripts/generate-sbom.mjs' }],
  },
  components: [...components.values()].sort((a, b) =>
    `${a.name}@${a.version}`.localeCompare(`${b.name}@${b.version}`),
  ),
};

if (components.size === 0) {
  console.error('generate-sbom: no components found; refusing a vacuous SBOM');
  process.exit(1);
}

const outIndex = process.argv.indexOf('--out');
const text = JSON.stringify(sbom, null, 2) + '\n';
if (outIndex >= 0 && process.argv[outIndex + 1]) {
  writeFileSync(process.argv[outIndex + 1], text);
  console.log(
    `generate-sbom: ${sbom.components.length} components written`,
  );
} else {
  process.stdout.write(text);
}
