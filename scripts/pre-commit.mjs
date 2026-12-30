#!/usr/bin/env node
// pre-commit.mjs — DEV-23 fast local pre-commit checks.
//
// CI is the gate; this is the fast local subset that catches the
// common breakages before a commit exists, scoped to the staged
// files so it stays in seconds:
//
// - forbidden paths staged (.env files, secrets/, seed-backup/,
//   private-key files) — the CONTRIBUTING "Never commit" list;
// - the repo secret scan (scripts/secret-scan.mjs, the same
//   scan CI runs);
// - JSON files staged must parse;
// - staged .mjs/.js files must pass `node --check`;
// - when a workflow, the E2E fixture surface or the
//   devcontainer is staged, its checker runs too
//   (check-workflows / check-fixtures / check-devcontainer).
//
// Usage:
//   node scripts/pre-commit.mjs            check staged files
//   node scripts/pre-commit.mjs --install  install the git hook
//   npm run pre-commit                     same as the first form
//
// --install writes .git/hooks/pre-commit only when asked, and
// refuses to overwrite a hook it did not write. Nothing here
// installs itself, edits staged content, or runs the full test
// suites — that stays CI's job.
import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync, chmodSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

const FORBIDDEN = [
  { pattern: /(^|\/)\.env(\.|$)/, why: '.env files are never committed' },
  { pattern: /(^|\/)secrets\//, why: 'secrets/ is never committed' },
  { pattern: /(^|\/)seed-backup\//, why: 'seed-backup/ is never committed' },
  { pattern: /\.(pem|key|p12|pfx)$/, why: 'private-key files are never committed' },
];

/** The hook file --install writes. Pure. */
export function hookContent() {
  return [
    '#!/bin/sh',
    '# Installed by scripts/pre-commit.mjs --install (DEV-23).',
    '# Fast staged-file checks; CI remains the full gate.',
    'exec node "$(git rev-parse --show-toplevel)/scripts/pre-commit.mjs"',
    '',
  ].join('\n');
}

/**
 * Plan the checks for a staged-file list. Pure.
 * Returns { forbidden: [{file, why}], json: [], syntax: [],
 *           checkers: [] } where checkers are script names.
 */
export function planChecks(stagedFiles) {
  const plan = { forbidden: [], json: [], syntax: [], checkers: [] };
  const checkerFor = (file) => {
    if (file.startsWith('.github/workflows/')) return 'check-workflows.mjs';
    if (file.startsWith('apps/web/e2e/') ||
        file === 'test/fixture-oracle-vectors.json') return 'check-fixtures.mjs';
    if (file.startsWith('.devcontainer/')) return 'check-devcontainer.mjs';
    return null;
  };
  for (const file of stagedFiles) {
    for (const rule of FORBIDDEN) {
      if (rule.pattern.test(file) && !file.endsWith('.env.example')) {
        plan.forbidden.push({ file, why: rule.why });
      }
    }
    if (file.endsWith('.json')) plan.json.push(file);
    if (/\.(mjs|js)$/.test(file)) plan.syntax.push(file);
    const checker = checkerFor(file);
    if (checker && !plan.checkers.includes(checker)) plan.checkers.push(checker);
  }
  return plan;
}

function run(command, args, options = {}) {
  return spawnSync(command, args, { cwd: root, encoding: 'utf8', ...options });
}

function stagedFiles() {
  const result = run('git', ['diff', '--cached', '--name-only', '--diff-filter=ACM']);
  if (result.error || result.status !== 0) return null;
  return result.stdout.split('\n').filter(Boolean);
}

/**
 * Install the hook at an explicit path. Returns 'installed',
 * 'already-installed' or 'refused' (a foreign hook exists and
 * is left untouched).
 */
export function installHook(hookPath) {
  if (existsSync(hookPath)) {
    return readFileSync(hookPath, 'utf8') === hookContent()
      ? 'already-installed'
      : 'refused';
  }
  writeFileSync(hookPath, hookContent());
  chmodSync(hookPath, 0o755);
  return 'installed';
}

function install() {
  const gitDir = run('git', ['rev-parse', '--git-dir']);
  if (gitDir.error || gitDir.status !== 0) {
    console.error('pre-commit: not inside a git checkout');
    return 1;
  }
  const hookPath = join(root, gitDir.stdout.trim(), 'hooks/pre-commit');
  const outcome = installHook(hookPath);
  if (outcome === 'refused') {
    console.error(
      `pre-commit: ${hookPath} already exists and was not written by this script; ` +
      'refusing to overwrite it');
    return 1;
  }
  console.log(outcome === 'already-installed'
    ? 'pre-commit: hook already installed'
    : 'pre-commit: hook installed (.git/hooks/pre-commit)');
  return 0;
}

function main(argv) {
  if (argv.includes('--install')) return install();

  const files = stagedFiles();
  if (files === null) {
    console.error('pre-commit: could not list staged files (git diff --cached failed)');
    return 1;
  }
  if (files.length === 0) {
    console.log('pre-commit: nothing staged, nothing to check');
    return 0;
  }
  const plan = planChecks(files);
  const problems = [];

  for (const hit of plan.forbidden) {
    problems.push(`${hit.file}: ${hit.why}`);
  }
  for (const file of plan.json) {
    try {
      JSON.parse(readFileSync(join(root, file), 'utf8'));
    } catch (error) {
      problems.push(`${file}: JSON does not parse (${error.message})`);
    }
  }
  for (const file of plan.syntax) {
    const result = run(process.execPath, ['--check', join(root, file)]);
    if (result.error || result.status !== 0) {
      problems.push(`${file}: node --check failed`);
    }
  }
  for (const checker of plan.checkers) {
    const result = run(process.execPath, [join(root, 'scripts', checker)]);
    if (result.error || result.status !== 0) {
      problems.push(`scripts/${checker} failed on the staged change`);
      if (result.stderr) console.error(result.stderr.trim());
    }
  }
  const scan = run(process.execPath, [join(root, 'scripts/secret-scan.mjs')]);
  if (scan.error || scan.status !== 0) {
    problems.push('scripts/secret-scan.mjs failed; see its output above');
    if (scan.stdout) console.error(scan.stdout.trim());
    if (scan.stderr) console.error(scan.stderr.trim());
  }

  if (problems.length > 0) {
    for (const problem of problems) console.error(`pre-commit: ${problem}`);
    return 1;
  }
  console.log(
    `pre-commit: OK (${files.length} staged files, ` +
    `${plan.json.length} JSON, ${plan.syntax.length} syntax, ` +
    `${plan.checkers.length} scoped checkers, secret scan clean)`);
  return 0;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exit(main(process.argv.slice(2)));
}
