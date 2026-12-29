import { describe, expect, it } from 'vitest';
import {
  autosweepSalt,
  autosweepUsageSalt,
  collectCalldata,
  hex20ToTronAddress,
  isTronAddress,
  planSweeps,
  predictForwarderAddress,
  predictTronForwarderAddress,
  sweepCalldata,
  tronAddressToHex20,
  validateAutosweepConfig,
  validateTronAutosweepConfig,
} from './autosweep';

const DESTINATION = '0x1111111111111111111111111111111111111111';
const FACTORY = '0x2222222222222222222222222222222222222222';
const RELAYER = '0x3333333333333333333333333333333333333333';
const TOKEN = '0x4444444444444444444444444444444444444444';

describe('validateAutosweepConfig', () => {
  it('accepts a testnet config with distinct destination and relayer', () => {
    const r = validateAutosweepConfig({ chainId: 84532, destination: DESTINATION, factory: FACTORY, relayer: RELAYER });
    expect(r.ok).toBe(true);
  });

  it('refuses mainnet without the unaudited acknowledgement', () => {
    const r = validateAutosweepConfig({ chainId: 8453, destination: DESTINATION, factory: FACTORY, relayer: RELAYER });
    expect(r.ok).toBe(false);
    if (!r.ok) expect(r.reason).toContain('unaudited');
  });

  it('refuses relayer equal to destination', () => {
    const r = validateAutosweepConfig({ chainId: 84532, destination: DESTINATION, factory: FACTORY, relayer: DESTINATION });
    expect(r.ok).toBe(false);
  });

  it('refuses zero and malformed addresses', () => {
    expect(validateAutosweepConfig({ chainId: 84532, destination: '0x0000000000000000000000000000000000000000', factory: FACTORY, relayer: RELAYER }).ok).toBe(false);
    expect(validateAutosweepConfig({ chainId: 84532, destination: 'not-an-address', factory: FACTORY, relayer: RELAYER }).ok).toBe(false);
  });

  it('refuses a burn destination and factory collisions', () => {
    expect(validateAutosweepConfig({ chainId: 84532, destination: '0x000000000000000000000000000000000000dEaD', factory: FACTORY, relayer: RELAYER }).ok).toBe(false);
    expect(validateAutosweepConfig({ chainId: 84532, destination: FACTORY, factory: FACTORY, relayer: RELAYER }).ok).toBe(false);
    expect(validateAutosweepConfig({ chainId: 84532, destination: DESTINATION, factory: FACTORY, relayer: FACTORY }).ok).toBe(false);
  });
});

describe('CREATE2 prediction', () => {
  it('is deterministic per invoice and differs across invoices', () => {
    const initHash = `0x${'ab'.repeat(32)}`;
    const a1 = predictForwarderAddress(FACTORY, autosweepSalt('inv-1'), initHash);
    const a2 = predictForwarderAddress(FACTORY, autosweepSalt('inv-1'), initHash);
    const b = predictForwarderAddress(FACTORY, autosweepSalt('inv-2'), initHash);
    expect(a1).toBe(a2);
    expect(a1).not.toBe(b);
    expect(a1).toMatch(/^0x[0-9a-f]{40}$/);
  });

  it('matches the EIP-1014 worked example', () => {
    // EIP-1014 example 0: factory 0x0000000000000000000000000000000000000000,
    // salt 0, init code 0x00 -> 0x4D1A2e2bB4F88F0250f26Ffff098B0b30B26BF38.
    // keccak256(0x00) is the init-code hash used here.
    const initHash = '0xbc36789e7a1e281436464229828f817d6612f7b477d66591ff96a9e064bcc98a';
    const predicted = predictForwarderAddress(
      '0x0000000000000000000000000000000000000000',
      `0x${'00'.repeat(32)}`,
      initHash,
    );
    expect(predicted.toLowerCase()).toBe('0x4d1a2e2bb4f88f0250f26ffff098b0b30b26bf38');
  });
});

describe('planSweeps', () => {
  it('sweeps funded, skips zero and dust, caps the batch', () => {
    const plan = planSweeps(
      [
        { forwarder: DESTINATION, token: TOKEN, balance: 100n },
        { forwarder: DESTINATION, token: TOKEN, balance: 0n },
        { forwarder: DESTINATION, token: null, balance: 5n },
        { forwarder: RELAYER, token: null, balance: 100n },
      ],
      10n,
      1,
    );
    expect(plan.map((p) => p.action)).toEqual(['sweep', 'skip', 'skip', 'skip']);
    expect(plan[3]?.reason).toContain('batch cap');
  });

  it('skips duplicate forwarder/token candidates, case-insensitively', () => {
    const plan = planSweeps(
      [
        { forwarder: DESTINATION, token: TOKEN, balance: 100n },
        { forwarder: DESTINATION.toUpperCase().replace('0X', '0x'), token: TOKEN, balance: 100n },
        { forwarder: DESTINATION, token: null, balance: 100n },
        { forwarder: DESTINATION, token: null, balance: 100n },
      ],
      10n,
    );
    expect(plan.map((p) => p.action)).toEqual(['sweep', 'skip', 'sweep', 'skip']);
    expect(plan[1]?.reason).toContain('duplicate');
  });
});

describe('sweepCalldata', () => {
  it('encodes token and native sweeps', () => {
    expect(sweepCalldata(null)).toMatch(/^0x[0-9a-f]{8}$/);
    const data = sweepCalldata(TOKEN);
    expect(data).toHaveLength(2 + 8 + 64);
    expect(data.endsWith(TOKEN.slice(2))).toBe(true);
  });

  it('unified collect encodes the zero address for native', () => {
    const native = collectCalldata(null);
    expect(native).toHaveLength(2 + 8 + 64);
    expect(native.endsWith('0'.repeat(64))).toBe(true);
    expect(collectCalldata(TOKEN).endsWith(TOKEN.slice(2))).toBe(true);
    expect(collectCalldata(null).slice(0, 10)).not.toBe(sweepCalldata(null));
  });
});

describe('usage salts', () => {
  it('invoice salt is unchanged and deposit addresses are distinct', () => {
    expect(autosweepUsageSalt('invoice', 'order-1')).toBe(autosweepSalt('order-1'));
    expect(autosweepUsageSalt('deposit', 'customer-1'))
      .not.toBe(autosweepUsageSalt('invoice', 'customer-1'));
    expect(autosweepUsageSalt('deposit', 'customer-1'))
      .toBe(autosweepUsageSalt('deposit', 'customer-1'));
  });

  it('invoice id cannot enter the deposit salt namespace', () => {
    expect(() => autosweepUsageSalt('invoice', 'deposit:customer-1'))
      .toThrow(/must not start with 'deposit:'/);
    expect(() => autosweepSalt('deposit:customer-1'))
      .toThrow(/must not start with 'deposit:'/);
    expect(autosweepUsageSalt('deposit', 'deposit:customer-1'))
      .not.toBe(autosweepUsageSalt('deposit', 'customer-1'));
  });
});

// Tron USDT contract address, also used across the wallet adapters.
const TRON_USDT = 'TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t';

describe('Tron auto-sweep', () => {
  it('validates Tron base58check addresses and converts to hex20', () => {
    expect(isTronAddress(TRON_USDT)).toBe(true);
    expect(tronAddressToHex20(TRON_USDT))
      .toBe('0xa614f803b6fd780986a42c78ec9c7f77e6ded13c');
    expect(isTronAddress('TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6u')).toBe(false);
    expect(isTronAddress(DESTINATION)).toBe(false);
  });

  it('predicts a Tron forwarder with the 0x41 CREATE2 preimage', () => {
    const initHash = `0x${'ab'.repeat(32)}`;
    const a = predictTronForwarderAddress(TRON_USDT, autosweepSalt('order-1'), initHash);
    expect(isTronAddress(a)).toBe(true);
    expect(a).toBe(predictTronForwarderAddress(TRON_USDT, autosweepSalt('order-1'), initHash));
    expect(a).not.toBe(predictTronForwarderAddress(TRON_USDT, autosweepSalt('order-2'), initHash));
    // Same inputs on EVM predict a different address: preimage differs.
    const evm = predictForwarderAddress(
      tronAddressToHex20(TRON_USDT), autosweepSalt('order-1'), initHash,
    );
    expect(tronAddressToHex20(a)).not.toBe(evm);
  });

  it('refuses Tron mainnet without acknowledgement and relayer collisions', () => {
    const base = {
      network: 'nile' as const,
      destination: TRON_USDT,
      factory: TRON_USDT,
      relayer: TRON_USDT,
    };
    expect(validateTronAutosweepConfig(base).ok).toBe(false);
    const other = predictTronForwarderAddress(TRON_USDT, autosweepSalt('x'), `0x${'cd'.repeat(32)}`);
    const third = predictTronForwarderAddress(TRON_USDT, autosweepSalt('y'), `0x${'cd'.repeat(32)}`);
    expect(validateTronAutosweepConfig({
      network: 'nile', destination: TRON_USDT, factory: other, relayer: third,
    }).ok).toBe(true);
    expect(validateTronAutosweepConfig({
      network: 'mainnet', destination: TRON_USDT, factory: other, relayer: third,
    }).ok).toBe(false);
    expect(validateTronAutosweepConfig({
      network: 'mainnet', destination: TRON_USDT, factory: other, relayer: third,
      acknowledgeUnauditedMainnet: true,
    }).ok).toBe(true);
  });

  it('refuses zero and burn Tron destination/factory/relayer', () => {
    const zero = hex20ToTronAddress(`0x${'0'.repeat(40)}`);
    const burn = hex20ToTronAddress(`0x${'0'.repeat(36)}dead`);
    const other = predictTronForwarderAddress(TRON_USDT, autosweepSalt('x'), `0x${'cd'.repeat(32)}`);
    const third = predictTronForwarderAddress(TRON_USDT, autosweepSalt('y'), `0x${'cd'.repeat(32)}`);
    for (const bad of [zero, burn]) {
      expect(validateTronAutosweepConfig({
        network: 'nile', destination: bad, factory: other, relayer: third,
      }).ok).toBe(false);
      expect(validateTronAutosweepConfig({
        network: 'nile', destination: TRON_USDT, factory: bad, relayer: third,
      }).ok).toBe(false);
      expect(validateTronAutosweepConfig({
        network: 'nile', destination: TRON_USDT, factory: other, relayer: bad,
      }).ok).toBe(false);
    }
  });
});
