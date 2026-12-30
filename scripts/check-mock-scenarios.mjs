#!/usr/bin/env node
// check-mock-scenarios.mjs — DEV-08 mock-RPC scenario catalog and
// DEV-09 fake price-feed profile guard.
//
// The deterministic E2E mode answers every non-local request from
// apps/web/e2e/network-fixtures.ts. That file is the mock surface:
// a host branch added there without a catalog entry is a scenario
// nobody documented, and a catalog entry whose markers vanished is
// a claim the fixture no longer supports. This check binds the two
// together in both directions, and requires every price host the
// fixture answers for to carry at least one price profile, so the
// priced and unpriced shapes stay named instead of implied.
import { readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const KINDS = new Set(['rpc', 'rest', 'price']);
// Hosts whose fixture branch is a price source; each needs a
// kind:"price" profile in the catalog (DEV-09).
const PRICE_HOSTS = [
  'api.coingecko.com',
  'api.dexscreener.com',
  'api.coinlore.net',
  'api.exchange.coinbase.com',
  'coins.llama.fi',
  'tonapi.io',
];

/** Host literals the fixture branches on, e.g. host === 'api.x'. */
export function fixtureHosts(source) {
  const hosts = new Set();
  for (const match of source.matchAll(/host === '([a-z0-9.-]+)'/g)) {
    hosts.add(match[1]);
  }
  return [...hosts].sort();
}

/**
 * Compare the scenario catalog against the fixture source.
 * Returns failure strings; empty is a pass. Both directions fail:
 * an undocumented fixture host and a stale catalog entry.
 */
export function checkMockScenarios(catalog, fixtureSource) {
  const failures = [];
  const scenarios = catalog?.scenarios;
  if (!Array.isArray(scenarios) || scenarios.length === 0) {
    return ['mock-scenarios.json: scenarios must be a non-empty array'];
  }
  const ids = scenarios.map((entry) => entry?.id);
  if (JSON.stringify(ids) !== JSON.stringify([...ids].sort())) {
    failures.push('mock-scenarios.json: scenario ids must be sorted');
  }
  if (new Set(ids).size !== ids.length) {
    failures.push('mock-scenarios.json: scenario ids must be unique');
  }
  const coveredHosts = new Set();
  const priceHosts = new Set();
  for (const entry of scenarios) {
    const label = `mock-scenarios.json: ${entry?.id ?? '(missing id)'}`;
    if (!KINDS.has(entry?.kind)) {
      failures.push(`${label}: kind must be one of rpc, rest, price`);
    }
    if (!Array.isArray(entry?.hosts) || !Array.isArray(entry?.markers)) {
      failures.push(`${label}: hosts and markers must be arrays`);
      continue;
    }
    if (entry.markers.length === 0) {
      failures.push(`${label}: at least one fixture marker is required`);
    }
    for (const marker of entry.markers) {
      if (!fixtureSource.includes(marker)) {
        failures.push(
          `${label}: marker ${JSON.stringify(marker)} is not in the fixture source`,
        );
      }
    }
    for (const host of entry.hosts) {
      coveredHosts.add(host);
      if (entry.kind === 'price') priceHosts.add(host);
      if (!fixtureSource.includes(host)) {
        failures.push(`${label}: host ${host} is not in the fixture source`);
      }
    }
    for (const field of ['proves', 'doesNotProve']) {
      if (typeof entry[field] !== 'string' || entry[field].length < 20) {
        failures.push(`${label}: ${field} must state the scope in plain words`);
      }
    }
  }
  for (const host of fixtureHosts(fixtureSource)) {
    if (!coveredHosts.has(host)) {
      failures.push(
        `network-fixtures.ts: host ${host} has no scenario catalog entry`,
      );
    }
  }
  for (const host of PRICE_HOSTS) {
    if (fixtureSource.includes(host) && !priceHosts.has(host)) {
      failures.push(
        `network-fixtures.ts: price host ${host} has no price profile (DEV-09)`,
      );
    }
  }
  return failures;
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const catalog = JSON.parse(
    readFileSync(join(root, 'scripts/mock-scenarios.json'), 'utf8'),
  );
  const fixtureSource = readFileSync(join(root, catalog.fixture), 'utf8');
  const failures = checkMockScenarios(catalog, fixtureSource);
  if (failures.length > 0) {
    for (const failure of failures) console.error(failure);
    console.error(`check-mock-scenarios: ${failures.length} failure(s)`);
    process.exit(1);
  }
  const price = catalog.scenarios.filter((entry) => entry.kind === 'price');
  console.log(
    `check-mock-scenarios: ${catalog.scenarios.length} scenarios ` +
      `(${price.length} price profiles), every fixture host catalogued`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
