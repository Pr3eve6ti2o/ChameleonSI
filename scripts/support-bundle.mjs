#!/usr/bin/env node
// support-bundle.mjs — DEV-15 privacy-safe support bundle
// export.
//
// "It does not build on my machine" is only debuggable with
// versions and file state, and only safe to share if the
// bundle cannot carry a secret. This exporter is allow-list
// only: runtime versions, package name/version/engines, the
// git commit, SHA-256 of the manifests and lockfiles, and
// environment *presence* (never values) for a short named
// list plus a count of VITE_ variables. Wallet data, file
// contents, paths outside the repo root name, and every
// environment value are excluded by construction, and a
// self-check refuses to emit a bundle that contains any
// environment value of eight characters or more.
//
//   node scripts/support-bundle.mjs [--out bundle.json]
//   node scripts/support-bundle.mjs --check bundle.json
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ENV_PRESENCE = ['CI', 'NODE_ENV', 'npm_config_user_agent'];
const HASHED_FILES = [
  'package.json',
  'package-lock.json',
  'apps/web/package.json',
  'apps/web/package-lock.json',
];
const SECRET_PATTERNS = [
  /Bearer\s+[A-Za-z0-9._~+/=-]{8,}/,
  /-----BEGIN [A-Z ]*PRIVATE KEY-----/,
  /\b(?:xprv|mnemonic|seed phrase)\b/i,
];

function readJson(path) {
  try {
    return JSON.parse(readFileSync(path, 'utf8'));
  } catch {
    return null;
  }
}

function gitCommit(root) {
  try {
    return execFileSync('git', ['-C', root, 'rev-parse', 'HEAD'], {
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
  } catch {
    return null;
  }
}

/**
 * Build the allow-listed bundle. `env` and `now` are
 * injectable so tests can prove no value leaks.
 */
export function buildSupportBundle({ root, env = process.env, now = new Date() }) {
  const rootPackage = readJson(join(root, 'package.json'));
  const webPackage = readJson(join(root, 'apps/web/package.json'));
  const files = {};
  for (const relative of HASHED_FILES) {
    const path = join(root, relative);
    files[relative] = existsSync(path)
      ? createHash('sha256').update(readFileSync(path)).digest('hex')
      : null;
  }
  const bundle = {
    version: 1,
    generatedAt: now.toISOString(),
    repo: basename(root),
    gitCommit: gitCommit(root),
    runtime: {
      node: process.version,
      platform: process.platform,
      arch: process.arch,
    },
    packages: {
      root: rootPackage
        ? {
            name: rootPackage.name ?? null,
            version: rootPackage.version ?? null,
            engines: rootPackage.engines ?? null,
          }
        : null,
      web: webPackage
        ? {
            name: webPackage.name ?? null,
            version: webPackage.version ?? null,
            engines: webPackage.engines ?? null,
          }
        : null,
    },
    files,
    environment: {
      present: Object.fromEntries(
        ENV_PRESENCE.map((name) => [name, name in env]),
      ),
      viteVariableCount: Object.keys(env).filter((name) =>
        name.startsWith('VITE_'),
      ).length,
    },
  };
  const failures = checkSupportBundle(bundle, env);
  if (failures.length > 0) {
    throw new Error(`support bundle refused: ${failures.join('; ')}`);
  }
  return bundle;
}

/**
 * Validate a bundle: shape, no secret patterns, and (when
 * `env` is given) no environment value appears anywhere.
 */
export function checkSupportBundle(bundle, env = {}) {
  const failures = [];
  if (bundle?.version !== 1) failures.push('bundle version must be 1');
  if (typeof bundle?.generatedAt !== 'string') {
    failures.push('bundle generatedAt is required');
  }
  if (typeof bundle?.runtime?.node !== 'string') {
    failures.push('bundle runtime.node is required');
  }
  const serialised = JSON.stringify(bundle);
  for (const pattern of SECRET_PATTERNS) {
    if (pattern.test(serialised)) {
      failures.push('bundle matches a secret pattern');
    }
  }
  for (const value of Object.values(env)) {
    if (typeof value === 'string' && value.length >= 8 && serialised.includes(value)) {
      failures.push('bundle contains an environment value');
      break;
    }
  }
  return failures;
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const checkFlag = process.argv.indexOf('--check');
  if (checkFlag !== -1) {
    const bundle = readJson(process.argv[checkFlag + 1]);
    const failures = bundle
      ? checkSupportBundle(bundle)
      : ['bundle file is not valid JSON'];
    if (failures.length > 0) {
      for (const failure of failures) console.error(failure);
      process.exit(1);
    }
    console.log('support-bundle: bundle is valid and carries no secret pattern');
    return;
  }
  const bundle = buildSupportBundle({ root });
  const outFlag = process.argv.indexOf('--out');
  const text = `${JSON.stringify(bundle, null, 2)}\n`;
  if (outFlag !== -1) {
    writeFileSync(process.argv[outFlag + 1], text);
    console.log(`support-bundle: wrote ${process.argv[outFlag + 1]}`);
  } else {
    process.stdout.write(text);
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
