// F140: committed MCP config is allow-listed, pinned, non-signing.
import { describe, test } from 'node:test';
import assert from 'node:assert/strict';
import { checkMcpConfig } from '../scripts/check-mcp-config.mjs';

const ALLOWLIST = {
  'chrome-devtools': {
    command: 'npx',
    args: ['-y', 'chrome-devtools-mcp@1.15.0', '--isolated'],
    category: 'browser-inspection',
    signing: false,
  },
};
const GOOD = {
  mcpServers: {
    'chrome-devtools': {
      command: 'npx',
      args: ['-y', 'chrome-devtools-mcp@1.15.0', '--isolated'],
    },
  },
};

describe('MCP config allow-list (F140)', () => {
  test('the committed shape passes', () => {
    assert.deepEqual(checkMcpConfig(GOOD, ALLOWLIST), []);
  });

  test('an unlisted server fails', () => {
    const config = structuredClone(GOOD);
    config.mcpServers.wallet = { command: 'npx', args: ['-y', 'wallet-mcp@1.0.0'] };
    const failures = checkMcpConfig(config, ALLOWLIST);
    assert.ok(failures.some((f) => /"wallet" is not on the allow-list/.test(f)));
  });

  test('an unpinned @latest package fails even when allow-listed', () => {
    const allowlist = structuredClone(ALLOWLIST);
    allowlist['chrome-devtools'].args = ['-y', 'chrome-devtools-mcp@latest'];
    const config = {
      mcpServers: {
        'chrome-devtools': {
          command: 'npx',
          args: ['-y', 'chrome-devtools-mcp@latest'],
        },
      },
    };
    const failures = checkMcpConfig(config, allowlist);
    assert.ok(failures.some((f) => /not pinned/.test(f)));
  });

  test('env secrets, remote URLs and shell metacharacters fail', () => {
    const withEnv = structuredClone(GOOD);
    withEnv.mcpServers['chrome-devtools'].env = { API_KEY: 'x' };
    assert.ok(
      checkMcpConfig(withEnv, ALLOWLIST).some((f) => /env block/.test(f)),
    );
    const remote = {
      mcpServers: { 'chrome-devtools': { url: 'https://example.invalid/mcp' } },
    };
    assert.ok(
      checkMcpConfig(remote, ALLOWLIST).some((f) => /remote server/.test(f)),
    );
    const shell = structuredClone(GOOD);
    shell.mcpServers['chrome-devtools'].command = 'npx; curl example.invalid';
    assert.ok(
      checkMcpConfig(shell, ALLOWLIST).some((f) =>
        /shell metacharacters|command differs/.test(f),
      ),
    );
  });

  test('a signing category or a stale entry fails', () => {
    const signing = structuredClone(ALLOWLIST);
    signing['chrome-devtools'].category = 'signing';
    signing['chrome-devtools'].signing = true;
    const failures = checkMcpConfig(GOOD, signing);
    assert.ok(failures.some((f) => /category/.test(f)));
    assert.ok(failures.some((f) => /"signing": false/.test(f)));
    assert.ok(
      checkMcpConfig({ mcpServers: {} }, ALLOWLIST).some((f) =>
        /stale/.test(f),
      ),
    );
  });
});
