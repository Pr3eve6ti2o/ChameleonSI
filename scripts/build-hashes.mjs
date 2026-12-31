// build-hashes.mjs — F134: a deterministic SHA-256 manifest of a
// built directory (default apps/web/dist), so a builder who
// rebuilds from the same source can compare file by file instead
// of trusting one bundle name. The manifest is a pure function of
// the files: sorted relative paths, sizes and hashes, no
// timestamps — two builds of the same tree produce the same
// manifest byte for byte. Publish it beside the commit hash, the
// lockfile hashes and the SBOM (docs/SUPPLY-CHAIN.md).
// Usage:
//   node scripts/build-hashes.mjs [--dir apps/web/dist] [--out hashes.json]
//   node scripts/build-hashes.mjs --verify hashes.json [--dir apps/web/dist]
import { createHash } from 'node:crypto';
import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

export function hashDirectory(dir) {
  const files = [];
  const walk = (current) => {
    for (const entry of readdirSync(current, { withFileTypes: true })) {
      const path = join(current, entry.name);
      if (entry.isDirectory()) walk(path);
      else if (entry.isFile()) files.push(path);
    }
  };
  walk(dir);
  return files
    .map((path) => {
      const bytes = readFileSync(path);
      return {
        path: relative(dir, path).split('\\').join('/'),
        size: bytes.length,
        sha256: createHash('sha256').update(bytes).digest('hex'),
      };
    })
    .sort((a, b) => a.path.localeCompare(b.path));
}

export function renderManifest(dir) {
  const files = hashDirectory(dir);
  return {
    format: 'chameleonkit-build-hashes/1',
    fileCount: files.length,
    totalBytes: files.reduce((sum, file) => sum + file.size, 0),
    files,
  };
}

function argValue(flag) {
  const index = process.argv.indexOf(flag);
  return index >= 0 ? process.argv[index + 1] : undefined;
}

function main() {
  const dir = resolve(root, argValue('--dir') ?? 'apps/web/dist');
  if (!existsSync(dir) || !statSync(dir).isDirectory()) {
    console.error(`build-hashes: no such directory: ${relative(root, dir)} (build first)`);
    process.exit(1);
  }
  const verifyPath = argValue('--verify');
  const manifest = renderManifest(dir);
  if (verifyPath) {
    const expected = JSON.parse(readFileSync(resolve(root, verifyPath), 'utf8'));
    const byPath = new Map(manifest.files.map((f) => [f.path, f]));
    const problems = [];
    for (const file of expected.files ?? []) {
      const actual = byPath.get(file.path);
      if (!actual) problems.push(`missing: ${file.path}`);
      else if (actual.sha256 !== file.sha256 || actual.size !== file.size) {
        problems.push(`differs: ${file.path}`);
      }
      byPath.delete(file.path);
    }
    for (const path of byPath.keys()) problems.push(`extra: ${path}`);
    if (problems.length) {
      for (const problem of problems) console.error(problem);
      console.error(`build-hashes: FAIL (${problems.length} differences)`);
      process.exit(1);
    }
    console.log(
      `build-hashes: OK (${manifest.fileCount} files, ${manifest.totalBytes} bytes match ${verifyPath})`,
    );
    return;
  }
  const text = JSON.stringify(manifest, null, 2) + '\n';
  const out = argValue('--out');
  if (out) {
    writeFileSync(resolve(root, out), text);
    console.log(`build-hashes: wrote ${out} (${manifest.fileCount} files)`);
  } else {
    process.stdout.write(text);
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();
