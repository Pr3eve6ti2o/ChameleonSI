#!/usr/bin/env node
// check-faucet-directory.mjs — DEV-01 chain-aware faucet
// directory for devnet mode.
//
// The directory (scripts/faucet-directory.json) maps registry
// testnet ids to the faucets recorded in
// docs/FREE-INFRASTRUCTURE.md section 5.1, so a builder in
// devnet mode can find test coins for the exact network the
// wallet is showing instead of searching the web. Only
// networks named in that document are mapped; a testnet with
// no entry has no faucet recorded there, which this check
// reports as a coverage count rather than inventing entries.
// The check binds the directory to registry/chains.json in
// both directions that matter: every mapped id must be a real
// registry testnet, every entry must be an https URL with a
// stated asset and requirement, and no chain may list the
// same faucet twice. Lookup: --chain <registry testnet id>
// prints that network's faucets (native gas token first).
import { readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ASSETS = new Set(['native', 'usdc']);

function checkEntry(failures, where, entry) {
  if (typeof entry?.name !== 'string' || entry.name.length === 0) {
    failures.push(`${where}: faucet name is required`);
  }
  let url;
  try {
    url = new URL(entry?.url);
  } catch {
    failures.push(`${where}: faucet url must be a valid URL`);
    return;
  }
  if (url.protocol !== 'https:') {
    failures.push(`${where}: faucet url must be https`);
  }
  if (url.username || url.password) {
    failures.push(`${where}: faucet url must not carry credentials`);
  }
  if (!ASSETS.has(entry?.asset)) {
    failures.push(`${where}: asset must be native or usdc`);
  }
  if (
    typeof entry?.requirement !== 'string' ||
    entry.requirement.length < 10
  ) {
    failures.push(`${where}: requirement must be stated`);
  }
}

/**
 * Validate the directory against the registry testnet ids.
 * Returns { failures, covered, total } where covered counts
 * testnets with at least one native-asset faucet recorded.
 */
export function checkFaucetDirectory(directory, testnetIds) {
  const failures = [];
  if (directory?.version !== 1) {
    failures.push('faucet-directory.json: version must be 1');
  }
  const chains = directory?.chains;
  if (typeof chains !== 'object' || chains === null) {
    return { failures: ['faucet-directory.json: chains must be an object'], covered: 0, total: testnetIds.length };
  }
  const ids = Object.keys(chains);
  if (JSON.stringify(ids) !== JSON.stringify([...ids].sort())) {
    failures.push('faucet-directory.json: chain ids must be sorted');
  }
  let covered = 0;
  for (const [id, entries] of Object.entries(chains)) {
    if (!testnetIds.includes(id)) {
      failures.push(`${id} is not a registry testnet id`);
    }
    if (!Array.isArray(entries) || entries.length === 0) {
      failures.push(`${id}: entries must be a non-empty array`);
      continue;
    }
    const seen = new Set();
    for (const entry of entries) {
      checkEntry(failures, id, entry);
      const key = `${entry?.name}|${entry?.url}|${entry?.asset}`;
      if (seen.has(key)) {
        failures.push(`${id}: duplicate faucet entry ${entry?.name}`);
      }
      seen.add(key);
    }
    if (entries.some((entry) => entry?.asset === 'native')) covered += 1;
  }
  for (const entry of directory?.generic ?? []) {
    checkEntry(failures, 'generic', entry);
    if (typeof entry?.scope !== 'string' || entry.scope.length < 10) {
      failures.push('generic: scope must explain why it is not chain-mapped');
    }
  }
  return { failures, covered, total: testnetIds.length };
}

/** Faucets for one testnet id, native-asset entries first. */
export function faucetsFor(directory, chainId) {
  const entries = directory?.chains?.[chainId] ?? [];
  return [...entries].sort((a, b) =>
    a.asset === b.asset ? 0 : a.asset === 'native' ? -1 : 1,
  );
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const directory = JSON.parse(
    readFileSync(join(root, 'scripts/faucet-directory.json'), 'utf8'),
  );
  const registry = JSON.parse(
    readFileSync(join(root, 'registry/chains.json'), 'utf8'),
  );
  const testnets = registry.testnets ?? [];
  const { failures, covered, total } = checkFaucetDirectory(
    directory,
    testnets.map((chain) => chain.id),
  );
  if (failures.length > 0) {
    for (const failure of failures) console.error(failure);
    console.error(`check-faucet-directory: ${failures.length} failure(s)`);
    process.exit(1);
  }
  const chainFlag = process.argv.indexOf('--chain');
  if (chainFlag !== -1) {
    const chainId = process.argv[chainFlag + 1];
    const testnet = testnets.find((chain) => chain.id === chainId);
    if (!testnet) {
      console.error(`unknown registry testnet id: ${chainId ?? '(missing)'}`);
      process.exit(1);
    }
    const entries = faucetsFor(directory, chainId);
    if (entries.length === 0) {
      console.log(
        `${testnet.devnetName} (${chainId}): no faucet recorded in ` +
          'docs/FREE-INFRASTRUCTURE.md section 5.1',
      );
      return;
    }
    console.log(`${testnet.devnetName} (${chainId}):`);
    for (const entry of entries) {
      console.log(
        `  ${entry.name} [${entry.asset}] ${entry.url} — ${entry.requirement}`,
      );
    }
    return;
  }
  console.log(
    `check-faucet-directory: ${covered}/${total} registry testnets have a ` +
      'native-asset faucet recorded; the rest have none in the source document',
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
