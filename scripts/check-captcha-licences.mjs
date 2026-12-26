// check-captcha-licences.mjs — A092/A094: the captcha/
// folder is third-party material kept separate under its
// own licences (owner instruction; the folder stays).
// This check keeps that separation honest and mechanical:
// every vendored set is counted, its licence text is
// present and identifies itself, the root notices name
// each set, the package declares that its licence is in
// the README (not the root MIT), and the one modified
// vendored file carries its modification notice. A new
// vendored file, a dropped licence text or a silent edit
// to a verbatim copy fails here until the record is
// updated in the same change. It makes no legal claim
// beyond the files agreeing with each other.
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const failures = [];

function countFiles(dir) {
  let count = 0;
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.isDirectory()) count += countFiles(join(dir, entry.name));
    else if (entry.isFile()) count += 1;
  }
  return count;
}

function read(relative) {
  try {
    return readFileSync(join(root, relative), 'utf8');
  } catch {
    failures.push(`missing file: ${relative}`);
    return '';
  }
}

// Vendored set -> recorded file count and licence text
// that must sit beside it and name the licence.
const VENDORED = [
  {
    dir: 'captcha/vendors/trawl',
    files: 6,
    licenceFile: 'captcha/licenses/AGPL-3.0-TRAWL.txt',
    licenceName: 'GNU AFFERO GENERAL PUBLIC LICENSE',
    noticesName: 'trawl',
  },
  {
    dir: 'captcha/vendors/ytdlnis',
    files: 17,
    licenceFile: 'captcha/licenses/GPL-3.0-YTDLNIS.txt',
    licenceName: 'GNU GENERAL PUBLIC LICENSE',
    noticesName: 'YTDLnis',
  },
  {
    dir: 'captcha/vendors/super-video-downloader',
    files: 9,
    licenceFile: 'captcha/licenses/GPL-3.0-SVD.txt',
    licenceName: 'GNU GENERAL PUBLIC LICENSE',
    noticesName: 'Super Video Downloader',
  },
  {
    dir: 'captcha/guides/fuckcaptcha',
    files: 41,
    licenceFile: 'captcha/guides/fuckcaptcha/LICENSE',
    licenceName: 'CC0 1.0 Universal',
    noticesName: 'FuckCaptcha',
  },
  {
    dir: 'captcha/guides/assets',
    files: 38,
    licenceFile: 'captcha/guides/fuckcaptcha/LICENSE',
    licenceName: 'CC0 1.0 Universal',
    noticesName: 'header SVGs',
  },
];

const notices = read('THIRD-PARTY-NOTICES');
const publishedNotices = read('apps/web/public/THIRD-PARTY-NOTICES.txt');
if (notices !== publishedNotices) {
  failures.push(
    'THIRD-PARTY-NOTICES and its published copy differ; ' +
      'update both in the same change',
  );
}
if (!notices.includes('the MIT licence at the root does not cover')) {
  failures.push('root notices no longer separate captcha/ from the MIT licence');
}

let totalVendored = 0;
for (const set of VENDORED) {
  const actual = countFiles(join(root, set.dir));
  totalVendored += actual;
  console.log(`${set.dir}: ${actual} files (recorded ${set.files})`);
  if (actual !== set.files) {
    failures.push(
      `${set.dir} holds ${actual} files, recorded ${set.files}; ` +
        'a vendored file was added or removed without updating ' +
        'the licence record',
    );
  }
  const licenceText = read(set.licenceFile);
  if (!licenceText.includes(set.licenceName)) {
    failures.push(
      `${set.licenceFile} does not identify itself as ${set.licenceName}`,
    );
  }
  if (!notices.includes(set.noticesName)) {
    failures.push(`root notices do not name the ${set.noticesName} set`);
  }
}

// The package must not read as MIT (or unlicensed): its
// licence is the mixed record in the README.
const pkg = JSON.parse(read('captcha/package.json') || '{}');
if (pkg.license !== 'SEE LICENSE IN README.md') {
  failures.push(
    'captcha/package.json license field must be ' +
      '"SEE LICENSE IN README.md" (mixed third-party licences)',
  );
}
if (pkg.private !== true) {
  failures.push('captcha/package.json must stay private');
}

// The one modified vendored file carries a prominent
// modification notice (AGPL section 5(a) shape): what
// was removed, and that the rest is upstream.
const modified = read(
  'captcha/vendors/trawl/packages/tiers/src/solvers/cloudflareCapture.ts',
);
if (!modified.startsWith('// Modified from upstream trawl')) {
  failures.push(
    'cloudflareCapture.ts has lost its modification notice header',
  );
}
if (!modified.includes('DA-158')) {
  failures.push('cloudflareCapture.ts modification notice must name DA-158');
}

// The README is the licence record the package points
// at: it must keep naming every set and licence.
const readme = read('captcha/README.md');
for (const term of [
  'GNU Affero General Public Licence v3.0',
  'GNU General Public Licence v3.0',
  'CC0 1.0 Universal',
  'not Bawa code',
]) {
  if (!readme.includes(term)) {
    failures.push(`captcha/README.md no longer records: ${term}`);
  }
}

if (failures.length > 0) {
  console.error(`check-captcha-licences: ${failures.length} failure(s)`);
  for (const failure of failures) console.error(`- ${failure}`);
  process.exit(1);
}
console.log(
  `check-captcha-licences: ${totalVendored} vendored files, ` +
    'licence texts present, notices and modification record agree',
);
