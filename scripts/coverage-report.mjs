#!/usr/bin/env node
// coverage-report.mjs — DEV-22 test coverage report with a
// changed-file view.
//
// Reads a coverage artefact and reports, for the files changed
// against a base ref, whether each changed source file appears in
// the coverage data and at what line percentage. Two input shapes
// are accepted, because the repo has two test runners:
//
// - Node's built-in coverage table (`node --experimental-test-
//   coverage --test tests/*.test.mjs`), which covers the root
//   suite and the scripts it exercises;
// - Istanbul `coverage-final.json`, the shape Vitest writes when
//   a coverage provider is configured for apps/web.
//
// No coverage provider dependency is added by this lane: the web
// leg reports whatever Istanbul file it is handed, and producing
// that file stays a provider choice (recorded in docs/TESTING.md).
// The changed-file view is the point: a whole-repo percentage
// hides an untested new file, this report names it.
//
// Usage:
//   node scripts/coverage-report.mjs --coverage <file>
//     [--base <ref>] [--min-line <pct>] [--json]
//
// Exit 1 when a changed source file is missing from the coverage
// data or below --min-line (default: no minimum, missing still
// fails). Test files themselves are not required to be covered.
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

const SOURCE_RE = /\.(?:mjs|cjs|js|ts|tsx)$/;
const TEST_RE = /(?:\.test\.|\.spec\.|test-setup\.|^tests\/|^test\/|__tests__)/;

/** True for a changed path that should carry coverage. Pure. */
export function needsCoverage(path) {
  return SOURCE_RE.test(path) && !TEST_RE.test(path);
}

/**
 * Parse Node's built-in coverage table text into
 * [{ file, line, branch, funcs }]. Pure.
 */
export function parseNodeCoverage(text) {
  const rows = [];
  for (const raw of text.split('\n')) {
    const line = raw.replace(/^[^A-Za-z0-9_./-]+/, '').trim();
    const match = line.match(
      /^(\S+)\s*\|\s*([\d.]+)\s*\|\s*([\d.]+)\s*\|\s*([\d.]+)\s*\|/,
    );
    if (!match || match[1] === 'file' || match[1] === 'all') continue;
    rows.push({
      file: match[1],
      line: Number(match[2]),
      branch: Number(match[3]),
      funcs: Number(match[4]),
    });
  }
  return rows;
}

/**
 * Parse an Istanbul coverage-final.json object into the same row
 * shape. Line percentage is approximated from statement counts,
 * which is what Istanbul records per file. Pure.
 */
export function parseIstanbulCoverage(data, baseDir = root) {
  const rows = [];
  for (const [path, entry] of Object.entries(data)) {
    const statements = Object.values(entry.s ?? {});
    const total = statements.length;
    const covered = statements.filter((count) => count > 0).length;
    const branches = Object.values(entry.b ?? {}).flat();
    const branchCovered = branches.filter((count) => count > 0).length;
    const funcs = Object.values(entry.f ?? {});
    const funcCovered = funcs.filter((count) => count > 0).length;
    const pct = (hit, all) => (all === 0 ? 100 : (hit / all) * 100);
    rows.push({
      file: path.startsWith(baseDir)
        ? path.slice(baseDir.length + 1)
        : path,
      line: pct(covered, total),
      branch: pct(branchCovered, branches.length),
      funcs: pct(funcCovered, funcs.length),
    });
  }
  return rows;
}

/** Detect the artefact shape and parse it. Pure. */
export function parseCoverage(text) {
  const trimmed = text.trimStart();
  if (trimmed.startsWith('{')) return parseIstanbulCoverage(JSON.parse(text));
  return parseNodeCoverage(text);
}

/**
 * Join coverage rows with the changed-file list. Returns
 * { covered: [...rows], missing: [...paths], below: [...rows] }.
 * Pure.
 */
export function changedFileView(rows, changed, minLine = 0) {
  const byFile = new Map(rows.map((row) => [row.file, row]));
  const covered = [];
  const missing = [];
  const below = [];
  for (const path of changed.filter(needsCoverage)) {
    const row = byFile.get(path);
    if (!row) {
      missing.push(path);
    } else if (row.line < minLine) {
      below.push(row);
    } else {
      covered.push(row);
    }
  }
  return { covered, missing, below };
}

function changedFiles(base) {
  const out = execFileSync(
    'git',
    ['diff', '--name-only', `${base}...HEAD`],
    { cwd: root, encoding: 'utf8' },
  );
  return out.split('\n').filter(Boolean);
}

function main(argv) {
  const args = { base: 'HEAD~1', minLine: 0, json: false, coverage: null };
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--coverage') args.coverage = argv[++i];
    else if (argv[i] === '--base') args.base = argv[++i];
    else if (argv[i] === '--min-line') args.minLine = Number(argv[++i]);
    else if (argv[i] === '--json') args.json = true;
    else throw new Error(`unknown argument: ${argv[i]}`);
  }
  if (!args.coverage) {
    throw new Error('--coverage <file> is required');
  }
  const rows = parseCoverage(readFileSync(args.coverage, 'utf8'));
  const view = changedFileView(rows, changedFiles(args.base), args.minLine);
  if (args.json) {
    console.log(JSON.stringify(view, null, 2));
  } else {
    console.log(`coverage: ${rows.length} files in artefact, base ${args.base}`);
    for (const row of view.covered) {
      console.log(`  ${row.file}  line ${row.line.toFixed(2)}%`);
    }
    for (const row of view.below) {
      console.log(
        `  BELOW ${row.file}  line ${row.line.toFixed(2)}% < ${args.minLine}%`,
      );
    }
    for (const path of view.missing) {
      console.log(`  MISSING ${path}  not in coverage data`);
    }
    if (!view.covered.length && !view.below.length && !view.missing.length) {
      console.log('  no changed source files need coverage');
    }
  }
  if (view.missing.length || view.below.length) process.exitCode = 1;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    main(process.argv.slice(2));
  } catch (error) {
    console.error(`coverage-report: ${error.message}`);
    process.exitCode = 2;
  }
}
