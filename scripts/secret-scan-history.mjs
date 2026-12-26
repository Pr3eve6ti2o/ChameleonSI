// secret-scan-history.mjs — A065: recurring full-history secret
// scan. The CI secret-scan job covers the working tree; this scans
// every added line in every reachable commit with the same
// patterns, known test vectors and exact-line allowlist, reporting
// commit and file only, never the matching text. It runs weekly
// (.github/workflows/secret-history.yml) and by hand before a
// release. Every run asserts it inspected more than zero commits
// and more than zero added lines (B80 non-vacuity), and the root
// test plants a canary secret in a scratch repository and requires
// this scanner to fail on it.
// Usage: node scripts/secret-scan-history.mjs [root]

import { execFileSync } from 'node:child_process';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  hasMnemonicRun,
  knownTestVectors,
  secretAllowlist,
  secretPatterns,
} from './secret-scan.mjs';

function allowlisted(file, patternIndex, trimmed) {
  return secretAllowlist.some((entry) => {
    if (entry.file !== file || entry.pattern !== patternIndex) return false;
    if (typeof entry.linePrefix === 'string') {
      return trimmed.startsWith(entry.linePrefix);
    }
    return entry.line === trimmed;
  });
}

export function lineHits(file, line) {
  const trimmed = line.trim();
  const scrubbed = knownTestVectors.reduce(
    (value, vector) => value.split(vector).join(''),
    line,
  );
  const patternHit = secretPatterns.some((pattern, patternIndex) => {
    if (allowlisted(file, patternIndex, trimmed)) return false;
    return pattern.test(patternIndex < 2 ? scrubbed : line);
  });
  const wordRunHit =
    hasMnemonicRun(line) && !allowlisted(file, 5, trimmed);
  return patternHit || wordRunHit;
}

import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';

// Historical hits already in the tree's history are recorded by
// commit and file in secret-history-baseline.json (locations only,
// never matching text). The scan fails on any hit beyond that
// baseline, so a new secret in a new commit is the failure.
export function loadBaseline() {
  const path = join(
    dirname(fileURLToPath(import.meta.url)),
    'secret-history-baseline.json',
  );
  if (!existsSync(path)) return new Map();
  const entries = JSON.parse(readFileSync(path, 'utf8'));
  return new Map(entries.map((entry) => [entry.location, entry.count]));
}

export function scanHistory(root) {
  const output = execFileSync(
    'git',
    [
      '-C', root, 'log', 'HEAD', '--no-color', '-U0',
      '--format=commit:%H', '-p', '--', '.',
      ':(exclude)apps/web/public/llms-full.txt',
    ],
    { encoding: 'utf8', maxBuffer: 512 * 1024 * 1024 },
  );
  let commit = '';
  let file = '';
  let commits = 0;
  let addedLines = 0;
  const hits = [];
  for (const line of output.split('\n')) {
    if (line.startsWith('commit:')) {
      commit = line.slice('commit:'.length, 'commit:'.length + 8);
      commits += 1;
    } else if (line.startsWith('diff --git ')) {
      const match = line.match(/ b\/(.*)$/);
      file = match ? match[1] : '';
    } else if (line.startsWith('+') && !line.startsWith('+++')) {
      addedLines += 1;
      if (file && lineHits(file, line.slice(1))) {
        hits.push(`${commit} ${file}`);
      }
    }
  }
  return { commits, addedLines, hits };
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const root = process.argv[2] ?? '.';
  const { commits, addedLines, hits } = scanHistory(root);
  const baseline = loadBaseline();
  const counts = new Map();
  for (const hit of hits) counts.set(hit, (counts.get(hit) ?? 0) + 1);
  const newHits = [...counts.entries()]
    .filter(([location, count]) => count > (baseline.get(location) ?? 0))
    .map(([location]) => location);
  console.log(
    `secret-scan-history: ${commits} commits, ${addedLines} added lines, ${hits.length} hits, ${newHits.length} beyond baseline`,
  );
  if (commits === 0 || addedLines === 0) {
    console.error('secret-scan-history: vacuous scan refused');
    process.exitCode = 1;
  } else if (newHits.length > 0) {
    for (const hit of newHits.slice(0, 50)) console.error(`  ${hit}`);
    if (newHits.length > 50) console.error(`  ... and ${newHits.length - 50} more`);
    process.exitCode = 1;
  }
}
