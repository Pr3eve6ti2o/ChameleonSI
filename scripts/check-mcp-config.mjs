#!/usr/bin/env node
// check-mcp-config.mjs — F140 MCP allow-list guard.
//
// The committed .mcp.json is agent tooling configuration: a server
// added there runs on a developer machine with that developer's
// access. Every committed server must therefore be named in
// scripts/mcp-allowlist.json with its exact command and arguments,
// a non-signing category, and a pinned package version — never
// @latest, never a shell, never an env block carrying secrets,
// never a remote URL. Docs-only vendor servers and local
// browser-inspection tooling are the only categories; a server
// that can sign, broadcast or hold keys is refused by category,
// not by review memory.
//
// The one committed server today is chrome-devtools-mcp, pinned,
// isolated-profile browser inspection for E2E work. It is not a
// docs-only vendor server, and the allow-list says so plainly
// instead of relabelling it.
import { readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ALLOWED_CATEGORIES = new Set(['docs-only', 'browser-inspection']);
const SHELL_METACHARACTERS = /[;&|`$<>\n\r]/;
const PINNED_PACKAGE = /^(@[\w.-]+\/)?[\w.-]+@\d+\.\d+\.\d+$/;

/**
 * Compare a parsed .mcp.json against the allow-list
 * (name -> {command, args, category, signing}). Returns failure
 * strings; empty is a pass. Both directions fail.
 */
export function checkMcpConfig(config, allowlist) {
  const failures = [];
  const servers = config?.mcpServers;
  if (typeof servers !== 'object' || servers === null || Array.isArray(servers)) {
    return ['.mcp.json: mcpServers must be an object'];
  }
  for (const [name, server] of Object.entries(servers)) {
    const allowed = allowlist[name];
    if (allowed === undefined) {
      failures.push(
        `.mcp.json: server "${name}" is not on the allow-list ` +
          '(add it to scripts/mcp-allowlist.json in the same change)',
      );
      continue;
    }
    if (!ALLOWED_CATEGORIES.has(allowed.category)) {
      failures.push(
        `allow-list: server "${name}" category "${allowed.category}" is not allowed ` +
          '(docs-only or browser-inspection; signing servers are refused)',
      );
    }
    if (allowed.signing !== false) {
      failures.push(`allow-list: server "${name}" must declare "signing": false`);
    }
    if (server.command !== allowed.command) {
      failures.push(
        `.mcp.json: server "${name}" command differs from the allow-list`,
      );
    }
    const args = server.args ?? [];
    if (JSON.stringify(args) !== JSON.stringify(allowed.args ?? [])) {
      failures.push(
        `.mcp.json: server "${name}" args differ from the allow-list`,
      );
    }
    if (server.env !== undefined) {
      failures.push(
        `.mcp.json: server "${name}" carries an env block — secrets never belong in committed MCP config`,
      );
    }
    if (server.url !== undefined || server.headers !== undefined) {
      failures.push(
        `.mcp.json: server "${name}" is a remote server — committed config is local, pinned tooling only`,
      );
    }
    for (const token of [server.command, ...args]) {
      if (typeof token !== 'string' || SHELL_METACHARACTERS.test(token)) {
        failures.push(
          `.mcp.json: server "${name}" command/args contain shell metacharacters`,
        );
        break;
      }
    }
    // An npx-launched package must be pinned to an exact version.
    if (server.command === 'npx') {
      const packageArg = args.find(
        (arg) => typeof arg === 'string' && !arg.startsWith('-'),
      );
      if (packageArg === undefined || !PINNED_PACKAGE.test(packageArg)) {
        failures.push(
          `.mcp.json: server "${name}" npx package is not pinned to an exact version`,
        );
      }
    }
  }
  for (const name of Object.keys(allowlist)) {
    if (!(name in servers)) {
      failures.push(
        `allow-list: entry "${name}" is stale — the server is gone from .mcp.json, remove the entry`,
      );
    }
  }
  return failures;
}

function main() {
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
  const config = JSON.parse(readFileSync(join(root, '.mcp.json'), 'utf8'));
  const allowlist = JSON.parse(
    readFileSync(join(root, 'scripts/mcp-allowlist.json'), 'utf8'),
  );
  const failures = checkMcpConfig(config, allowlist.servers ?? {});
  if (failures.length > 0) {
    for (const failure of failures) console.error(failure);
    console.error(`check-mcp-config: ${failures.length} failure(s)`);
    process.exit(1);
  }
  const count = Object.keys(config.mcpServers).length;
  console.log(
    `check-mcp-config: ${count} committed MCP server(s), all allow-listed, pinned and non-signing`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
