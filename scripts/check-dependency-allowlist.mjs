#!/usr/bin/env node
// check-dependency-allowlist.mjs — F127 new-dependency guard.
//
// Install scripts are already off (.npmrc ignore-scripts=true in
// every tree) and Dependabot already soaks fresh releases
// (.github/dependabot.yml cooldown). The missing third leg was an
// allow-list: a direct dependency could be added to any manifest
// with no deliberate record. Now every direct dependency —
// dependencies, devDependencies, peerDependencies,
// optionalDependencies and overrides — in every in-scope manifest
// must be named in scripts/dependency-allowlist.json, and every
// allow-list entry must still be present, so removing a dependency
// also removes its entry. Adding a dependency is therefore a
// two-file change a reviewer can see, never a silent one.
//
// Scope: every tracked package.json except
// tools/autosweep-relayer/package.json, which is owned by the
// auto-sweep programme and deliberately not gated here.
// Transitive dependencies are not listed: the lockfiles pin them
// and check-lockfiles.mjs / npm audit cover their provenance.
//
// Runs before npm ci in CI, like the pin and lockfile checks: a
// new dependency is refused before its code is installed.
import { readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const MANIFESTS = [
  'package.json',
  'apps/web/package.json',
  'captcha/package.json',
  'packages/bigint-buffer/package.json',
  'packages/contracts/package.json',
  'tools/hdwallet-gen/package.json',
  'tools/package.json',
];

const DEPENDENCY_FIELDS = [
  'dependencies',
  'devDependencies',
  'peerDependencies',
  'optionalDependencies',
  'overrides',
];

/** Sorted unique direct-dependency names declared by one manifest. */
export function directDependencies(manifest) {
  const names = new Set();
  for (const field of DEPENDENCY_FIELDS) {
    const entries = manifest[field];
    if (entries === undefined) continue;
    if (typeof entries !== 'object' || entries === null || Array.isArray(entries)) {
      throw new Error(`${field} must be an object`);
    }
    for (const name of Object.keys(entries)) names.add(name);
  }
  return [...names].sort();
}

/**
 * Compare manifests (path -> parsed package.json) against the
 * allow-list (path -> names). Returns failure strings; empty is a
 * pass. Both directions fail: an unlisted dependency, and a stale
 * entry for a dependency that is gone.
 */
export function checkDependencyAllowlist(manifests, allowlist) {
  const failures = [];
  for (const path of Object.keys(manifests)) {
    if (!(path in allowlist)) {
      failures.push(`${path}: manifest is not in the allow-list file`);
    }
  }
  for (const [path, allowed] of Object.entries(allowlist)) {
    if (!(path in manifests)) {
      failures.push(`${path}: allow-list entry for a manifest not in scope`);
      continue;
    }
    if (!Array.isArray(allowed) || allowed.some((n) => typeof n !== 'string')) {
      failures.push(`${path}: allow-list entry must be an array of names`);
      continue;
    }
    const allowedSet = new Set(allowed);
    if (allowedSet.size !== allowed.length) {
      failures.push(`${path}: allow-list entry has duplicate names`);
    }
    const sorted = [...allowed].sort();
    if (allowed.some((name, index) => name !== sorted[index])) {
      failures.push(`${path}: allow-list entry is not sorted`);
    }
    const actual = directDependencies(manifests[path]);
    for (const name of actual) {
      if (!allowedSet.has(name)) {
        failures.push(
          `${path}: direct dependency "${name}" is not on the allow-list ` +
            '(add it to scripts/dependency-allowlist.json in the same change, with the reason in the commit message)',
        );
      }
    }
    const actualSet = new Set(actual);
    for (const name of allowed) {
      if (!actualSet.has(name)) {
        failures.push(
          `${path}: allow-list entry "${name}" is stale — the dependency is gone, remove the entry`,
        );
      }
    }
  }
  return failures;
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const allowlist = JSON.parse(
    readFileSync(join(root, 'scripts/dependency-allowlist.json'), 'utf8'),
  );
  const manifests = {};
  for (const path of MANIFESTS) {
    manifests[path] = JSON.parse(readFileSync(join(root, path), 'utf8'));
  }
  const failures = checkDependencyAllowlist(manifests, allowlist.manifests ?? {});
  if (failures.length > 0) {
    for (const failure of failures) console.error(failure);
    console.error(`check-dependency-allowlist: ${failures.length} failure(s)`);
    process.exit(1);
  }
  const total = Object.values(manifests).reduce(
    (sum, manifest) => sum + directDependencies(manifest).length,
    0,
  );
  console.log(
    `check-dependency-allowlist: ${total} direct dependencies across ` +
      `${MANIFESTS.length} manifests, all allow-listed`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
