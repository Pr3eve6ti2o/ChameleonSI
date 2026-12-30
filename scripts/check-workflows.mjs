#!/usr/bin/env node
// check-workflows.mjs — GD-20 GitHub Actions workflow lint.
//
// The workflows already follow the repo's CI hygiene rules; this
// checker makes them gates instead of habits, so a future edit
// cannot silently drop them. Rules, checked line-wise over
// .github/workflows/*.yml (no YAML dependency):
//
// - every `uses:` action is pinned to a full 40-hex commit SHA
//   (local ./ actions exempt), so a moved tag cannot change CI;
// - a top-level `permissions:` block exists, never grants
//   write-all, and never grants a write scope — publishing uses
//   its own credentials, workflows read;
// - no `pull_request_target` trigger (the classic fork-PR
//   secret-exfiltration shape);
// - every job declares `runs-on` with a pinned image label
//   (never a floating *-latest) and a `timeout-minutes`, so a
//   hung job cannot burn the full platform limit;
// - no `curl ... | sh` pipe-to-shell installs, and no step
//   echoes a secret value.
//
// This is a hygiene lint, not a YAML parser: it checks the
// shapes above and nothing about general workflow validity,
// which GitHub itself validates on push.
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

const PINNED_USES = /^[^@\s]+@[0-9a-f]{40}$/;

/**
 * Lint one workflow file's text. Pure.
 * Returns a list of problem strings (empty = clean).
 */
export function lintWorkflow(name, text) {
  const problems = [];
  const lines = text.split('\n');

  for (const [index, line] of lines.entries()) {
    const uses = line.match(/^\s*(?:-\s+)?uses:\s*(\S+)/);
    if (uses && !uses[1].startsWith('./') && !PINNED_USES.test(uses[1])) {
      problems.push(`${name}:${index + 1} action "${uses[1]}" is not pinned to a 40-hex SHA`);
    }
    if (/curl[^|\n]*\|\s*(?:ba)?sh\b/.test(line)) {
      problems.push(`${name}:${index + 1} curl piped to a shell is not allowed`);
    }
    if (/\becho\b[^\n]*\$\{\{\s*secrets\./.test(line)) {
      problems.push(`${name}:${index + 1} a step echoes a secret value`);
    }
  }

  if (/^on:\s*.*pull_request_target/m.test(text) ||
      /^\s+pull_request_target:/m.test(text)) {
    problems.push(`${name}: pull_request_target trigger is not allowed`);
  }

  const permissions = text.match(/^permissions:\n((?: {2}.+\n?)+)/m);
  if (!permissions) {
    if (/^permissions:\s*write-all/m.test(text)) {
      problems.push(`${name}: permissions: write-all is not allowed`);
    } else {
      problems.push(`${name}: no top-level permissions block`);
    }
  } else if (/:\s*write\s*$/m.test(permissions[1])) {
    problems.push(`${name}: top-level permissions grant a write scope`);
  }

  const jobsStart = lines.findIndex((line) => line === 'jobs:');
  if (jobsStart === -1) {
    problems.push(`${name}: no jobs: block`);
    return problems;
  }
  let job = null;
  const jobBlocks = [];
  for (const line of lines.slice(jobsStart + 1)) {
    const jobKey = line.match(/^ {2}([A-Za-z0-9_-]+):\s*$/);
    if (jobKey) {
      job = { name: jobKey[1], lines: [] };
      jobBlocks.push(job);
    } else if (job) {
      job.lines.push(line);
    }
  }
  if (jobBlocks.length === 0) problems.push(`${name}: jobs: block is empty`);
  for (const block of jobBlocks) {
    const body = block.lines.join('\n');
    const runsOn = body.match(/^\s+runs-on:\s*(\S+)/m);
    if (!runsOn) {
      problems.push(`${name}: job "${block.name}" has no runs-on`);
    } else if (runsOn[1].endsWith('-latest')) {
      problems.push(
        `${name}: job "${block.name}" uses floating runs-on "${runsOn[1]}"; pin the image`);
    }
    if (!/^\s+timeout-minutes:\s*\d+/m.test(body)) {
      problems.push(`${name}: job "${block.name}" has no timeout-minutes`);
    }
  }
  return problems;
}

function main() {
  const dir = join(root, '.github/workflows');
  const files = readdirSync(dir).filter((file) => file.endsWith('.yml')).sort();
  const problems = [];
  for (const file of files) {
    problems.push(...lintWorkflow(file, readFileSync(join(dir, file), 'utf8')));
  }
  if (problems.length > 0) {
    for (const problem of problems) console.error(`check-workflows: ${problem}`);
    return 1;
  }
  console.log(
    `check-workflows: OK (${files.length} workflows: SHA-pinned actions, ` +
    'read-only permissions, pinned runners, job timeouts)');
  return 0;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exit(main());
}
