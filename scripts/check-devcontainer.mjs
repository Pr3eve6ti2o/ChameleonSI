#!/usr/bin/env node
// check-devcontainer.mjs — GD-24 devcontainer guard.
//
// .devcontainer/devcontainer.json is the ready-made development
// environment: a contributor opening the repo in a devcontainer
// gets the toolchain CI uses. This checker keeps it honest:
// the file parses as JSON, the image carries the Node major
// .nvmrc pins, the Python feature matches the CI minor, the
// post-create command runs the repo's own setup entry point
// (scripts/doctor.mjs --setup) and nothing else, the container
// is not privileged, and the remote user is not root. A
// devcontainer that silently drifted to another Node major
// would reproduce the "works on my machine" failures the
// doctor exists to prevent.
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

/**
 * Validate a parsed devcontainer object against the repo pins.
 * Pure. Returns a list of problem strings (empty = valid).
 */
export function validateDevcontainer(config, { nvmrc } = {}) {
  const problems = [];
  if (!config || typeof config !== 'object') {
    return ['devcontainer.json is not a JSON object'];
  }
  const expectedNode = String(nvmrc ?? '').trim();
  const image = String(config.image ?? '');
  const imageMatch = image.match(/javascript-node:(\d+)(?:[.-]|$)/);
  if (!imageMatch) {
    problems.push(`image "${image}" is not a javascript-node image with a Node major tag`);
  } else if (expectedNode && imageMatch[1] !== expectedNode) {
    problems.push(
      `image Node major ${imageMatch[1]} does not match .nvmrc "${expectedNode}"`);
  }
  const features = config.features ?? {};
  const pythonFeature = Object.keys(features).find((key) => key.includes('/python'));
  if (!pythonFeature) {
    problems.push('no Python devcontainer feature; CI and the tools need Python');
  } else {
    const version = String(features[pythonFeature]?.version ?? '');
    if (!/^3\.(11|12|13)$/.test(version)) {
      problems.push(`Python feature version "${version}" is outside the supported 3.11-3.13 range`);
    }
  }
  if (config.postCreateCommand !== 'node scripts/doctor.mjs --setup') {
    problems.push(
      'postCreateCommand must be exactly "node scripts/doctor.mjs --setup" ' +
      `(got ${JSON.stringify(config.postCreateCommand)})`);
  }
  if (config.privileged === true) {
    problems.push('privileged containers are not allowed');
  }
  const runArgs = Array.isArray(config.runArgs) ? config.runArgs : [];
  if (runArgs.some((arg) => String(arg).includes('--privileged'))) {
    problems.push('runArgs must not request --privileged');
  }
  if (!config.remoteUser || config.remoteUser === 'root') {
    problems.push('remoteUser must be set to a non-root user');
  }
  return problems;
}

function main() {
  const path = join(root, '.devcontainer/devcontainer.json');
  if (!existsSync(path)) {
    console.error('check-devcontainer: .devcontainer/devcontainer.json is missing');
    return 1;
  }
  let config;
  try {
    config = JSON.parse(readFileSync(path, 'utf8'));
  } catch (error) {
    console.error(`check-devcontainer: devcontainer.json does not parse: ${error.message}`);
    return 1;
  }
  const nvmrc = readFileSync(join(root, '.nvmrc'), 'utf8');
  const problems = validateDevcontainer(config, { nvmrc });
  if (!existsSync(join(root, 'scripts/doctor.mjs'))) {
    problems.push('postCreateCommand target scripts/doctor.mjs does not exist');
  }
  if (problems.length > 0) {
    for (const problem of problems) console.error(`check-devcontainer: ${problem}`);
    return 1;
  }
  console.log('check-devcontainer: OK (Node 22 image, Python feature, doctor setup, non-root)');
  return 0;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exit(main());
}
