// check-external-links.mjs — A116: external documentation links.
// Internal links are gated in CI by tools/check-links.py; external
// URLs need the network, so they run on a weekly schedule
// (.github/workflows/external-links.yml) and by hand before a guide
// publish. A 403/429 from a bot wall counts as reachable-but-blocked
// (a warning); 404/410, a 5xx after one retry, or a network failure
// after one retry fails the run. Every run asserts it inspected
// more than zero URLs (B80 non-vacuity).
// Usage: node scripts/check-external-links.mjs [--list] [root]

import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { resolve } from 'node:path';

const SKIP_DIRS = new Set(['.git', 'node_modules', 'generated', 'dist']);

export function extractExternalUrls(text) {
  const urls = new Set();
  for (const match of text.matchAll(/https?:\/\/[^\s)>\]"'`]+/g)) {
    const url = match[0].replace(/[.,;:!?]+$/, '');
    urls.add(url);
  }
  return [...urls].sort();
}

export function collectExternalUrls(root) {
  const byUrl = new Map();
  const walk = (dir) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      if (entry.isDirectory()) {
        if (!SKIP_DIRS.has(entry.name)) walk(join(dir, entry.name));
      } else if (entry.name.endsWith('.md')) {
        const path = join(dir, entry.name);
        for (const url of extractExternalUrls(readFileSync(path, 'utf8'))) {
          if (!byUrl.has(url)) byUrl.set(url, relative(root, path));
        }
      }
    }
  };
  walk(root);
  return byUrl;
}

async function probe(url) {
  for (let attempt = 0; attempt < 2; attempt += 1) {
    try {
      const response = await fetch(url, {
        method: 'HEAD',
        redirect: 'follow',
        signal: AbortSignal.timeout(10000),
        headers: { 'user-agent': 'chameleonkit-external-link-check/1.0' },
      });
      if (response.status === 405 || response.status === 501) {
        const get = await fetch(url, {
          method: 'GET',
          redirect: 'follow',
          signal: AbortSignal.timeout(10000),
          headers: {
            'user-agent': 'chameleonkit-external-link-check/1.0',
            range: 'bytes=0-0',
          },
        });
        return get.status;
      }
      if (response.status < 500 || attempt === 1) return response.status;
    } catch {
      if (attempt === 1) return 0;
    }
  }
  return 0;
}

export async function checkExternalLinks(root) {
  const byUrl = collectExternalUrls(root);
  if (byUrl.size === 0) {
    console.error('external-links: no URLs found; refusing a vacuous pass');
    return false;
  }
  const urls = [...byUrl.keys()];
  const failures = [];
  const blocked = [];
  let cursor = 0;
  const workers = Array.from({ length: 8 }, async () => {
    while (cursor < urls.length) {
      const url = urls[cursor];
      cursor += 1;
      const status = await probe(url);
      if (status === 403 || status === 429) blocked.push(url);
      else if (status === 0 || status === 404 || status === 410 || status >= 500) {
        failures.push(`${status || 'network'} ${url} (in ${byUrl.get(url)})`);
      }
    }
  });
  await Promise.all(workers);
  console.log(
    `external-links: ${urls.length} unique URLs, ${blocked.length} bot-blocked (403/429), ${failures.length} failed`,
  );
  for (const failure of failures.sort()) console.error(`  ${failure}`);
  return failures.length === 0;
}

if (resolve(process.argv[1] ?? '') === fileURLToPath(import.meta.url)) {
  const args = process.argv.slice(2).filter((arg) => arg !== '--list');
  const root = args[0] ?? '.';
  if (!statSync(root).isDirectory()) process.exit(2);
  if (process.argv.includes('--list')) {
    const byUrl = collectExternalUrls(root);
    console.log(`external-links: ${byUrl.size} unique URLs`);
    for (const url of [...byUrl.keys()].sort()) console.log(url);
    process.exitCode = byUrl.size > 0 ? 0 : 1;
  } else {
    process.exitCode = (await checkExternalLinks(root)) ? 0 : 1;
  }
}
