// report-unused.mjs — DEV-21: unused-dependency and dead-code
// report for the root and web packages. A direct dependency with no
// import, config or script reference, and a web source file nothing
// imports, are reported as candidates — never auto-removed: some
// packages are used implicitly (type packages, test environments,
// CSS entry points), so accepted candidates are recorded with a
// reason in scripts/unused-baseline.json. --check (docs-checks CI)
// fails on a candidate the baseline does not record, or a baseline
// entry that is no longer a candidate, so the report cannot rot.
// Usage: node scripts/report-unused.mjs [--check] [--json]
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { dirname, extname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const BASELINE = 'scripts/unused-baseline.json';
const SKIP_DIRS = new Set(['node_modules', 'dist', '.git', 'generated']);

function walk(dir, extensions) {
  const out = [];
  if (!existsSync(dir)) return out;
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.isDirectory()) {
      if (!SKIP_DIRS.has(entry.name)) out.push(...walk(join(dir, entry.name), extensions));
    } else if (extensions.has(extname(entry.name))) {
      out.push(join(dir, entry.name));
    }
  }
  return out;
}

const SPECIFIER =
  /(?:from\s+|import\s*\(|require\s*\(|import\s+|@import\s+)['"]([^'"]+)['"]/g;

export function packageNameOf(specifier) {
  if (specifier.startsWith('.') || specifier.startsWith('/')) return null;
  const parts = specifier.split('/');
  return specifier.startsWith('@') ? parts.slice(0, 2).join('/') : parts[0];
}

function collectReport() {
  const packages = [
    { manifest: 'package.json', scan: ['scripts', 'tests', 'eslint.config.mjs'] },
    {
      manifest: 'apps/web/package.json',
      scan: ['apps/web/src', 'apps/web/scripts', 'apps/web/e2e', 'apps/web/index.html',
        'apps/web/vite.config.ts', 'apps/web/vitest.config.ts',
        'apps/web/eslint.config.mjs', 'apps/web/playwright.config.ts'],
    },
  ];
  const unusedDependencies = [];
  for (const { manifest, scan } of packages) {
    const pkg = JSON.parse(readFileSync(join(root, manifest), 'utf8'));
    const declared = {
      ...pkg.dependencies,
      ...pkg.devDependencies,
    };
    const used = new Set();
    let configText = JSON.stringify(pkg.scripts ?? {});
    for (const target of scan) {
      const files = existsSync(join(root, target)) && extname(target)
        ? [join(root, target)]
        : walk(join(root, target), new Set(['.ts', '.tsx', '.js', '.mjs', '.css', '.html']));
      for (const file of files) {
        const text = readFileSync(file, 'utf8');
        configText += text;
        for (const match of text.matchAll(SPECIFIER)) {
          const name = packageNameOf(match[1]);
          if (name) used.add(name);
        }
      }
    }
    for (const name of Object.keys(declared).sort()) {
      // A name in config/script text (a vitest environment, a CSS
      // entry, a CLI binary) is a use the specifier scan cannot see.
      if (!used.has(name) && !configText.includes(name)) {
        unusedDependencies.push(`${manifest}: ${name}`);
      }
    }
  }

  // Dead code: web source files no other file imports. Entry points
  // and declaration files are roots, tests are importers but never
  // candidates.
  const srcDir = join(root, 'apps/web/src');
  const files = walk(srcDir, new Set(['.ts', '.tsx']));
  const imported = new Set();
  for (const file of files) {
    const text = readFileSync(file, 'utf8');
    for (const match of text.matchAll(SPECIFIER)) {
      const specifier = match[1];
      if (!specifier.startsWith('.')) continue;
      const base = resolve(dirname(file), specifier);
      for (const candidate of [
        base, `${base}.ts`, `${base}.tsx`, `${base}.js`,
        join(base, 'index.ts'), join(base, 'index.tsx'),
      ]) {
        imported.add(candidate);
      }
    }
  }
  const deadFiles = files
    .filter((file) => !/\.test\.(ts|tsx)$/.test(file))
    .filter((file) => !file.endsWith('.d.ts'))
    .filter((file) => relative(srcDir, file) !== 'main.tsx')
    // Vitest setup file (vitest.config.ts setupFiles) and the
    // type-only test files tsc checks are roots, not dead code.
    .filter((file) => relative(srcDir, file) !== 'test-setup.ts')
    .filter((file) => !file.includes('__typetests__/'))
    .filter((file) => !imported.has(file))
    .map((file) => relative(root, file))
    .sort();
  return { unusedDependencies, deadFiles };
}

function main() {
  const report = collectReport();
  if (process.argv.includes('--json')) {
    console.log(JSON.stringify(report, null, 2));
    return;
  }
  const baseline = JSON.parse(readFileSync(join(root, BASELINE), 'utf8'));
  const recorded = new Set([
    ...Object.keys(baseline.unusedDependencies ?? {}),
    ...Object.keys(baseline.deadFiles ?? {}),
  ]);
  const candidates = [...report.unusedDependencies, ...report.deadFiles];
  for (const candidate of candidates) {
    console.log(`${recorded.has(candidate) ? 'recorded' : 'NEW'}: ${candidate}`);
  }
  console.log(
    `unused report: ${report.unusedDependencies.length} dependency candidates, ` +
      `${report.deadFiles.length} dead-file candidates, ${recorded.size} recorded`,
  );
  if (process.argv.includes('--check')) {
    const fresh = candidates.filter((c) => !recorded.has(c));
    const stale = [...recorded].filter((c) => !candidates.includes(c));
    if (fresh.length || stale.length) {
      for (const c of fresh) console.error(`unrecorded candidate: ${c}`);
      for (const c of stale) console.error(`stale baseline entry: ${c}`);
      console.error(`record or remove them in ${BASELINE} with a reason`);
      process.exit(1);
    }
    console.log('unused report: OK (baseline current)');
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();
