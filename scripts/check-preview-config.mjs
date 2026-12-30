#!/usr/bin/env node
// check-preview-config.mjs — DEV-37 preview-only feature
// configuration validation.
//
// Build-time VITE_ variables decide what a published bundle can
// do: provider keys, buy-path identifiers, and flags that switch
// on unfinished or unverified paths. Before this check, a new
// variable could be read by the app without ever being documented
// in apps/web/.env.example or classified as preview-only, so a
// production build could enable a preview path by accident and
// nobody would see it in review. The classification lives in
// scripts/preview-config.json; this check binds it to the code
// and to .env.example in both directions, and refuses a tracked
// env file that sets a preview-only variable to a value.
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const KINDS = new Set(['key', 'flag', 'endpoint', 'identifier', 'test-only']);
const SCOPES = new Set(['production', 'preview-only', 'test-only']);
const VARIABLE = /VITE_[A-Z0-9_]+/g;

/** Every VITE_ name mentioned in a source text. */
export function referencedVariables(source) {
  return [...new Set(source.match(VARIABLE) ?? [])].sort();
}

/** Variables documented as assignments in an env example file. */
export function documentedVariables(envExample) {
  const names = new Set();
  for (const match of envExample.matchAll(/^(VITE_[A-Z0-9_]+)=/gm)) {
    names.add(match[1]);
  }
  return [...names].sort();
}

/**
 * Compare the classification against the referenced and
 * documented sets. `trackedEnvFiles` maps path -> content for env
 * files committed to the repo; a preview-only variable set to a
 * non-empty value there fails. Returns failure strings.
 */
export function checkPreviewConfig(
  classification,
  referenced,
  documented,
  trackedEnvFiles = {},
) {
  const failures = [];
  const variables = classification?.variables;
  if (typeof variables !== 'object' || variables === null) {
    return ['preview-config.json: variables must be an object'];
  }
  const classified = Object.keys(variables).sort();
  if (JSON.stringify(Object.keys(variables)) !== JSON.stringify(classified)) {
    failures.push('preview-config.json: variables must be sorted by name');
  }
  for (const [name, entry] of Object.entries(variables)) {
    if (!KINDS.has(entry?.kind)) {
      failures.push(`preview-config.json: ${name} has an unknown kind`);
    }
    if (!SCOPES.has(entry?.scope)) {
      failures.push(`preview-config.json: ${name} has an unknown scope`);
    }
    if (typeof entry?.default !== 'string' || entry.default.length < 10) {
      failures.push(
        `preview-config.json: ${name} must state its unset default`,
      );
    }
    if (entry?.kind === 'test-only' && entry?.scope !== 'test-only') {
      failures.push(
        `preview-config.json: ${name} is test-only in kind but not scope`,
      );
    }
  }
  for (const name of referenced) {
    if (!(name in variables)) {
      failures.push(
        `${name} is referenced by the web app but not classified in preview-config.json`,
      );
    }
  }
  for (const name of classified) {
    const entry = variables[name];
    if (entry.scope === 'test-only') {
      if (documented.includes(name)) {
        failures.push(
          `${name} is test-only but documented in .env.example as a real variable`,
        );
      }
      continue;
    }
    if (!referenced.includes(name)) {
      failures.push(
        `${name} is classified but no longer referenced; remove the stale entry`,
      );
    }
    if (!documented.includes(name)) {
      failures.push(
        `${name} is classified but not documented in apps/web/.env.example`,
      );
    }
  }
  for (const name of documented) {
    if (!(name in variables)) {
      failures.push(
        `${name} is documented in .env.example but not classified in preview-config.json`,
      );
    }
  }
  const previewOnly = classified.filter(
    (name) => variables[name].scope === 'preview-only',
  );
  for (const [path, content] of Object.entries(trackedEnvFiles)) {
    for (const name of previewOnly) {
      const set = new RegExp(`^${name}=\\S`, 'm');
      if (set.test(content)) {
        failures.push(
          `${path} sets preview-only ${name}; it must stay unset in a tracked env file`,
        );
      }
    }
  }
  return failures;
}

function collectSource(root, dir) {
  let text = '';
  for (const name of readdirSync(dir)) {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) {
      text += collectSource(root, path);
    } else if (/\.(ts|tsx|js|mjs|html)$/.test(name)) {
      text += readFileSync(path, 'utf8');
    }
  }
  return text;
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const classification = JSON.parse(
    readFileSync(join(root, 'scripts/preview-config.json'), 'utf8'),
  );
  const referenced = referencedVariables(
    collectSource(root, join(root, 'apps/web/src')),
  );
  const documented = documentedVariables(
    readFileSync(join(root, 'apps/web/.env.example'), 'utf8'),
  );
  const trackedEnvFiles = {};
  for (const candidate of ['.env.example', 'apps/web/.env.example']) {
    trackedEnvFiles[candidate] = readFileSync(join(root, candidate), 'utf8');
  }
  const failures = checkPreviewConfig(
    classification,
    referenced,
    documented,
    trackedEnvFiles,
  );
  if (failures.length > 0) {
    for (const failure of failures) console.error(failure);
    console.error(`check-preview-config: ${failures.length} failure(s)`);
    process.exit(1);
  }
  const previewOnly = Object.values(classification.variables).filter(
    (entry) => entry.scope === 'preview-only',
  ).length;
  console.log(
    `check-preview-config: ${referenced.length} referenced variables classified ` +
      `and documented, ${previewOnly} preview-only`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
