// check-ci-tool-installs.mjs — A-SC11: every tool CI installs
// must come from a hash-locked or checksum-verified source, so a
// compromised or re-published package cannot slip into a workflow
// by name alone. Rules over .github/workflows/*.yml:
//   - `pip install` only with `--require-hashes -r <file>.lock`;
//   - no `npx --yes` / `npm exec` package downloads (install the
//     tool as a lockfile dependency and run the local binary);
//   - a `curl` download in a step must be verified with
//     `sha256sum -c` in the same step (Vale is the example);
//   - `go install` only at an exact `@vX.Y.Z` version (the Go
//     module checksum database verifies the download);
//   - every `uses:` action pinned to a full 40-hex commit SHA.
// Usage: node scripts/check-ci-tool-installs.mjs [root]
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export function checkWorkflowText(name, text) {
  const failures = [];
  const lines = text.split('\n');
  // Split into steps so the curl rule is scoped to one step.
  const steps = text.split(/\n(?=\s*- name:)/);
  for (const step of steps) {
    if (/\bcurl\b[^\n]*\s-o\s/.test(step) && !step.includes('sha256sum -c')) {
      failures.push(
        `${name}: curl download without sha256sum -c verification in the same step`,
      );
    }
  }
  lines.forEach((line, index) => {
    if (line.trimStart().startsWith('#')) return;
    const where = `${name}:${index + 1}`;
    if (/\bpip install\b/.test(line)) {
      if (!line.includes('--require-hashes') || !/-r\s+\S+\.lock\b/.test(line)) {
        failures.push(
          `${where}: pip install is not hash-locked (--require-hashes -r <file>.lock required)`,
        );
      }
    }
    if (/\bnpx\s+--yes\b/.test(line) || /\bnpm exec\b/.test(line)) {
      failures.push(
        `${where}: npx --yes / npm exec downloads an unlocked package; use a lockfile dependency`,
      );
    }
    const goInstall = line.match(/\bgo install\s+(\S+)/);
    if (goInstall && !/@v\d+\.\d+\.\d+$/.test(goInstall[1])) {
      failures.push(
        `${where}: go install is not pinned to an exact @vX.Y.Z version`,
      );
    }
    const uses = line.match(/^\s*(?:-\s*)?uses:\s*(\S+)/);
    if (uses && !/@[0-9a-f]{40}$/.test(uses[1])) {
      failures.push(
        `${where}: action ${uses[1]} is not pinned to a full commit SHA`,
      );
    }
  });
  return failures;
}

export function checkCiToolInstalls(root) {
  const dir = join(root, '.github', 'workflows');
  const failures = [];
  let files = 0;
  for (const entry of readdirSync(dir).sort()) {
    if (!entry.endsWith('.yml') && !entry.endsWith('.yaml')) continue;
    files += 1;
    failures.push(
      ...checkWorkflowText(entry, readFileSync(join(dir, entry), 'utf8')),
    );
  }
  return { files, failures };
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const root =
    process.argv[2] ?? join(dirname(fileURLToPath(import.meta.url)), '..');
  const { files, failures } = checkCiToolInstalls(root);
  if (files === 0) {
    console.error('check-ci-tool-installs: no workflow files found');
    process.exit(1);
  }
  if (failures.length > 0) {
    for (const failure of failures) console.error(`  ${failure}`);
    console.error(
      `check-ci-tool-installs: ${failures.length} failure(s) in ${files} workflows`,
    );
    process.exit(1);
  }
  console.log(
    `check-ci-tool-installs: OK (${files} workflows, all tool installs hash-locked or checksum-verified)`,
  );
}
