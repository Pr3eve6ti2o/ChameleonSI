// check-docs-drift.mjs — DEV-35: docs/code drift guards beyond
// link checking. Three inventories must stay in step with the
// tree, or the docs quietly stop describing the repo:
//   1. every scripts/*.mjs|js entry point is named in
//      scripts/README.md;
//   2. every .github/workflows/*.yml is named in the docs
//      (docs/*.md or README.md);
//   3. every `npm run <script>` named in the current docs exists
//      in the root or apps/web package.json.
// Historical records (DECISIONS, CREATE-THIS-SPEC, archive) are
// out of scope for rule 3, as with tools/check-doc-paths.py.
// Usage: node scripts/check-docs-drift.mjs
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const HISTORICAL = new Set(['DECISIONS.md', 'CREATE-THIS-SPEC.md', 'CHANGELOG.md']);

export function undocumentedScripts(scriptFiles, scriptsReadme) {
  return scriptFiles.filter(
    (name) => !name.includes('.test.') && !scriptsReadme.includes(name),
  );
}

export function undocumentedWorkflows(workflowFiles, docsText) {
  return workflowFiles.filter((name) => !docsText.includes(name));
}

export function missingNpmScripts(docTexts, knownScripts) {
  const missing = new Map();
  for (const [file, text] of Object.entries(docTexts)) {
    for (const match of text.matchAll(/npm run ([a-zA-Z0-9:_-]+)/g)) {
      if (!knownScripts.has(match[1]) && !missing.has(match[1])) {
        missing.set(match[1], file);
      }
    }
  }
  return [...missing.entries()].map(([script, file]) => `${script} (in ${file})`);
}

export function checkDocsDrift(baseRoot = root) {
  const failures = [];
  const scriptFiles = readdirSync(join(baseRoot, 'scripts')).filter((name) =>
    /\.(mjs|js)$/.test(name),
  );
  const scriptsReadme = readFileSync(join(baseRoot, 'scripts/README.md'), 'utf8');
  for (const name of undocumentedScripts(scriptFiles, scriptsReadme)) {
    failures.push(`scripts/${name} is not named in scripts/README.md`);
  }
  const docNames = readdirSync(join(baseRoot, 'docs')).filter((name) =>
    name.endsWith('.md'),
  );
  const docsText = [
    readFileSync(join(baseRoot, 'README.md'), 'utf8'),
    ...docNames.map((name) => readFileSync(join(baseRoot, 'docs', name), 'utf8')),
  ].join('\n');
  const workflowFiles = readdirSync(join(baseRoot, '.github/workflows')).filter(
    (name) => name.endsWith('.yml'),
  );
  for (const name of undocumentedWorkflows(workflowFiles, docsText)) {
    failures.push(`.github/workflows/${name} is not named in the docs`);
  }
  const knownScripts = new Set([
    ...Object.keys(JSON.parse(readFileSync(join(baseRoot, 'package.json'), 'utf8')).scripts ?? {}),
    ...Object.keys(
      JSON.parse(readFileSync(join(baseRoot, 'apps/web/package.json'), 'utf8')).scripts ?? {},
    ),
  ]);
  const currentDocs = {
    'README.md': readFileSync(join(baseRoot, 'README.md'), 'utf8'),
    'WALLET_BUILDER.md': readFileSync(join(baseRoot, 'WALLET_BUILDER.md'), 'utf8'),
    'AGENTS.md': readFileSync(join(baseRoot, 'AGENTS.md'), 'utf8'),
  };
  for (const name of docNames) {
    if (!HISTORICAL.has(name)) {
      currentDocs[`docs/${name}`] = readFileSync(join(baseRoot, 'docs', name), 'utf8');
    }
  }
  for (const entry of missingNpmScripts(currentDocs, knownScripts)) {
    failures.push(`npm run ${entry} does not exist in root or apps/web package.json`);
  }
  return failures;
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const failures = checkDocsDrift();
  if (failures.length > 0) {
    for (const failure of failures) console.error(`docs-drift: ${failure}`);
    process.exit(1);
  }
  console.log('docs-drift: OK (scripts, workflows and npm-run references documented)');
}
