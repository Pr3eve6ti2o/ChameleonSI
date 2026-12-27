// @vitest-environment jsdom
// A002 deep fix: durable issued-address registry. The registry is
// what stops this device reissuing an unpaid address after the
// counter and discovered record are reset (vault delete/re-import)
// — these tests pin the storage contract issuance relies on:
// hashed entries only, membership across case variants, per-wallet
// floors, corrupt-is-not-empty, and fail-closed recording.
import { beforeEach, describe, expect, it } from 'vitest';
import {
  ISSUED_ADDRESS_REGISTRY_KEY,
  clearCorruptIssuedAddressRegistry,
  issuedAddressEntry,
  issuedAddressHash,
  issuedWalletGroupHash,
  readIssuedAddressRegistry,
  recordIssuedAddresses,
  registryFloor,
  registryHasAddress,
} from './issued-address-registry';

const MAIN_ETH = '0x27Ef5cDBe01777D62438AfFeb695e33fC2335979';
const OTHER_MAIN_ETH = '0x0000000000000000000000000000000000000001';
const ISSUED_ETH = '0x1111111111111111111111111111111111111111';

beforeEach(() => {
  localStorage.clear();
});

describe('issued-address registry (A002)', () => {
  it('starts empty when nothing was ever recorded', () => {
    expect(readIssuedAddressRegistry()).toEqual({
      status: 'ok',
      entries: [],
    });
  });

  it('records hashed entries only — no address in storage', () => {
    const entry = issuedAddressEntry('eth', 3, ISSUED_ETH, MAIN_ETH);
    expect(entry).not.toBeNull();
    expect(recordIssuedAddresses([entry!])).toBe(true);
    const raw = localStorage.getItem(ISSUED_ADDRESS_REGISTRY_KEY) ?? '';
    expect(raw).not.toContain(ISSUED_ETH);
    expect(raw).not.toContain(MAIN_ETH);
    expect(raw.toLowerCase()).not.toContain(ISSUED_ETH.slice(2).toLowerCase());
    const read = readIssuedAddressRegistry();
    expect(read.status).toBe('ok');
    if (read.status === 'ok') {
      expect(read.entries).toHaveLength(1);
      expect(registryHasAddress(read.entries, ISSUED_ETH)).toBe(true);
    }
  });

  it('matches case variants of the same address', () => {
    // EVM checksum casing and bech32 casing must not dodge the
    // registry: the same address in another case is still issued.
    expect(issuedAddressHash(ISSUED_ETH.toUpperCase())).toBe(
      issuedAddressHash(ISSUED_ETH.toLowerCase()),
    );
    const entry = issuedAddressEntry('btc', 1, 'bc1qexampleaddress', MAIN_ETH);
    expect(recordIssuedAddresses([entry!])).toBe(true);
    const read = readIssuedAddressRegistry();
    if (read.status !== 'ok') throw new Error('registry should read');
    expect(registryHasAddress(read.entries, 'BC1QEXAMPLEADDRESS')).toBe(true);
    expect(registryHasAddress(read.entries, 'bc1qotheraddress')).toBe(false);
  });

  it('floors allocation per wallet group and chain set only', () => {
    const mine = issuedAddressEntry('eth', 7, ISSUED_ETH, MAIN_ETH)!;
    const otherWallet = issuedAddressEntry(
      'eth',
      40,
      '0x2222222222222222222222222222222222222222',
      OTHER_MAIN_ETH,
    )!;
    const otherChain = issuedAddressEntry('sol', 9, 'SoLaddr111', MAIN_ETH)!;
    expect(recordIssuedAddresses([mine, otherWallet, otherChain])).toBe(true);
    const read = readIssuedAddressRegistry();
    if (read.status !== 'ok') throw new Error('registry should read');
    const group = issuedWalletGroupHash(MAIN_ETH);
    // Same wallet, EVM group chains: floor is this wallet's eth 7 —
    // the other wallet's 40 must not push this wallet's indices (and
    // discovery gap) forward.
    expect(registryFloor(read.entries, group, ['eth', 'base'])).toBe(7);
    expect(registryFloor(read.entries, group, ['sol'])).toBe(9);
    expect(registryFloor(read.entries, null, ['eth'])).toBe(0);
    expect(
      registryFloor(read.entries, issuedWalletGroupHash(OTHER_MAIN_ETH), [
        'eth',
      ]),
    ).toBe(40);
  });

  it('treats present-but-damaged storage as corrupt, never empty', () => {
    for (const damaged of [
      'not-json{',
      JSON.stringify({ version: 2, entries: [] }),
      JSON.stringify({ version: 1, entries: 'x' }),
      JSON.stringify({
        version: 1,
        entries: [{ h: 'zz', c: 'eth', i: 1 }],
      }),
      JSON.stringify({
        version: 1,
        entries: [{ h: issuedAddressHash(ISSUED_ETH), c: 'eth', i: 0 }],
      }),
    ]) {
      localStorage.setItem(ISSUED_ADDRESS_REGISTRY_KEY, damaged);
      expect(readIssuedAddressRegistry().status).toBe('corrupt');
      // Recording over damage must fail, not silently replace the
      // record with only the new entry.
      const entry = issuedAddressEntry('eth', 1, ISSUED_ETH, MAIN_ETH)!;
      expect(recordIssuedAddresses([entry])).toBe(false);
      expect(localStorage.getItem(ISSUED_ADDRESS_REGISTRY_KEY)).toBe(damaged);
    }
  });

  it('clears only a corrupt registry on explicit reset', () => {
    const entry = issuedAddressEntry('eth', 1, ISSUED_ETH, MAIN_ETH)!;
    expect(recordIssuedAddresses([entry])).toBe(true);
    clearCorruptIssuedAddressRegistry();
    // A valid registry survives reset — that survival is the fix.
    expect(localStorage.getItem(ISSUED_ADDRESS_REGISTRY_KEY)).not.toBeNull();
    localStorage.setItem(ISSUED_ADDRESS_REGISTRY_KEY, 'not-json{');
    clearCorruptIssuedAddressRegistry();
    expect(localStorage.getItem(ISSUED_ADDRESS_REGISTRY_KEY)).toBeNull();
  });

  it('dedupes by address and upgrades a group-less entry', () => {
    const groupLess = issuedAddressEntry('eth', 4, ISSUED_ETH, undefined)!;
    expect(groupLess.g).toBeUndefined();
    expect(recordIssuedAddresses([groupLess])).toBe(true);
    const withGroup = issuedAddressEntry('eth', 4, ISSUED_ETH, MAIN_ETH)!;
    expect(recordIssuedAddresses([withGroup])).toBe(true);
    const read = readIssuedAddressRegistry();
    if (read.status !== 'ok') throw new Error('registry should read');
    expect(read.entries).toHaveLength(1);
    expect(
      registryFloor(read.entries, issuedWalletGroupHash(MAIN_ETH), ['eth']),
    ).toBe(4);
  });

  it('fails recording closed when storage throws', () => {
    const entry = issuedAddressEntry('eth', 1, ISSUED_ETH, MAIN_ETH)!;
    const original = Storage.prototype.setItem;
    Storage.prototype.setItem = () => {
      throw new Error('quota');
    };
    try {
      expect(recordIssuedAddresses([entry])).toBe(false);
    } finally {
      Storage.prototype.setItem = original;
    }
    expect(readIssuedAddressRegistry()).toEqual({
      status: 'ok',
      entries: [],
    });
  });
});
