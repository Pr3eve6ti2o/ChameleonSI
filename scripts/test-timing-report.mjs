#!/usr/bin/env node
// test-timing-report.mjs — DEV-36 test-suite timing and
// flaky-test report.
//
// Reads one or more JUnit XML reports (Node's test runner writes
// them with `--test-reporter=junit
// --test-reporter-destination=<file>`; Vitest and Playwright have
// JUnit reporters too) and reports:
//
// - the slowest tests across the runs handed in, so a suite that
//   creeps slower names the test responsible;
// - failures in the most recent run;
// - flaky tests: the same test passing in one run and failing in
//   another. One run can never prove flakiness, so hand in
//   several reports from repeated runs of the same suite.
//
// Usage:
//   node scripts/test-timing-report.mjs [--slowest <n>]
//     [--fail-on-flaky] [--json] <junit.xml>...
//
// Exit 1 when the latest run has failures, or when flaky tests
// are found and --fail-on-flaky is set.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

function decodeXml(text) {
  return text
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&');
}

function attribute(tag, name) {
  const match = tag.match(new RegExp(`\\b${name}="([^"]*)"`));
  return match ? decodeXml(match[1]) : '';
}

/**
 * Parse one JUnit XML report into
 * [{ name, seconds, status }] where status is
 * pass | fail | skipped. Pure; a small regex parser, because the
 * report shape is fixed and no XML dependency is warranted.
 */
export function parseJUnit(xml) {
  const cases = [];
  const caseRe = /<testcase\b([^>]*?)(?:\/>|>([\s\S]*?)<\/testcase>)/g;
  for (const match of xml.matchAll(caseRe)) {
    const attrs = match[1];
    const body = match[2] ?? '';
    const classname = attribute(attrs, 'classname');
    const name = attribute(attrs, 'name');
    const status = /<(?:failure|error)\b/.test(body)
      ? 'fail'
      : /<skipped\b/.test(body)
        ? 'skipped'
        : 'pass';
    cases.push({
      name: classname ? `${classname} › ${name}` : name,
      seconds: Number(attribute(attrs, 'time')) || 0,
      status,
    });
  }
  return cases;
}

/**
 * Summarise several parsed runs (oldest first). Returns
 * { slowest, flaky, latestFailures, totals }. Pure.
 */
export function summariseRuns(runs, slowestCount = 10) {
  const byName = new Map();
  for (const run of runs) {
    for (const testCase of run) {
      const entry = byName.get(testCase.name) ?? {
        name: testCase.name,
        runs: 0,
        passes: 0,
        fails: 0,
        maxSeconds: 0,
        totalSeconds: 0,
      };
      entry.runs += 1;
      if (testCase.status === 'pass') entry.passes += 1;
      if (testCase.status === 'fail') entry.fails += 1;
      entry.maxSeconds = Math.max(entry.maxSeconds, testCase.seconds);
      entry.totalSeconds += testCase.seconds;
      byName.set(testCase.name, entry);
    }
  }
  const entries = [...byName.values()].map((entry) => ({
    ...entry,
    meanSeconds: entry.runs ? entry.totalSeconds / entry.runs : 0,
  }));
  const slowest = [...entries]
    .sort((a, b) => b.maxSeconds - a.maxSeconds)
    .slice(0, slowestCount);
  const flaky = entries.filter(
    (entry) => entry.passes > 0 && entry.fails > 0,
  );
  const latest = runs[runs.length - 1] ?? [];
  const latestFailures = latest
    .filter((testCase) => testCase.status === 'fail')
    .map((testCase) => testCase.name);
  return {
    slowest,
    flaky,
    latestFailures,
    totals: {
      runs: runs.length,
      tests: entries.length,
      latestSeconds: latest.reduce((sum, t) => sum + t.seconds, 0),
    },
  };
}

function main(argv) {
  const args = { slowest: 10, failOnFlaky: false, json: false, files: [] };
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--slowest') args.slowest = Number(argv[++i]);
    else if (argv[i] === '--fail-on-flaky') args.failOnFlaky = true;
    else if (argv[i] === '--json') args.json = true;
    else if (argv[i].startsWith('--')) {
      throw new Error(`unknown argument: ${argv[i]}`);
    } else args.files.push(argv[i]);
  }
  if (!args.files.length) {
    throw new Error('at least one JUnit XML file is required');
  }
  const runs = args.files.map((file) => parseJUnit(readFileSync(file, 'utf8')));
  const summary = summariseRuns(runs, args.slowest);
  if (args.json) {
    console.log(JSON.stringify(summary, null, 2));
  } else {
    console.log(
      `timing: ${summary.totals.runs} run(s), ${summary.totals.tests} tests, ` +
        `latest run ${summary.totals.latestSeconds.toFixed(2)}s of test time`,
    );
    console.log('slowest:');
    for (const entry of summary.slowest) {
      console.log(
        `  ${entry.maxSeconds.toFixed(3)}s max  ${entry.meanSeconds.toFixed(3)}s mean  ${entry.name}`,
      );
    }
    if (summary.flaky.length) {
      console.log('flaky (passed and failed across runs):');
      for (const entry of summary.flaky) {
        console.log(
          `  ${entry.passes} pass / ${entry.fails} fail  ${entry.name}`,
        );
      }
    } else {
      console.log('flaky: none observed');
    }
    if (summary.latestFailures.length) {
      console.log('failures in latest run:');
      for (const name of summary.latestFailures) console.log(`  ${name}`);
    }
  }
  if (
    summary.latestFailures.length ||
    (args.failOnFlaky && summary.flaky.length)
  ) {
    process.exitCode = 1;
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    main(process.argv.slice(2));
  } catch (error) {
    console.error(`test-timing-report: ${error.message}`);
    process.exitCode = 2;
  }
}
