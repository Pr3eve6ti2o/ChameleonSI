// check-version-skew.mjs — B48/B44/B51/B52: the crypto
// dependency pins are a recorded set. Web Wallet Core, the
// Android AAR, noble/scure and viem move together through the
// qualification gate in docs/SUPPLY-CHAIN.md; this check fails
// when a pin changes without that record being updated, so a
// drive-by bump cannot slip past derivation/signing review.
// Wave 3 extends the recorded set to every other package on
// a signing path — the Solana/TON libraries and the swap
// SDKs whose calldata the wallet signs (B42: treat their
// upgrades like crypto upgrades, exact pin + diff review) —
// and pins the dev-only oracle libraries to devDependencies
// with no runtime import, so a test oracle can never creep
// into the shipped bundle unreviewed (B52/B53/B54).
import { createHash } from 'node:crypto';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

// The qualified pin set. Update this record in the same change
// that qualifies a new version (docs/SUPPLY-CHAIN.md).
const RECORDED = {
  '@trustwallet/wallet-core (web)': '4.11.2',
  'wallet-core AAR (android)': '4.11.2',
  '@noble/curves': '2.5.2',
  '@noble/hashes': '2.5.1',
  '@scure/bip39': '2.5.0',
  viem: '2.58.15',
  '@ton/core': '0.63.1',
  '@ston-fi/omniston-sdk': '0.8.14',
  '@velora-dex/sdk': '11.0.2',
  '@solana/web3.js (dev oracle)': '1.99.0',
  '@solana/spl-token (dev oracle)': '0.4.15',
  'bip39 (dev oracle)': '3.1.2',
};

// Packages that must stay test-only oracles: present in
// devDependencies at the recorded pin, absent from
// dependencies, and never imported by a non-test source
// file. @solana/web3.js 1.x is critical-fixes-only
// upstream and bip39 carries the zero-entropy advisory
// class (B53); both are safe exactly as long as they
// stay out of the shipped bundle.
const DEV_ONLY = {
  '@solana/web3.js': '@solana/web3.js (dev oracle)',
  '@solana/spl-token': '@solana/spl-token (dev oracle)',
  bip39: 'bip39 (dev oracle)',
};

const webPkg = JSON.parse(
  readFileSync(join(root, 'apps/web/package.json'), 'utf8'),
);
const deps = { ...webPkg.dependencies, ...webPkg.devDependencies };
const aar = readdirSync(join(root, 'apps/android/app/libs')).find((name) =>
  /^wallet-core-[\d.]+\.aar$/.test(name),
);
const actual = {
  '@trustwallet/wallet-core (web)': deps['@trustwallet/wallet-core'],
  'wallet-core AAR (android)': aar?.match(/wallet-core-([\d.]+)\.aar/)?.[1],
  '@noble/curves': deps['@noble/curves'],
  '@noble/hashes': deps['@noble/hashes'],
  '@scure/bip39': deps['@scure/bip39'],
  viem: deps.viem,
  '@ton/core': deps['@ton/core'],
  '@ston-fi/omniston-sdk': deps['@ston-fi/omniston-sdk'],
  '@velora-dex/sdk': deps['@velora-dex/sdk'],
  '@solana/web3.js (dev oracle)': deps['@solana/web3.js'],
  '@solana/spl-token (dev oracle)': deps['@solana/spl-token'],
  'bip39 (dev oracle)': deps.bip39,
};

const failures = [];
for (const [name, recorded] of Object.entries(RECORDED)) {
  const seen = actual[name];
  console.log(`${name}: recorded ${recorded}, tree ${seen ?? 'missing'}`);
  if (seen !== recorded) {
    failures.push(
      `${name} moved ${recorded} -> ${seen ?? 'missing'} without ` +
        'updating the qualification record',
    );
  }
}
// Dev-only oracle discipline: a recorded pin is not
// enough if the package also sits in dependencies or a
// runtime source file imports it.
const runtimeDeps = webPkg.dependencies ?? {};
const devDeps = webPkg.devDependencies ?? {};
function* sourceFiles(dir) {
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) yield* sourceFiles(path);
    else if (/\.(ts|tsx)$/.test(entry.name) && !/\.test\./.test(entry.name)) {
      yield path;
    }
  }
}
const runtimeSources = [...sourceFiles(join(root, 'apps/web/src'))].map(
  (path) => readFileSync(path, 'utf8'),
);
for (const name of Object.keys(DEV_ONLY)) {
  if (name in runtimeDeps) {
    failures.push(`${name} is in dependencies; it is a dev-only oracle`);
  }
  if (!(name in devDeps)) {
    failures.push(`${name} is missing from devDependencies`);
  }
  const importPattern = new RegExp(
    `(?:from|import|require\\()\\s*['"]${name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?:/[^'"]*)?['"]`,
  );
  if (runtimeSources.some((source) => importPattern.test(source))) {
    failures.push(`${name} is imported by a non-test source file`);
  }
}
// A104: the Android Wallet Core binaries are vendored,
// so their provenance hashes are verified, not just
// documented. PROVENANCE.md records a SHA-256 per binary;
// a swapped or corrupted AAR/JAR fails here even when
// the filename still carries the recorded version.
const provenance = readFileSync(
  join(root, 'apps/android/app/libs/PROVENANCE.md'),
  'utf8',
);
const recordedHashes = [
  ...provenance.matchAll(/`(wallet-core[^`]+)`\s+—\s+([0-9a-f]{64})/g),
];
if (recordedHashes.length === 0) {
  failures.push('PROVENANCE.md records no binary SHA-256 hashes');
}
for (const [, fileName, recordedHash] of recordedHashes) {
  let actualHash;
  try {
    actualHash = createHash('sha256')
      .update(readFileSync(join(root, 'apps/android/app/libs', fileName)))
      .digest('hex');
  } catch {
    failures.push(`vendored binary missing: ${fileName}`);
    continue;
  }
  console.log(`${fileName}: sha256 ${actualHash === recordedHash ? 'matches' : 'MISMATCH'}`);
  if (actualHash !== recordedHash) {
    failures.push(
      `${fileName} sha256 does not match PROVENANCE.md ` +
        '(vendored binary changed without a provenance update)',
    );
  }
}
if (actual['@trustwallet/wallet-core (web)'] !== actual['wallet-core AAR (android)']) {
  console.log(
    'note: web/Android Wallet Core skew is recorded and ' +
      'differential-tested per docs/SUPPLY-CHAIN.md (B48)',
  );
}
if (failures.length > 0) {
  console.error(`check-version-skew: ${failures.length} failure(s)`);
  for (const failure of failures) console.error(`- ${failure}`);
  process.exit(1);
}
console.log('check-version-skew: pin set matches the qualification record');
