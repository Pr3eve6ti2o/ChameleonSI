// lockfile-digest.mjs — DEV-38: a review digest of lockfile
// changes against a git ref (default HEAD), so a dependency update
// is reviewed as "these packages changed version or licence"
// instead of a thousand-line lockfile diff. Covers the same
// committed lockfiles as the SBOM generator. Read-only: it never
// edits a lockfile, and it makes no network call — advisory data
// stays with the security-audit workflow.
// Usage: node scripts/lockfile-digest.mjs [--base <git-ref>]
import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const LOCKFILES = [
  'package-lock.json',
  'apps/web/package-lock.json',
  'tools/hdwallet-gen/package-lock.json',
  'captcha/package-lock.json',
];

function packagesOf(lock) {
  const packages = new Map();
  for (const [location, entry] of Object.entries(lock?.packages ?? {})) {
    if (!location.includes('node_modules/') || !entry.version) continue;
    const name = location.split('node_modules/').pop();
    packages.set(`${name}@${location}`, {
      name,
      version: entry.version,
      licence: entry.license ?? null,
    });
  }
  return packages;
}

export function diffLockfiles(oldLock, newLock) {
  const before = packagesOf(oldLock);
  const after = packagesOf(newLock);
  const added = [];
  const removed = [];
  const changed = [];
  for (const [key, entry] of after) {
    const old = before.get(key);
    if (!old) added.push(entry);
    else if (old.version !== entry.version || old.licence !== entry.licence) {
      changed.push({ name: entry.name, from: old, to: entry });
    }
  }
  for (const [key, entry] of before) {
    if (!after.has(key)) removed.push(entry);
  }
  const byName = (a, b) => a.name.localeCompare(b.name);
  return {
    added: added.sort(byName),
    removed: removed.sort(byName),
    changed: changed.sort(byName),
  };
}

function main() {
  const baseIndex = process.argv.indexOf('--base');
  const base = baseIndex >= 0 ? process.argv[baseIndex + 1] : 'HEAD';
  let total = 0;
  for (const lockfile of LOCKFILES) {
    if (!existsSync(join(root, lockfile))) continue;
    let oldText;
    try {
      oldText = execFileSync('git', ['show', `${base}:${lockfile}`], {
        cwd: root,
        encoding: 'utf8',
        maxBuffer: 64 * 1024 * 1024,
      });
    } catch {
      console.log(`${lockfile}: not present at ${base}, skipped`);
      continue;
    }
    const diff = diffLockfiles(
      JSON.parse(oldText),
      JSON.parse(readFileSync(join(root, lockfile), 'utf8')),
    );
    const count = diff.added.length + diff.removed.length + diff.changed.length;
    total += count;
    console.log(
      `${lockfile}: ${diff.added.length} added, ${diff.removed.length} removed, ` +
        `${diff.changed.length} changed (vs ${base})`,
    );
    for (const entry of diff.added) console.log(`  + ${entry.name}@${entry.version}`);
    for (const entry of diff.removed) console.log(`  - ${entry.name}@${entry.version}`);
    for (const entry of diff.changed) {
      const licence =
        entry.from.licence !== entry.to.licence
          ? `, licence ${entry.from.licence ?? 'none'} -> ${entry.to.licence ?? 'none'}`
          : '';
      console.log(
        `  ~ ${entry.name} ${entry.from.version} -> ${entry.to.version}${licence}`,
      );
    }
  }
  console.log(`lockfile digest: ${total} package changes vs ${base}`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();
