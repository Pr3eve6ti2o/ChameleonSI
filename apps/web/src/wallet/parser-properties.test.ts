// F131: property and fuzz tests for the parsers a paste, a QR code
// or a provider response can reach — amounts, payment URIs,
// addresses and recovery-phrase backups. Deterministic by design:
// a seeded PRNG, no new dependency, same cases on every run and
// every machine. A failure names the seed and the case index, so
// the exact input reproduces from those two numbers alone.
//
// Extended keys are the one F131 parser family not covered here:
// the web wallet has no extended-key parser (watch-only import
// derives through Wallet Core); the tools/hdwallet-gen suite owns
// that surface (tests/extended-key-redact.test.mjs at the root).
import { describe, expect, it } from 'vitest';
import { detectAddressFormat } from './address-detection';
import {
  generateBip39Mnemonic,
  splitMnemonicAndPassphrase,
  validateBip39Mnemonic,
} from './bip39-validation';
import { parseDecimalString } from './decimal';
import {
  buildPaymentUri,
  machineAmountText,
  parsePaymentUri,
} from './payment-links';

/** mulberry32: tiny deterministic PRNG, seed fixed per suite. */
function rng(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function int(rand: () => number, maxExclusive: number): number {
  return Math.floor(rand() * maxExclusive);
}

function pick<T>(rand: () => number, items: readonly T[]): T {
  return items[int(rand, items.length)]!;
}

const CASES = 2_000;

describe('F131 amount parser properties', () => {
  it('parses constructed decimals to the exact value', () => {
    const rand = rng(0xf131_0001);
    for (let i = 0; i < CASES; i++) {
      const coeffDigits = 1 + int(rand, 30);
      let coeff = '';
      for (let d = 0; d < coeffDigits; d++) coeff += String(int(rand, 10));
      const decimals = int(rand, 19);
      const padded = coeff.padStart(decimals + 1, '0');
      const text =
        decimals === 0
          ? coeff
          : `${padded.slice(0, -decimals)}.${padded.slice(-decimals)}`;
      const parts = parseDecimalString(text);
      // value = BigInt(digits) * 10^-scale must equal coeff / 10^decimals,
      // cross-multiplied so no division ever rounds.
      const scaledLeft =
        BigInt(parts.digits) *
        10n ** BigInt(decimals + Math.max(0, -parts.scale));
      const scaledRight =
        BigInt(coeff) * 10n ** BigInt(Math.max(0, parts.scale));
      expect(scaledLeft, `seed case ${i}: ${text}`).toBe(scaledRight);
      expect(parts.neg).toBe(false);
    }
  });

  it('garbage either throws or parses canonically, never half-parses', () => {
    const rand = rng(0xf131_0002);
    const alphabet = '0123456789.eE+-_x, abcINFityN';
    for (let i = 0; i < CASES; i++) {
      const length = int(rand, 25);
      let text = '';
      for (let c = 0; c < length; c++) text += pick(rand, [...alphabet]);
      let parts;
      try {
        parts = parseDecimalString(text);
      } catch {
        continue;
      }
      expect(parts.digits, `seed case ${i}: ${text}`).toMatch(/^\d+$/);
      if (parts.isZero) {
        expect(parts.digits).toBe('0');
        expect(parts.neg).toBe(false);
      } else {
        expect(parts.digits.startsWith('0')).toBe(false);
        expect(parts.digits.endsWith('0')).toBe(false);
        expect(parts.exp).toBe(parts.digits.length - 1 - parts.scale);
      }
    }
  });

  it('machineAmountText is canonical and idempotent, or null', () => {
    const rand = rng(0xf131_0003);
    const alphabet = '0123456789.,_ ';
    for (let i = 0; i < CASES; i++) {
      const length = int(rand, 20);
      let text = '';
      for (let c = 0; c < length; c++) text += pick(rand, [...alphabet]);
      const once = machineAmountText(text);
      if (once === null) continue;
      expect(once, `seed case ${i}: ${text}`).toMatch(
        /^(0|[1-9]\d*)(\.\d*[1-9])?$/,
      );
      expect(machineAmountText(once)).toBe(once);
    }
  });
});

describe('F131 payment URI parser properties', () => {
  const SEEDS = [
    'bitcoin:bc1q8c6fshw2dlwun7ekn9qwf37cu2rn755upcp6el?amount=0.5',
    'ethereum:0x0000000000000000000000000000000000000001@1?value=1500000000000000000',
    'ton://transfer/EQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAM9c?amount=1000000000',
  ] as const;
  const MUTATION_CHARS = 'abcXYZ019:?&=@.%_-+';

  function mutate(rand: () => number, text: string): string {
    const chars = [...text];
    const edits = 1 + int(rand, 3);
    for (let e = 0; e < edits; e++) {
      const at = int(rand, chars.length + 1);
      const kind = int(rand, 3);
      if (kind === 0 && chars.length > 1) chars.splice(at % chars.length, 1);
      else if (kind === 1) chars.splice(at, 0, pick(rand, [...MUTATION_CHARS]));
      else if (chars.length > 0) {
        chars[at % chars.length] = pick(rand, [...MUTATION_CHARS]);
      }
    }
    return chars.join('');
  }

  it('mutated URIs never throw; an accepted one carries a sane request', () => {
    const rand = rng(0xf131_0004);
    for (let i = 0; i < CASES; i++) {
      const uri = mutate(rand, pick(rand, SEEDS));
      const result = parsePaymentUri(uri);
      if (!result.ok) {
        expect(result.reason.length, `seed case ${i}: ${uri}`).toBeGreaterThan(0);
        continue;
      }
      expect(result.request.address.length).toBeGreaterThan(0);
      if (result.request.amount !== undefined) {
        expect(result.request.amount, `seed case ${i}: ${uri}`).toMatch(
          /^\d+(\.\d+)?$/,
        );
        expect(/[1-9]/.test(result.request.amount)).toBe(true);
      }
      // An accepted request must rebuild to a URI that parses back
      // to the same chain, address and amount — no silent rewrite.
      const built = buildPaymentUri(result.request);
      if (built.ok) {
        const reparsed = parsePaymentUri(built.uri);
        expect(reparsed.ok, `seed case ${i}: ${uri} -> ${built.uri}`).toBe(true);
        if (reparsed.ok) {
          expect(reparsed.request.chain).toBe(result.request.chain);
          expect(reparsed.request.address).toBe(result.request.address);
          expect(reparsed.request.amount).toBe(result.request.amount);
        }
      }
    }
  });
});

describe('F131 address detection properties', () => {
  it('mutated addresses never throw and secrets stay secrets', () => {
    const rand = rng(0xf131_0005);
    const hex = '0123456789abcdef';
    for (let i = 0; i < CASES; i++) {
      // A 0x + 40-hex value is always the EVM shape.
      let evm = '0x';
      for (let c = 0; c < 40; c++) evm += pick(rand, [...hex]);
      expect(detectAddressFormat(evm), `seed case ${i}`).toEqual({
        kind: 'evm',
      });
      // 64 hex is a private key shape, never an address.
      let key = '';
      for (let c = 0; c < 64; c++) key += pick(rand, [...hex]);
      expect(detectAddressFormat(key)?.kind).toBe('secret');
      expect(detectAddressFormat(`0x${key}`)?.kind).toBe('secret');
      // 12 lowercase words are a recovery-phrase shape.
      const words = Array.from({ length: 12 }, () =>
        Array.from({ length: 3 + int(rand, 6) }, () =>
          pick(rand, [...'abcdefghijklmnopqrstuvwxyz']),
        ).join(''),
      );
      expect(detectAddressFormat(words.join(' '))?.kind).toBe('secret');
      // Random junk: a result or null, never a throw.
      const junk = Array.from({ length: int(rand, 80) }, () =>
        pick(rand, [...'abcXYZ019 :/?&=@._-']),
      ).join('');
      const detected = detectAddressFormat(junk);
      expect(detected === null || typeof detected.kind === 'string').toBe(true);
    }
    expect(detectAddressFormat('a'.repeat(513))).toBeNull();
  });
});

describe('F131 recovery-phrase backup properties', () => {
  it('generated phrases validate, abbreviate and restore identically', () => {
    const rand = rng(0xf131_0006);
    for (let i = 0; i < 200; i++) {
      const strength = pick(rand, [128, 256] as const);
      const entropy = new Uint8Array(strength / 8);
      for (let b = 0; b < entropy.length; b++) entropy[b] = int(rand, 256);
      const mnemonic = generateBip39Mnemonic(strength, entropy);
      expect(validateBip39Mnemonic(mnemonic), `seed case ${i}`).toBe(true);
      const shorthand = mnemonic
        .split(' ')
        .map((word) => word.slice(0, 4))
        .join(' ');
      expect(splitMnemonicAndPassphrase(shorthand).mnemonic).toBe(mnemonic);
      expect(splitMnemonicAndPassphrase(mnemonic).mnemonic).toBe(mnemonic);
    }
  });

  it('a one-word mutation never silently restores the same wallet', () => {
    const rand = rng(0xf131_0007);
    const replacements = ['abandon', 'zoo', 'legal', 'winner', 'yellow'];
    for (let i = 0; i < 200; i++) {
      const entropy = new Uint8Array(16);
      for (let b = 0; b < entropy.length; b++) entropy[b] = int(rand, 256);
      const mnemonic = generateBip39Mnemonic(128, entropy);
      const words = mnemonic.split(' ');
      const at = int(rand, words.length);
      const replacement = pick(rand, replacements);
      if (replacement === words[at]) continue;
      words[at] = replacement;
      let restored: string | null = null;
      try {
        restored = splitMnemonicAndPassphrase(words.join(' ')).mnemonic;
      } catch {
        restored = null;
      }
      expect(restored, `seed case ${i}`).not.toBe(mnemonic);
    }
  });
});
