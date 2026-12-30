#!/usr/bin/env node
// doctor.mjs — GD-25 one-command setup and environment doctor.
//
// `node scripts/doctor.mjs` (or `npm run doctor`) checks the local
// toolchain against what the repo actually requires — the Node
// range in package.json engines and .nvmrc, Python >= 3.11, git,
// the committed lockfiles, and whether dependencies are installed
// in the three npm trees (root, apps/web, tools/hdwallet-gen).
// It is read-only: it reports, it does not install or edit.
//
// `node scripts/doctor.mjs --setup` (or `npm run setup`) is the
// one-command setup: it runs the doctor first and refuses to
// install on a wrong Node major, then runs `npm ci` in each tree
// (lockfile-exact, install scripts stay governed by each tree's
// .npmrc), then re-runs the doctor. `--setup --dry-run` prints
// the install plan without executing it. `--json` prints the
// doctor report as JSON for tooling.
//
// A missing node_modules is a warning, not a failure: a fresh
// clone is a normal state, and the report names the setup
// command that fixes it. A wrong Node major, a missing lockfile
// or a missing .env.example is a failure (exit 1).
import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

export const NPM_TREES = ['.', 'apps/web', 'tools/hdwallet-gen'];

/** The install plan --setup executes, in order. Pure. */
export function setupPlan() {
  return NPM_TREES.map((tree) => ({
    tree,
    command: 'npm',
    args: ['ci'],
  }));
}

function parseMajor(version) {
  const match = String(version ?? '').match(/(\d+)(?:\.(\d+))?/);
  if (!match) return null;
  return { major: Number(match[1]), minor: Number(match[2] ?? 0) };
}

/**
 * Evaluate an environment snapshot. Pure: the CLI gathers the
 * snapshot, tests feed synthetic ones.
 * snapshot: { nodeVersion, nvmrc, pythonVersion, gitVersion,
 *             present: { [repoRelativePath]: boolean } }
 * Returns { checks: [{name, status, detail}], ok } where status
 * is 'pass' | 'warn' | 'fail' and ok means no failures.
 */
export function evaluateEnvironment(snapshot) {
  const checks = [];
  const add = (name, status, detail) => checks.push({ name, status, detail });

  const node = parseMajor(snapshot.nodeVersion);
  if (!node) {
    add('node', 'fail', `could not parse Node version "${snapshot.nodeVersion}"`);
  } else if (node.major !== 22) {
    add('node', 'fail',
      `Node ${snapshot.nodeVersion} is outside engines ">=22 <23"; ` +
      'use Node 22 (see .nvmrc) before installing');
  } else {
    add('node', 'pass', `Node ${snapshot.nodeVersion} matches engines ">=22 <23"`);
  }

  const nvmrc = String(snapshot.nvmrc ?? '').trim();
  if (nvmrc === '22') {
    add('.nvmrc', 'pass', '.nvmrc pins Node 22');
  } else {
    add('.nvmrc', 'fail', `.nvmrc says "${nvmrc}", expected "22"`);
  }

  const python = parseMajor(snapshot.pythonVersion);
  if (!python) {
    add('python', 'warn', 'python3 not found; Python checks and tools need Python >= 3.11');
  } else if (python.major < 3 || (python.major === 3 && python.minor < 11)) {
    add('python', 'fail', `Python ${snapshot.pythonVersion} is below engines ">=3.11"`);
  } else {
    add('python', 'pass', `Python ${snapshot.pythonVersion} matches engines ">=3.11"`);
  }

  if (snapshot.gitVersion) {
    add('git', 'pass', `git ${snapshot.gitVersion}`);
  } else {
    add('git', 'fail', 'git not found on PATH');
  }

  const present = snapshot.present ?? {};
  for (const tree of NPM_TREES) {
    const lock = tree === '.' ? 'package-lock.json' : `${tree}/package-lock.json`;
    if (present[lock]) {
      add(`lockfile ${lock}`, 'pass', 'committed lockfile present');
    } else {
      add(`lockfile ${lock}`, 'fail', 'lockfile missing; npm ci cannot run in this tree');
    }
    const modules = tree === '.' ? 'node_modules' : `${tree}/node_modules`;
    if (present[modules]) {
      add(`installed ${tree}`, 'pass', 'node_modules present');
    } else {
      add(`installed ${tree}`, 'warn',
        'node_modules missing; run `npm run setup` (or `npm ci` in this tree)');
    }
  }

  if (present['apps/web/.env.example']) {
    add('apps/web/.env.example', 'pass', 'web env template present');
  } else {
    add('apps/web/.env.example', 'fail', 'web env template missing');
  }

  return { checks, ok: checks.every((c) => c.status !== 'fail') };
}

function commandVersion(command, args) {
  const result = spawnSync(command, args, { encoding: 'utf8' });
  if (result.error || result.status !== 0) return null;
  return `${result.stdout ?? ''}${result.stderr ?? ''}`.trim();
}

function gatherSnapshot() {
  const present = {};
  const paths = [
    'package-lock.json', 'node_modules',
    'apps/web/package-lock.json', 'apps/web/node_modules',
    'tools/hdwallet-gen/package-lock.json', 'tools/hdwallet-gen/node_modules',
    'apps/web/.env.example',
  ];
  for (const path of paths) present[path] = existsSync(join(root, path));
  let nvmrc;
  try {
    nvmrc = readFileSync(join(root, '.nvmrc'), 'utf8');
  } catch {
    nvmrc = '';
  }
  const pythonRaw = commandVersion('python3', ['--version']);
  const gitRaw = commandVersion('git', ['--version']);
  return {
    nodeVersion: process.versions.node,
    nvmrc,
    pythonVersion: pythonRaw ? pythonRaw.replace(/^Python\s+/, '') : null,
    gitVersion: gitRaw ? gitRaw.replace(/^git version\s+/, '') : null,
    present,
  };
}

function printReport(report) {
  for (const check of report.checks) {
    const mark = check.status === 'pass' ? 'ok  ' : check.status === 'warn' ? 'warn' : 'FAIL';
    console.log(`${mark} ${check.name}: ${check.detail}`);
  }
  console.log(report.ok
    ? 'doctor: OK (no failures; warnings above are setup hints)'
    : 'doctor: FAIL (fix the failures above, then re-run)');
}

function main(argv) {
  const json = argv.includes('--json');
  const setup = argv.includes('--setup');
  const dryRun = argv.includes('--dry-run');

  const report = evaluateEnvironment(gatherSnapshot());
  if (json && !setup) {
    console.log(JSON.stringify(report, null, 2));
    return report.ok ? 0 : 1;
  }
  printReport(report);
  if (!setup) return report.ok ? 0 : 1;

  const nodeCheck = report.checks.find((c) => c.name === 'node');
  if (nodeCheck.status === 'fail') {
    console.error('setup: refusing to install on an unsupported Node version');
    return 1;
  }
  for (const step of setupPlan()) {
    const where = step.tree === '.' ? 'repo root' : step.tree;
    console.log(`setup: ${step.command} ${step.args.join(' ')} in ${where}${dryRun ? ' (dry run)' : ''}`);
    if (dryRun) continue;
    const result = spawnSync(step.command, step.args, {
      cwd: join(root, step.tree),
      stdio: 'inherit',
    });
    if (result.error || result.status !== 0) {
      console.error(`setup: npm ci failed in ${where}`);
      return 1;
    }
  }
  if (dryRun) return 0;
  const after = evaluateEnvironment(gatherSnapshot());
  printReport(after);
  return after.ok ? 0 : 1;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exit(main(process.argv.slice(2)));
}
