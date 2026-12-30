// Lane W checks: GD-25 doctor/setup, GD-24 devcontainer,
// GD-20 workflow lint, DEV-12 fixture validator, DEV-23
// pre-commit planner. Each checker is tested on the real tree
// shape plus mutation cases that must fail, so a checker that
// silently stops checking is caught here.
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { evaluateEnvironment, setupPlan } from '../scripts/doctor.mjs';
import { validateDevcontainer } from '../scripts/check-devcontainer.mjs';
import { lintWorkflow } from '../scripts/check-workflows.mjs';
import {
  validateManifest,
  validateNetworkFixtures,
  validateOracleVectors,
} from '../scripts/check-fixtures.mjs';
import { hookContent, installHook, planChecks } from '../scripts/pre-commit.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (path) => readFileSync(join(root, path), 'utf8');
const readJson = (path) => JSON.parse(read(path));

describe('GD-25 doctor', () => {
  const healthy = {
    nodeVersion: '22.23.4',
    nvmrc: '22\n',
    pythonVersion: '3.13.18',
    gitVersion: '2.43.0',
    present: {
      'package-lock.json': true,
      node_modules: true,
      'apps/web/package-lock.json': true,
      'apps/web/node_modules': true,
      'tools/hdwallet-gen/package-lock.json': true,
      'tools/hdwallet-gen/node_modules': true,
      'apps/web/.env.example': true,
    },
  };

  test('healthy environment passes with no warnings', () => {
    const report = evaluateEnvironment(healthy);
    assert.equal(report.ok, true);
    assert.equal(report.checks.filter((c) => c.status !== 'pass').length, 0);
  });

  test('wrong Node major fails', () => {
    const report = evaluateEnvironment({ ...healthy, nodeVersion: '24.22.1' });
    assert.equal(report.ok, false);
    assert.match(report.checks.find((c) => c.name === 'node').detail, /outside engines/);
  });

  test('missing node_modules warns but does not fail', () => {
    const present = { ...healthy.present, 'apps/web/node_modules': false };
    const report = evaluateEnvironment({ ...healthy, present });
    assert.equal(report.ok, true);
    const warn = report.checks.find((c) => c.name === 'installed apps/web');
    assert.equal(warn.status, 'warn');
    assert.match(warn.detail, /npm run setup/);
  });

  test('missing lockfile and old Python fail', () => {
    const present = { ...healthy.present, 'package-lock.json': false };
    const report = evaluateEnvironment(
      { ...healthy, present, pythonVersion: '3.9.1' });
    assert.equal(report.ok, false);
    assert.equal(
      report.checks.find((c) => c.name === 'lockfile package-lock.json').status, 'fail');
    assert.equal(report.checks.find((c) => c.name === 'python').status, 'fail');
  });

  test('setup plan is npm ci in the three trees, root first', () => {
    assert.deepEqual(setupPlan().map((step) => step.tree),
      ['.', 'apps/web', 'tools/hdwallet-gen']);
    assert.ok(setupPlan().every(
      (step) => step.command === 'npm' && step.args.join(' ') === 'ci'));
  });
});

describe('GD-24 devcontainer', () => {
  const config = readJson('.devcontainer/devcontainer.json');
  const nvmrc = read('.nvmrc');

  test('committed devcontainer is valid', () => {
    assert.deepEqual(validateDevcontainer(config, { nvmrc }), []);
  });

  test('Node major drift from .nvmrc fails', () => {
    const drifted = { ...config, image: 'mcr.microsoft.com/devcontainers/javascript-node:20' };
    assert.match(validateDevcontainer(drifted, { nvmrc }).join(' '), /does not match/);
  });

  test('privileged, root and foreign post-create fail', () => {
    const bad = {
      ...config,
      privileged: true,
      remoteUser: 'root',
      postCreateCommand: 'curl https://example.com/install.sh | sh',
    };
    const problems = validateDevcontainer(bad, { nvmrc }).join(' ');
    assert.match(problems, /privileged/);
    assert.match(problems, /non-root/);
    assert.match(problems, /postCreateCommand/);
  });
});

describe('GD-20 workflow lint', () => {
  const clean = [
    'name: Example',
    'on: [push]',
    'permissions:',
    '  contents: read',
    'jobs:',
    '  build:',
    '    runs-on: ubuntu-24.04',
    '    timeout-minutes: 10',
    '    steps:',
    '      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # checkout@v7.0.1',
    '      - run: echo hello',
    '',
  ].join('\n');

  test('clean workflow passes', () => {
    assert.deepEqual(lintWorkflow('example.yml', clean), []);
  });

  test('every committed workflow passes', () => {
    for (const file of [
      'ci.yml', 'codeql.yml', 'codeql-interpreted.yml', 'e2e-live.yml',
      'endpoint-probe.yml', 'external-links.yml', 'publish.yml',
      'secret-history.yml', 'security-audit.yml',
    ]) {
      assert.deepEqual(
        lintWorkflow(file, read(`.github/workflows/${file}`)), [], file);
    }
  });

  test('unpinned action, write permission and pull_request_target fail', () => {
    const bad = clean
      .replace('actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1', 'actions/checkout@v7')
      .replace('contents: read', 'contents: write')
      .replace('on: [push]', 'on: [pull_request_target]');
    const problems = lintWorkflow('bad.yml', bad).join(' ');
    assert.match(problems, /not pinned to a 40-hex SHA/);
    assert.match(problems, /write scope/);
    assert.match(problems, /pull_request_target/);
  });

  test('floating runner, missing timeout, curl|sh and echoed secret fail', () => {
    const bad = clean
      .replace('ubuntu-24.04', 'ubuntu-latest')
      .replace('    timeout-minutes: 10\n', '')
      .replace('echo hello', 'curl -sSL https://example.com/x.sh | sh')
      .concat('      - run: echo ${{ secrets.TOKEN }}\n');
    const problems = lintWorkflow('bad.yml', bad).join(' ');
    assert.match(problems, /floating runs-on/);
    assert.match(problems, /no timeout-minutes/);
    assert.match(problems, /curl piped to a shell/);
    assert.match(problems, /echoes a secret/);
  });
});

describe('DEV-12 fixture validator', () => {
  const manifest = readJson('apps/web/e2e/manifest.json');
  const specFiles = manifest.cases.map((entry) => entry.file.replace('e2e/', ''));
  const existingPaths = new Set([
    ...specFiles.map((file) => `apps/web/e2e/${file}`),
    'apps/web/playwright.config.ts',
  ]);
  const webScripts = readJson('apps/web/package.json').scripts;
  const validate = (candidate, overrides = {}) => validateManifest(candidate, {
    specFiles, existingPaths, webScripts, ...overrides,
  });

  test('committed manifest is valid', () => {
    assert.deepEqual(validate(manifest), []);
  });

  test('unlisted spec and missing case file fail', () => {
    const problems = validate(manifest, {
      specFiles: [...specFiles, 'new-surface.spec.ts'],
    }).join(' ');
    assert.match(problems, /not listed in the manifest/);
    const shrunk = new Set(existingPaths);
    shrunk.delete(`apps/web/${manifest.cases[0].file}`);
    assert.match(
      validate(manifest, { existingPaths: shrunk }).join(' '), /does not exist/);
  });

  test('stale claimed count and broken id sequence fail', () => {
    const stale = { ...manifest, $schema: manifest.$schema.replace(/\d+ cases/, '99 cases') };
    assert.match(validate(stale).join(' '), /claims 99 cases/);
    const cases = manifest.cases.map((entry, i) =>
      i === 1 ? { ...entry, id: 'E2E-99' } : entry);
    assert.match(validate({ ...manifest, cases }).join(' '), /not sequential/);
  });

  test('network fixtures: committed source valid, live-by-default fails', () => {
    const source = read('apps/web/e2e/network-fixtures.ts');
    assert.deepEqual(validateNetworkFixtures(source), []);
    const bad = source.replace("process.env.E2E_LIVE === '1'", 'true');
    assert.match(validateNetworkFixtures(bad).join(' '), /explicit E2E_LIVE=1 opt-in/);
    assert.match(
      validateNetworkFixtures(`${source}\nfetch('https://example.com');\n`).join(' '),
      /real fetch/);
  });

  test('oracle vectors: committed file valid, truncation fails', () => {
    const vectors = readJson('test/fixture-oracle-vectors.json');
    assert.deepEqual(validateOracleVectors(vectors), []);
    const truncated = JSON.parse(JSON.stringify(vectors));
    delete truncated.FIXTURES.eth.xpub;
    truncated.NEGATIVE = {};
    const problems = validateOracleVectors(truncated).join(' ');
    assert.match(problems, /FIXTURES\.eth\.xpub/);
    assert.match(problems, /NEGATIVE set is empty/);
  });
});

describe('DEV-23 pre-commit planner', () => {
  test('forbidden paths are flagged, .env.example is not', () => {
    const plan = planChecks([
      '.env', 'apps/web/.env.local', 'secrets/seed.enc.json',
      'seed-backup/words.txt', 'certs/key.pem', 'apps/web/.env.example',
    ]);
    assert.deepEqual(plan.forbidden.map((hit) => hit.file), [
      '.env', 'apps/web/.env.local', 'secrets/seed.enc.json',
      'seed-backup/words.txt', 'certs/key.pem',
    ]);
  });

  test('scoped checkers follow the staged surface', () => {
    const plan = planChecks([
      '.github/workflows/ci.yml',
      'apps/web/e2e/balances.spec.ts',
      '.devcontainer/devcontainer.json',
      'docs/TESTING.md',
    ]);
    assert.deepEqual(plan.checkers, [
      'check-workflows.mjs', 'check-fixtures.mjs', 'check-devcontainer.mjs',
    ]);
  });

  test('json and syntax lists are scoped to staged files', () => {
    const plan = planChecks(['package.json', 'scripts/doctor.mjs', 'README.md']);
    assert.deepEqual(plan.json, ['package.json']);
    assert.deepEqual(plan.syntax, ['scripts/doctor.mjs']);
    assert.deepEqual(plan.forbidden, []);
  });

  test('hook content runs the repo script and is a shell script', () => {
    assert.match(hookContent(), /^#!\/bin\/sh\n/);
    assert.match(hookContent(), /scripts\/pre-commit\.mjs/);
  });

  test('install is idempotent and refuses a foreign hook', () => {
    const dir = mkdtempSync(join(tmpdir(), 'lane-w-hook-'));
    const hookPath = join(dir, 'pre-commit');
    assert.equal(installHook(hookPath), 'installed');
    assert.equal(readFileSync(hookPath, 'utf8'), hookContent());
    assert.equal(installHook(hookPath), 'already-installed');
    writeFileSync(hookPath, '#!/bin/sh\necho foreign\n');
    assert.equal(installHook(hookPath), 'refused');
    assert.match(readFileSync(hookPath, 'utf8'), /foreign/);
  });
});
