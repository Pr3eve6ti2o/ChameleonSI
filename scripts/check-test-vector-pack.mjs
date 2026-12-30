#!/usr/bin/env node
// check-test-vector-pack.mjs — F129 test-vector pack guard.
//
// Derivation and parser vectors are the ground truth the wallet
// is checked against; a quiet edit to an expected address would
// turn a failing derivation green. The pack manifest
// (scripts/test-vector-pack.json) pins every vector file by
// SHA-256 and names where CI runs it. This check fails when a
// pinned file's content no longer matches its hash, when an
// entry is malformed, or when the CI workflow no longer contains
// the job the entry claims — so updating a vector is a deliberate,
// reviewed manifest change in the same commit.
import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

/** SHA-256 hex digest of a buffer or string. */
export function sha256(content) {
  return createHash('sha256').update(content).digest('hex');
}

/**
 * Compare the pack manifest against file contents.
 * `readFile(path)` returns the file content or null when absent.
 * `ciWorkflow` is the CI workflow text the runsIn claims are
 * checked against. Returns failure strings; empty is a pass.
 */
export function checkTestVectorPack(pack, readFile, ciWorkflow) {
  const failures = [];
  const vectors = pack?.vectors;
  if (!Array.isArray(vectors) || vectors.length === 0) {
    return ['test-vector-pack.json: vectors must be a non-empty array'];
  }
  const ids = vectors.map((entry) => entry?.id);
  if (JSON.stringify(ids) !== JSON.stringify([...ids].sort())) {
    failures.push('test-vector-pack.json: vector ids must be sorted');
  }
  if (new Set(ids).size !== ids.length) {
    failures.push('test-vector-pack.json: vector ids must be unique');
  }
  const paths = vectors.map((entry) => entry?.path);
  if (new Set(paths).size !== paths.length) {
    failures.push('test-vector-pack.json: vector paths must be unique');
  }
  for (const entry of vectors) {
    const label = `test-vector-pack.json: ${entry?.id ?? '(missing id)'}`;
    if (!/^[0-9a-f]{64}$/.test(entry?.sha256 ?? '')) {
      failures.push(`${label}: sha256 must be a 64-character hex digest`);
      continue;
    }
    const content = readFile(entry.path);
    if (content === null || content === undefined) {
      failures.push(`${label}: pinned file ${entry.path} does not exist`);
      continue;
    }
    if (sha256(content) !== entry.sha256) {
      failures.push(
        `${label}: ${entry.path} changed without a manifest update; ` +
          'read the vector diff, then re-pin the hash in the same change',
      );
    }
    for (const field of ['source', 'runsIn']) {
      if (typeof entry[field] !== 'string' || entry[field].length < 10) {
        failures.push(`${label}: ${field} must be stated in plain words`);
      }
    }
    const job = /\((?:CI )?([a-z-]+) job\)/.exec(entry.runsIn ?? '')?.[1];
    if (job && !ciWorkflow.includes(`\n  ${job}:`)) {
      failures.push(
        `${label}: runsIn claims the CI ${job} job, which ci.yml does not define`,
      );
    }
  }
  return failures;
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const pack = JSON.parse(
    readFileSync(join(root, 'scripts/test-vector-pack.json'), 'utf8'),
  );
  const ciWorkflow = readFileSync(
    join(root, '.github/workflows/ci.yml'),
    'utf8',
  );
  const failures = checkTestVectorPack(
    pack,
    (path) =>
      existsSync(join(root, path)) ? readFileSync(join(root, path)) : null,
    ciWorkflow,
  );
  if (failures.length > 0) {
    for (const failure of failures) console.error(failure);
    console.error(`check-test-vector-pack: ${failures.length} failure(s)`);
    process.exit(1);
  }
  console.log(
    `check-test-vector-pack: ${pack.vectors.length} vector files pinned by hash`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
