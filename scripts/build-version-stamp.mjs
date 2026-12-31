#!/usr/bin/env node
// build-version-stamp.mjs — DEV-32 build version stamp.
//
// A published bundle should be able to say which source it was
// built from without anyone guessing from a hashed asset name.
// The web build runs this after `vite build`; it writes
// dist/build-version.json with the package version and the git
// commit of the checkout, so the served site, a diagnostics
// fetch, or a support report can name the exact build. The stamp
// carries no timestamp: the same commit and version always stamp
// identically, which keeps rebuilds reproducible and diffable.
// Outside a git checkout the commit is recorded as "unknown"
// rather than invented.
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

/** The stamp object for a package version and commit (or null). */
export function buildVersionStamp(version, commit) {
  if (typeof version !== 'string' || !/^\d+\.\d+\.\d+$/.test(version)) {
    throw new Error(`build-version-stamp: bad package version ${version}`);
  }
  const known =
    typeof commit === 'string' && /^[0-9a-f]{40}$/.test(commit)
      ? commit
      : null;
  return {
    name: 'chameleonkit-web',
    version,
    commit: known ?? 'unknown',
    commitShort: known ? known.slice(0, 8) : 'unknown',
  };
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const distDir = resolve(process.argv[2] ?? join(root, 'apps/web/dist'));
  const manifest = JSON.parse(
    readFileSync(join(root, 'apps/web/package.json'), 'utf8'),
  );
  let commit;
  try {
    commit = execFileSync('git', ['rev-parse', 'HEAD'], {
      cwd: root,
      encoding: 'utf8',
    }).trim();
  } catch {
    commit = null;
  }
  const stamp = buildVersionStamp(manifest.version, commit);
  writeFileSync(
    join(distDir, 'build-version.json'),
    `${JSON.stringify(stamp, null, 2)}\n`,
  );
  console.log(
    `build-version-stamp: ${stamp.version} at ${stamp.commitShort} ` +
      `written to ${join(distDir, 'build-version.json')}`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
