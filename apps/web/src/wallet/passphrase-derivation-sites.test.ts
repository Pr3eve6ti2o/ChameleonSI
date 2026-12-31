// @vitest-environment jsdom
// A005 residual: every web derivation site must take the BIP-39
// passphrase in NFKD form, so composed and decomposed spellings of
// the same passphrase derive the same addresses, the same payment
// API key and the same payment-link signing key. The source scan
// pins the boundary; the vault test pins the behaviour end to end.
// Test phrases only; no key value is ever logged.
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { deriveApiKeyForVault, verifyApiKeyForVault } from './api-key';
import { signPaymentLinkForVault } from './payment-link-signing';
import { createVault, deleteVault, lock, unlock } from './vault';
import { BTC_PROFILE_ID, EVM_PROFILE_ID } from '../state/test-helpers';

const PHRASE =
  'abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about';
const COMPOSED = 'caf\u00e9';
const DECOMPOSED = 'cafe\u0301';
const LINK =
  'https://example.invalid/chameleonkit/pay?chain=btc&to=1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa&amount=0.01&label=Test+payment&name=Test+Merchant&iat=1766000000&id=inv-1';

function sourceFiles(dir: string): string[] {
  const out: string[] = [];
  for (const entry of readdirSync(dir)) {
    const path = join(dir, entry);
    if (statSync(path).isDirectory()) {
      out.push(...sourceFiles(path));
    } else if (
      (entry.endsWith('.ts') || entry.endsWith('.tsx')) &&
      !entry.includes('.test.')
    ) {
      out.push(path);
    }
  }
  return out;
}

/** Argument text of every `name(...)` call, balanced-paren aware. */
function callArguments(source: string, name: string): string[] {
  const calls: string[] = [];
  let from = 0;
  for (;;) {
    const at = source.indexOf(`${name}(`, from);
    if (at === -1) return calls;
    let depth = 0;
    let end = at + name.length;
    for (; end < source.length; end += 1) {
      if (source[end] === '(') depth += 1;
      if (source[end] === ')') {
        depth -= 1;
        if (depth === 0) break;
      }
    }
    calls.push(source.slice(at + name.length + 1, end));
    from = end + 1;
  }
}

describe('A005 derivation-site boundary (web)', () => {
  it('every createWithMnemonic / mnemonicToSeedSync site normalises both inputs', () => {
    const srcDir = join(process.cwd(), 'src');
    let checked = 0;
    for (const file of sourceFiles(srcDir)) {
      const source = readFileSync(file, 'utf8');
      for (const name of ['createWithMnemonic', 'mnemonicToSeedSync']) {
        for (const args of callArguments(source, name)) {
          checked += 1;
          // Cardano derives from entropy: its sites pass '' (or the
          // effectivePassphrase that resolves to '' for Cardano).
          const passphraseOk =
            args.includes('normalizePassphrase(') ||
            args.includes("''") ||
            args.includes('effectivePassphrase');
          expect(
            args.includes('normalizeMnemonic(') && passphraseOk,
            `${file} ${name}(${args.slice(0, 80)}…) must normalise mnemonic and passphrase`,
          ).toBe(true);
        }
      }
    }
    // The scan must stay non-vacuous as sites are added or removed.
    expect(checked).toBeGreaterThanOrEqual(15);
  });

  it('vault session passphrase is only ever stored normalised', () => {
    const vault = readFileSync(
      join(process.cwd(), 'src/wallet/vault.ts'),
      'utf8',
    );
    const assignments = vault
      .split('\n')
      .filter((line) => /unlockedPassphrase\s*=/.test(line));
    expect(assignments.length).toBeGreaterThanOrEqual(4);
    for (const line of assignments) {
      expect(
        line.includes('normalizePassphrase(') ||
          line.includes('= null') ||
          line.includes("= ''"),
        `session assignment must normalise: ${line.trim()}`,
      ).toBe(true);
    }
  });
});

describe('A005 API-key and payment-signing seed consistency (web)', () => {
  beforeEach(() => {
    localStorage.clear();
    deleteVault();
  });

  afterEach(() => {
    localStorage.clear();
    deleteVault();
  });

  it('composed and decomposed passphrase issue the same API key and signing key', async () => {
    await createVault(
      PHRASE,
      'test-password',
      [EVM_PROFILE_ID, BTC_PROFILE_ID],
      COMPOSED,
    );
    const composedKey = await deriveApiKeyForVault();
    const composedSigned = await signPaymentLinkForVault(LINK);

    lock();
    await unlock('test-password', DECOMPOSED);
    const decomposedKey = await deriveApiKeyForVault();
    const decomposedSigned = await signPaymentLinkForVault(LINK);

    expect(decomposedKey.key).toBe(composedKey.key);
    expect(decomposedKey.generation).toBe(composedKey.generation);
    expect(decomposedSigned).toBe(composedSigned);
    // A key issued under one spelling verifies under the other.
    await expect(verifyApiKeyForVault(composedKey.key)).resolves.toBe(true);
  });
});
