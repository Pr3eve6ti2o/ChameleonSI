#!/usr/bin/env node
// check-fixtures.mjs — DEV-12 fixture freshness and schema
// validator.
//
// Deterministic fixtures are only useful while they still
// describe the tree. This checker validates the web fixture
// surface in both directions:
//
// - apps/web/e2e/manifest.json: every case has a unique,
//   sequential E2E id and non-empty title/phase/covers/asserts;
//   every case file exists; every *.spec.ts in apps/web/e2e is
//   listed exactly once (a new spec cannot land unlisted, a
//   deleted spec cannot stay listed); the case count the
//   manifest claims in its $schema text matches the real count;
//   the harness command names npm scripts that exist in
//   apps/web/package.json and a config path that exists; both
//   harness modes (mocked default, live opt-in) are recorded.
// - apps/web/e2e/network-fixtures.ts: exports the live-mode
//   probe and the deterministic installer, live mode stays an
//   explicit E2E_LIVE=1 opt-in, and the fixture performs no
//   real fetch of its own.
// - test/fixture-oracle-vectors.json: each chain carries
//   index-0/index-1 addresses and an xpub as non-empty strings,
//   and the NEGATIVE set is a non-empty map of non-empty
//   strings — a truncated vectors file fails here instead of
//   silently lowering derivation coverage.
//
// Android test fixtures are out of scope for this checker.
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

function isNonEmptyString(value) {
  return typeof value === 'string' && value.trim().length > 0;
}

/**
 * Validate the E2E manifest against the spec files on disk.
 * Pure. specFiles are basenames like "create-wallet.spec.ts";
 * existingPaths is a Set of repo-relative paths that exist;
 * webScripts is the apps/web package.json scripts object.
 */
export function validateManifest(manifest, { specFiles, existingPaths, webScripts }) {
  const problems = [];
  const cases = Array.isArray(manifest?.cases) ? manifest.cases : [];
  if (cases.length === 0) problems.push('manifest has no cases');

  const claimed = String(manifest?.$schema ?? '').match(/(\d+)\s+cases/);
  if (!claimed) {
    problems.push('manifest $schema does not state a case count');
  } else if (Number(claimed[1]) !== cases.length) {
    problems.push(
      `manifest $schema claims ${claimed[1]} cases but lists ${cases.length}`);
  }

  const seenFiles = new Set();
  cases.forEach((entry, index) => {
    const expectedId = `E2E-${String(index + 1).padStart(2, '0')}`;
    if (entry.id !== expectedId) {
      problems.push(`case ${index + 1} id "${entry.id}" is not sequential (expected ${expectedId})`);
    }
    for (const field of ['title', 'phase', 'covers', 'file']) {
      if (!isNonEmptyString(entry[field])) {
        problems.push(`case ${entry.id ?? index + 1} has an empty ${field}`);
      }
    }
    if (!Array.isArray(entry.asserts) || entry.asserts.length === 0 ||
        !entry.asserts.every(isNonEmptyString)) {
      problems.push(`case ${entry.id ?? index + 1} asserts must be non-empty strings`);
    }
    if (isNonEmptyString(entry.file)) {
      if (seenFiles.has(entry.file)) {
        problems.push(`spec file ${entry.file} is listed more than once`);
      }
      seenFiles.add(entry.file);
      const repoPath = `apps/web/${entry.file}`;
      if (!existingPaths.has(repoPath)) {
        problems.push(`case ${entry.id} file ${repoPath} does not exist`);
      }
    }
  });

  for (const spec of specFiles) {
    if (!seenFiles.has(`e2e/${spec}`)) {
      problems.push(`spec file e2e/${spec} is not listed in the manifest`);
    }
  }

  const harness = manifest?.harness ?? {};
  if (!isNonEmptyString(harness.config) || !existingPaths.has(harness.config)) {
    problems.push(`harness config "${harness.config}" does not exist`);
  }
  const command = String(harness.command ?? '');
  for (const match of command.matchAll(/npm run ([\w:-]+)/g)) {
    if (!webScripts || !(match[1] in webScripts)) {
      problems.push(`harness command names missing apps/web script "${match[1]}"`);
    }
  }
  for (const mode of ['mocked', 'live']) {
    if (!isNonEmptyString(harness.modes?.[mode])) {
      problems.push(`harness modes.${mode} is not recorded`);
    }
  }
  return problems;
}

/** Validate the network-fixture source shape. Pure. */
export function validateNetworkFixtures(source) {
  const problems = [];
  if (!/export function isLiveE2e\(\)/.test(source)) {
    problems.push('network-fixtures.ts does not export isLiveE2e()');
  }
  if (!/export (?:async )?function installDeterministicNetwork\(/.test(source)) {
    problems.push('network-fixtures.ts does not export installDeterministicNetwork()');
  }
  if (!source.includes("process.env.E2E_LIVE === '1'")) {
    problems.push('live mode is not gated on the explicit E2E_LIVE=1 opt-in');
  }
  if (/\bfetch\(/.test(source)) {
    problems.push('network-fixtures.ts performs a real fetch; fixtures must stay canned');
  }
  return problems;
}

/** Validate the fixture-oracle vectors shape. Pure. */
export function validateOracleVectors(vectors) {
  const problems = [];
  const fixtures = vectors?.FIXTURES;
  if (!fixtures || typeof fixtures !== 'object' || Object.keys(fixtures).length === 0) {
    problems.push('fixture-oracle-vectors.json has no FIXTURES chains');
  } else {
    for (const [chain, entry] of Object.entries(fixtures)) {
      for (const field of ['0', '1', 'xpub']) {
        if (!isNonEmptyString(entry?.[field])) {
          problems.push(`FIXTURES.${chain}.${field} is missing or empty`);
        }
      }
    }
  }
  const negative = vectors?.NEGATIVE;
  if (!negative || typeof negative !== 'object' || Object.keys(negative).length === 0) {
    problems.push('fixture-oracle-vectors.json NEGATIVE set is empty');
  } else {
    for (const [name, value] of Object.entries(negative)) {
      if (!isNonEmptyString(value)) {
        problems.push(`NEGATIVE.${name} is missing or empty`);
      }
    }
  }
  return problems;
}

function main() {
  const problems = [];
  const manifest = JSON.parse(
    readFileSync(join(root, 'apps/web/e2e/manifest.json'), 'utf8'));
  const specFiles = readdirSync(join(root, 'apps/web/e2e'))
    .filter((file) => file.endsWith('.spec.ts'))
    .sort();
  const existingPaths = new Set(
    specFiles.map((file) => `apps/web/e2e/${file}`));
  if (existsSync(join(root, 'apps/web/playwright.config.ts'))) {
    existingPaths.add('apps/web/playwright.config.ts');
  }
  const webPackage = JSON.parse(
    readFileSync(join(root, 'apps/web/package.json'), 'utf8'));
  problems.push(...validateManifest(manifest, {
    specFiles,
    existingPaths,
    webScripts: webPackage.scripts ?? {},
  }));
  problems.push(...validateNetworkFixtures(
    readFileSync(join(root, 'apps/web/e2e/network-fixtures.ts'), 'utf8')));
  problems.push(...validateOracleVectors(JSON.parse(
    readFileSync(join(root, 'test/fixture-oracle-vectors.json'), 'utf8'))));

  if (problems.length > 0) {
    for (const problem of problems) console.error(`check-fixtures: ${problem}`);
    return 1;
  }
  console.log(
    `check-fixtures: OK (${manifest.cases.length} E2E cases listed and present, ` +
    'mocked-by-default fixtures, oracle vectors complete)');
  return 0;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exit(main());
}
