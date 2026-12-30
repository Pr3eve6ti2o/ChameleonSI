// check-captcha-vendor-pins.mjs — A-SC21: captcha/ vendored
// code is pinned. captcha/vendors-manifest.json records, per
// vendored set, the upstream repository and branch, the
// upstream commit the unmodified files were verified against
// (or, for super-video-downloader, why no single commit
// matches), and a SHA-256 for every vendored file. This check
// fails when a vendored file drifts from its pin, a file is
// added or removed without a manifest update, a set loses its
// upstream/licence record, or the modified-in-repo flags stop
// matching the modified-files list in captcha/README.md.
// It makes no legal claim beyond the files agreeing with the
// manifest. Usage: node scripts/check-captcha-vendor-pins.mjs [root]
import { createHash } from 'node:crypto';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

function walk(root, relative, out = []) {
  const dir = join(root, relative);
  if (!existsSync(dir)) return out;
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const child = `${relative}/${entry.name}`;
    if (entry.isDirectory()) walk(root, child, out);
    else if (entry.isFile()) out.push(child);
  }
  return out;
}

export function checkCaptchaVendorPins(root) {
  const failures = [];
  const manifestPath = join(root, 'captcha/vendors-manifest.json');
  if (!existsSync(manifestPath)) {
    return { sets: 0, files: 0, failures: ['missing captcha/vendors-manifest.json'] };
  }
  const manifest = JSON.parse(readFileSync(manifestPath, 'utf8'));
  const pinned = new Map();
  for (const set of manifest.sets ?? []) {
    if (!set.upstream || !set.licence || !set.pinEvidence) {
      failures.push(`set ${set.id}: upstream, licence and pinEvidence are required`);
    }
    if (
      set.pinnedCommit !== null &&
      !/^[0-9a-f]{40}$/.test(set.pinnedCommit ?? '')
    ) {
      failures.push(`set ${set.id}: pinnedCommit is not a full commit SHA`);
    }
    for (const file of set.files ?? []) {
      if (pinned.has(file.path)) {
        failures.push(`duplicate manifest entry: ${file.path}`);
      }
      pinned.set(file.path, file);
    }
  }
  const onDisk = [
    ...walk(root, 'captcha/vendors'),
    ...walk(root, 'captcha/guides'),
  ].sort();
  for (const path of onDisk) {
    const entry = pinned.get(path);
    if (!entry) {
      failures.push(`vendored file not pinned in manifest: ${path}`);
      continue;
    }
    const bytes = readFileSync(join(root, path));
    const sha256 = createHash('sha256').update(bytes).digest('hex');
    if (sha256 !== entry.sha256 || bytes.length !== entry.bytes) {
      failures.push(`vendored file drifted from its pin: ${path}`);
    }
  }
  for (const path of pinned.keys()) {
    if (!onDisk.includes(path)) {
      failures.push(`manifest pins a file that is not on disk: ${path}`);
    }
  }
  // Modified-in-repo flags must match captcha/README.md.
  const readme = readFileSync(join(root, 'captcha/README.md'), 'utf8');
  const section = readme.split('Modified files:')[1]?.split('## Notes')[0] ?? '';
  const listed = new Set(
    [...section.matchAll(/^- `(vendors\/[^`]+)`/gm)].map(
      (match) => `captcha/${match[1]}`,
    ),
  );
  for (const [path, entry] of pinned) {
    if (!('modifiedInRepo' in entry)) continue;
    if (entry.modifiedInRepo !== listed.has(path)) {
      failures.push(
        `modifiedInRepo flag for ${path} disagrees with captcha/README.md`,
      );
    }
  }
  return {
    sets: (manifest.sets ?? []).length,
    files: pinned.size,
    failures,
  };
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const root =
    process.argv[2] ?? join(dirname(fileURLToPath(import.meta.url)), '..');
  const { sets, files, failures } = checkCaptchaVendorPins(root);
  if (failures.length > 0) {
    for (const failure of failures) console.error(`  ${failure}`);
    console.error(`check-captcha-vendor-pins: ${failures.length} failure(s)`);
    process.exit(1);
  }
  console.log(
    `check-captcha-vendor-pins: OK (${sets} vendored sets, ${files} files pinned by SHA-256)`,
  );
}
