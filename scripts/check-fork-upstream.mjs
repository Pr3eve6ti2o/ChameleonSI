// check-fork-upstream.mjs — A-SC22: the vendored bigint-buffer
// fork (packages/bigint-buffer, version 1.1.6 of upstream 1.1.5)
// is invisible to advisory scanners that match the published
// package: a future upstream release — security fix or new
// advisory — would not surface here. This check records the fork
// provenance in the package manifest (bawaFork) and, online,
// fails when the npm registry's latest upstream version moves
// past the last reviewed one, so the fork is re-reviewed instead
// of silently ageing. It runs in the weekly security audit;
// --offline runs the manifest checks only.
// Usage: node scripts/check-fork-upstream.mjs [--offline]
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

export function compareVersions(a, b) {
  const pa = a.split('.').map((n) => Number.parseInt(n, 10) || 0);
  const pb = b.split('.').map((n) => Number.parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i += 1) {
    if ((pa[i] ?? 0) !== (pb[i] ?? 0)) return (pa[i] ?? 0) - (pb[i] ?? 0);
  }
  return 0;
}

export function validateForkManifest(pkg, patchNotes) {
  const failures = [];
  const fork = pkg.bawaFork;
  if (!fork) return ['packages/bigint-buffer/package.json has no bawaFork provenance'];
  for (const field of ['upstreamPackage', 'baseVersion', 'reviewedUpstreamVersion', 'advisory']) {
    if (!fork[field]) failures.push(`bawaFork.${field} is missing`);
  }
  if (fork.upstreamPackage && fork.upstreamPackage !== pkg.name) {
    failures.push(`bawaFork.upstreamPackage ${fork.upstreamPackage} != package name ${pkg.name}`);
  }
  if (fork.baseVersion && compareVersions(pkg.version, fork.baseVersion) <= 0) {
    failures.push(`fork version ${pkg.version} is not ahead of upstream base ${fork.baseVersion}`);
  }
  if (fork.advisory && !patchNotes.includes(fork.advisory)) {
    failures.push(`PATCH-NOTES.md does not record advisory ${fork.advisory}`);
  }
  return failures;
}

export async function checkForkUpstream({ pkg, patchNotes, fetchLatest }) {
  const failures = validateForkManifest(pkg, patchNotes);
  if (failures.length > 0 || !fetchLatest) return failures;
  const latest = await fetchLatest(pkg.bawaFork.upstreamPackage);
  if (compareVersions(latest, pkg.bawaFork.reviewedUpstreamVersion) > 0) {
    failures.push(
      `upstream ${pkg.bawaFork.upstreamPackage} latest is ${latest}, ` +
        `past the reviewed ${pkg.bawaFork.reviewedUpstreamVersion} — ` +
        're-review the fork (advisories and fixes) and update bawaFork.reviewedUpstreamVersion',
    );
  }
  return failures;
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const pkg = JSON.parse(
    readFileSync(join(root, 'packages/bigint-buffer/package.json'), 'utf8'),
  );
  const notesPath = join(root, 'packages/bigint-buffer/PATCH-NOTES.md');
  const patchNotes = existsSync(notesPath) ? readFileSync(notesPath, 'utf8') : '';
  const offline = process.argv.includes('--offline');
  const fetchLatest = offline
    ? null
    : async (name) => {
        const response = await fetch(`https://registry.npmjs.org/${name}/latest`, {
          signal: AbortSignal.timeout(15_000),
        });
        if (!response.ok) throw new Error(`registry answered ${response.status}`);
        return (await response.json()).version;
      };
  const failures = await checkForkUpstream({ pkg, patchNotes, fetchLatest });
  if (failures.length > 0) {
    for (const failure of failures) console.error(`fork-upstream: ${failure}`);
    process.exit(1);
  }
  console.log(
    `fork-upstream: OK (bigint-buffer fork ${pkg.version} of upstream ` +
      `${pkg.bawaFork.baseVersion}, reviewed to ${pkg.bawaFork.reviewedUpstreamVersion}` +
      `${offline ? ', offline' : ''})`,
  );
}
