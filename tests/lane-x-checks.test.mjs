// Lane X checks: GD-17 stricter TypeScript flags, GD-19 Python
// lint on PRs, DEV-22 coverage changed-file view, DEV-33
// changelog draft, DEV-36 timing/flaky report. Parsers are
// tested on representative artefacts plus mutation cases; the
// config gates are tested against the real tree so a silent
// removal is caught here.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

import {
  changedFileView,
  needsCoverage,
  parseCoverage,
  parseNodeCoverage,
} from '../scripts/coverage-report.mjs';
import {
  groupCommits,
  parseCommits,
  renderChangelog,
} from '../scripts/generate-changelog.mjs';
import { parseJUnit, summariseRuns } from '../scripts/test-timing-report.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (path) => readFileSync(join(root, path), 'utf8');

describe('GD-17 stricter TypeScript flags', () => {
  test('the clean-subset flags stay enabled in tsconfig.json', () => {
    const tsconfig = read('apps/web/tsconfig.json');
    for (const flag of [
      '"noFallthroughCasesInSwitch": true',
      '"noImplicitReturns": true',
      '"noUncheckedSideEffectImports": true',
      '"verbatimModuleSyntax": true',
      '"allowUnreachableCode": false',
      '"allowUnusedLabels": false',
    ]) {
      assert.ok(tsconfig.includes(flag), `missing ${flag}`);
    }
  });

  test('the e2e project still extends the same flags', () => {
    assert.ok(read('apps/web/tsconfig.e2e.json').includes('"extends": "./tsconfig.json"'));
  });
});

describe('GD-19 Python lint on PRs', () => {
  test('ruff.toml selects the defect baseline and excludes vendored code', () => {
    const config = read('ruff.toml');
    assert.ok(config.includes('select = ["E9", "F", "W", "I"]'));
    assert.ok(config.includes('"captcha"'));
    assert.ok(config.includes('"apps/android"'));
  });

  test('the PR python-tests job runs the lint hash-locked', () => {
    const ci = read('.github/workflows/ci.yml');
    assert.ok(ci.includes('Lint Python tools and tests (GD-19)'));
    assert.ok(ci.includes('ruff" check tools test'));
    assert.ok(ci.includes('--require-hashes -r requirements-audit.lock'));
  });
});

describe('DEV-22 coverage changed-file view', () => {
  const nodeTable = [
    'ℹ start of coverage report',
    'ℹ file               | line % | branch % | funcs % | uncovered lines',
    'ℹ scripts/foo.mjs    |  90.00 |    80.00 |   100.00 | 12-14',
    'ℹ all files          |  90.00 |    80.00 |   100.00 | ',
    'ℹ end of coverage report',
  ].join('\n');

  test('parses the Node coverage table, skipping header and totals', () => {
    const rows = parseNodeCoverage(nodeTable);
    assert.deepEqual(rows, [
      { file: 'scripts/foo.mjs', line: 90, branch: 80, funcs: 100 },
    ]);
  });

  test('parses Istanbul coverage-final.json', () => {
    const rows = parseCoverage(
      JSON.stringify({
        'scripts/bar.mjs': {
          s: { 0: 1, 1: 0 },
          b: { 0: [1, 0] },
          f: { 0: 2 },
        },
      }),
    );
    assert.deepEqual(rows, [
      { file: 'scripts/bar.mjs', line: 50, branch: 50, funcs: 100 },
    ]);
  });

  test('changed source missing from coverage is named; tests are exempt', () => {
    const rows = parseNodeCoverage(nodeTable);
    const view = changedFileView(
      rows,
      ['scripts/foo.mjs', 'scripts/new.mjs', 'tests/foo.test.mjs', 'README.md'],
      0,
    );
    assert.deepEqual(view.covered.map((row) => row.file), ['scripts/foo.mjs']);
    assert.deepEqual(view.missing, ['scripts/new.mjs']);
    assert.equal(needsCoverage('apps/web/src/wallet/send.ts'), true);
    assert.equal(needsCoverage('apps/web/src/wallet/send.test.ts'), false);
  });

  test('a changed file below the minimum is reported separately', () => {
    const view = changedFileView(parseNodeCoverage(nodeTable), ['scripts/foo.mjs'], 95);
    assert.deepEqual(view.below.map((row) => row.file), ['scripts/foo.mjs']);
    assert.deepEqual(view.covered, []);
  });
});

describe('DEV-36 timing and flaky report', () => {
  const run = (status, seconds) => `<?xml version="1.0"?>
<testsuites><testsuite name="s">
<testcase classname="suite" name="fast" time="0.100"/>
<testcase classname="suite" name="slow &amp; steady" time="${seconds}"/>
<testcase classname="suite" name="sometimes" time="0.200">${status === 'fail' ? '<failure message="x"/>' : ''}</testcase>
<testcase classname="suite" name="skipped one" time="0"><skipped/></testcase>
</testsuite></testsuites>`;

  test('parses JUnit cases with status and decoded names', () => {
    const cases = parseJUnit(run('pass', '2.500'));
    assert.equal(cases.length, 4);
    assert.equal(cases[1].name, 'suite › slow & steady');
    assert.equal(cases[1].seconds, 2.5);
    assert.equal(cases[3].status, 'skipped');
  });

  test('slowest first, flaky across runs, latest failures named', () => {
    const summary = summariseRuns([
      parseJUnit(run('pass', '2.500')),
      parseJUnit(run('fail', '3.500')),
    ]);
    assert.equal(summary.slowest[0].name, 'suite › slow & steady');
    assert.equal(summary.slowest[0].maxSeconds, 3.5);
    assert.deepEqual(summary.flaky.map((entry) => entry.name), [
      'suite › sometimes',
    ]);
    assert.deepEqual(summary.latestFailures, ['suite › sometimes']);
    assert.equal(summary.totals.runs, 2);
  });

  test('a single clean run reports no flaky tests', () => {
    const summary = summariseRuns([parseJUnit(run('pass', '1.000'))]);
    assert.deepEqual(summary.flaky, []);
    assert.deepEqual(summary.latestFailures, []);
  });
});

describe('DEV-33 changelog draft', () => {
  const log = [
    'abc1234\tfeat(web): add a thing',
    'def5678\tfix: repair a thing',
    '999aaaa\tchore(web): regenerate activity timeline',
    '111bbbb\tAn unprefixed subject',
    '222cccc\tdocs(findings): record a lane',
  ].join('\n');

  test('bookkeeping commits are excluded, nothing else dropped', () => {
    const commits = parseCommits(log);
    assert.equal(commits.length, 4);
    const groups = groupCommits(commits);
    assert.deepEqual(
      groups.map((group) => group.title),
      ['Added', 'Fixed', 'Documentation', 'Other'],
    );
    assert.equal(groups[0].entries[0].text, 'web: add a thing');
    assert.equal(groups[3].entries[0].text, 'An unprefixed subject');
  });

  test('the draft names its range and the hand-finishing step', () => {
    const text = renderChangelog(groupCommits(parseCommits(log)), {
      from: 'v0',
      to: 'HEAD',
      date: '2026-12-30',
    });
    assert.ok(text.includes('## [Unreleased] — draft 2026-12-30'));
    assert.ok(text.includes('`v0..HEAD`'));
    assert.ok(text.includes('Finish by hand'));
    assert.ok(text.includes('- web: add a thing (`abc1234`)'));
  });

  test('an empty range renders an explicit empty draft', () => {
    const text = renderChangelog([], { from: 'a', to: 'b' });
    assert.ok(text.includes('No commits in range.'));
  });
});
