// generate-bundled-notices.mjs — A-SC30: notices for the JS/WASM
// dependencies actually bundled into the published web build.
// THIRD-PARTY-NOTICES names the hand-vendored pieces; the npm
// production dependency set (from apps/web/package-lock.json,
// dev entries excluded) is listed here by name, version and
// licence, and shipped beside it as BUNDLED-NOTICES.txt in the
// published site. Regenerate after any lockfile change:
//   node scripts/generate-bundled-notices.mjs
//   node scripts/generate-bundled-notices.mjs --check
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
export const BUNDLED_NOTICES_PATH = 'apps/web/public/BUNDLED-NOTICES.txt';

// Same licence overrides as generate-sbom.mjs (B56): packages whose
// licence text exists but does not reach the lockfile field.
const LICENCE_OVERRIDES = {
  viem: 'MIT',
  eyes: 'MIT',
  'text-encoding-utf-8': 'Unlicense',
};

export function bundledComponents(lock, readLocalPackage) {
  const components = new Map();
  for (const [location, entry] of Object.entries(lock.packages ?? {})) {
    if (!location.includes('node_modules/') || entry.dev) continue;
    const name = location.split('node_modules/').pop();
    let { version, license } = entry;
    if (!version && typeof entry.resolved === 'string') {
      // Local file: dependency (packages/contracts,
      // packages/bigint-buffer): version and licence live in the
      // package's own manifest, not the lockfile.
      const local = readLocalPackage(entry.resolved);
      version = local?.version;
      license = local?.license;
    }
    if (!version) {
      throw new Error(`bundled-notices: no version for ${name} (${location})`);
    }
    const licence = LICENCE_OVERRIDES[name] ?? license;
    if (!licence) {
      throw new Error(`bundled-notices: no licence recorded for ${name}@${version}`);
    }
    components.set(`${name}@${version}`, { name, version, licence });
  }
  return [...components.values()].sort((a, b) =>
    a.name === b.name
      ? a.version.localeCompare(b.version)
      : a.name.localeCompare(b.name),
  );
}

export function renderBundledNotices(components) {
  const lines = [
    'Bundled dependency notices — Chameleonkit web wallet',
    '',
    'The published web build bundles the production npm dependencies',
    'listed below (name, version, licence), derived from',
    'apps/web/package-lock.json by scripts/generate-bundled-notices.mjs.',
    'Hand-vendored pieces are recorded in THIRD-PARTY-NOTICES.txt',
    'beside this file; font licences in FONT-LICENSES.txt. Each',
    'package remains under its own licence; licence texts ship in',
    'the package tarballs named by the lockfile.',
    '',
    `${components.length} bundled packages:`,
    '',
    ...components.map((c) => `${c.name}@${c.version} — ${c.licence}`),
    '',
  ];
  return lines.join('\n');
}

export function expectedBundledNotices(baseRoot = root) {
  const lock = JSON.parse(
    readFileSync(join(baseRoot, 'apps/web/package-lock.json'), 'utf8'),
  );
  const readLocalPackage = (resolved) => {
    const path = join(baseRoot, 'apps/web', resolved, 'package.json');
    return existsSync(path) ? JSON.parse(readFileSync(path, 'utf8')) : null;
  };
  return renderBundledNotices(bundledComponents(lock, readLocalPackage));
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const expected = expectedBundledNotices();
  const path = join(root, BUNDLED_NOTICES_PATH);
  if (process.argv.includes('--check')) {
    const actual = existsSync(path) ? readFileSync(path, 'utf8') : '';
    if (actual !== expected) {
      console.error(
        'bundled-notices: BUNDLED-NOTICES.txt is stale — run node scripts/generate-bundled-notices.mjs',
      );
      process.exit(1);
    }
    console.log('bundled-notices: OK (published list matches the lockfile)');
  } else {
    writeFileSync(path, expected);
    console.log(`bundled-notices: wrote ${BUNDLED_NOTICES_PATH}`);
  }
}
