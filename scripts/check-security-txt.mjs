// check-security-txt.mjs — OPS-17: the deployed security.txt
// (apps/web/public/.well-known/security.txt, copied into the
// published site by the build) must stay valid and unexpired.
// RFC 9116 requires Contact and Expires; this gate also requires
// Policy, https URLs, and an expiry at least 90 days out so the
// file is renewed before it silently lapses.
// Usage: node scripts/check-security-txt.mjs
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
export const MIN_EXPIRY_DAYS = 90;

export function validateSecurityTxt(text, now = new Date()) {
  const failures = [];
  const fields = new Map();
  for (const line of text.split('\n')) {
    const match = line.match(/^([A-Za-z-]+):\s*(.+?)\s*$/);
    if (match) fields.set(match[1].toLowerCase(), match[2]);
  }
  for (const required of ['contact', 'expires', 'policy']) {
    if (!fields.has(required)) failures.push(`missing ${required} field`);
  }
  for (const urlField of ['contact', 'policy']) {
    const value = fields.get(urlField);
    if (value && !value.startsWith('https://')) {
      failures.push(`${urlField} is not an https URL: ${value}`);
    }
  }
  const expires = fields.get('expires');
  if (expires) {
    const expiry = new Date(expires);
    if (Number.isNaN(expiry.getTime())) {
      failures.push(`expires is not a valid date: ${expires}`);
    } else {
      const days = (expiry.getTime() - now.getTime()) / 86_400_000;
      if (days < MIN_EXPIRY_DAYS) {
        failures.push(
          `expires in ${Math.floor(days)} days (< ${MIN_EXPIRY_DAYS}) — renew security.txt`,
        );
      }
    }
  }
  return failures;
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const text = readFileSync(
    join(root, 'apps/web/public/.well-known/security.txt'),
    'utf8',
  );
  const failures = validateSecurityTxt(text);
  // Without .nojekyll at the published root, GitHub Pages runs
  // Jekyll, which drops dot-directories such as .well-known and
  // security.txt 404s live although it is in dist (2026-12-30).
  if (!existsSync(join(root, 'apps/web/public/.nojekyll'))) {
    failures.push('missing apps/web/public/.nojekyll — Pages/Jekyll would drop .well-known/security.txt');
  }
  if (failures.length > 0) {
    for (const failure of failures) console.error(`security-txt: ${failure}`);
    process.exit(1);
  }
  console.log('security-txt: OK (contact, policy, expiry horizon, .nojekyll present)');
}
