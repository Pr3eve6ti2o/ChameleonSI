// check-notices.mjs — A100/A102: third-party notices must be
// complete in the tree AND shipped in the published site.
// The root THIRD-PARTY-NOTICES is the source; the copy under
// apps/web/public/ is what the static build publishes, so the
// two must stay byte-identical. Font licences ship beside it.
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const failures = [];
const check = (name, ok) => {
  if (!ok) failures.push(name);
};

const notices = readFileSync(join(root, 'THIRD-PARTY-NOTICES'), 'utf8');
const publishedPath = join(root, 'apps/web/public/THIRD-PARTY-NOTICES.txt');
check('published notices copy exists', existsSync(publishedPath));
if (existsSync(publishedPath)) {
  check(
    'published notices match the root notices byte for byte',
    readFileSync(publishedPath, 'utf8') === notices,
  );
}
for (const needle of ['token-ui', 'Trust Wallet Core', 'Fontsource', 'WDK']) {
  check(`notices name ${needle}`, notices.includes(needle));
}
const fonts = readFileSync(
  join(root, 'apps/web/public/FONT-LICENSES.txt'),
  'utf8',
);
check('font licences carry the OFL text', fonts.includes('SIL Open Font License'));
check(
  'token-ui licence text is in the tree',
  existsSync(join(root, 'apps/web/src/ui/LICENSE-token-ui')),
);
check(
  'token-ui provenance notice is in the tree',
  existsSync(join(root, 'apps/web/src/ui/NOTICE.md')),
);
const androidLicences = join(
  root,
  'apps/android/app/src/main/assets/licences',
);
check(
  'Android licence texts ship in the app',
  existsSync(androidLicences) && readdirSync(androidLicences).length > 0,
);
check(
  'Android AAR provenance is recorded',
  existsSync(join(root, 'apps/android/app/libs/PROVENANCE.md')),
);
check(
  'WDK template record is present',
  existsSync(join(root, 'templates/android/UPSTREAM.md')),
);
// A-SC30: the bundled-dependency list shipped in the published
// site must match the production lockfile set.
const { BUNDLED_NOTICES_PATH, expectedBundledNotices } = await import(
  './generate-bundled-notices.mjs'
);
const bundledPath = join(root, BUNDLED_NOTICES_PATH);
check('bundled notices ship in the published site', existsSync(bundledPath));
if (existsSync(bundledPath)) {
  check(
    'bundled notices match the production lockfile',
    readFileSync(bundledPath, 'utf8') === expectedBundledNotices(root),
  );
}
check(
  'notices point at the bundled-dependency list',
  notices.includes('BUNDLED-NOTICES.txt'),
);

if (failures.length > 0) {
  console.error(`check-notices: ${failures.length} failure(s)`);
  for (const failure of failures) console.error(`- ${failure}`);
  process.exit(1);
}
console.log('check-notices: notices complete and shipped');
