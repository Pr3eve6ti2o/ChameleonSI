// Tron relayer test against a mock TronGrid HTTP API. The mock
// verifies the real secp256k1 signature over the transaction id and
// simulates factory deploy + forwarder collect balance movements.
// No network, no real funds, disposable keys only.
import { test } from 'node:test';
import { createHash } from 'node:crypto';
import assert from 'node:assert/strict';
import { bytesToHex, concatBytes, hexToBytes, keccak256, recoverAddress } from '../src/crypto.mjs';
import {
  TronRelayer,
  hex20ToTronAddress,
  isTronAddress,
  loadTronConfig,
  predictTronAddress,
  privateKeyToTronAddress,
  tronToHex20,
  usageSalt,
} from '../src/tron.mjs';

const KEY = '0x' + '0'.repeat(63) + '1';
const USDT = 'TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t';
const DEST = hex20ToTronAddress('0x1111111111111111111111111111111111111111');
const FACTORY = hex20ToTronAddress('0x2222222222222222222222222222222222222222');
const CREATION_CODE = '0x60006000';
const INIT_HASH = bytesToHex(keccak256(concatBytes(
  hexToBytes(CREATION_CODE),
  hexToBytes('0x' + tronToHex20(DEST).slice(2).padStart(64, '0')),
)));

function mockTron({ energyUsed = 50000, energyLimit = 1_000_000 } = {}) {
  const native = new Map();
  const token = new Map();
  const code = new Set([FACTORY]);
  const destinations = new Map([[FACTORY, DEST]]);
  const infos = new Map();
  let txCounter = 0;
  const calls = [];

  const fetchImpl = async (url, options) => {
    const path = new URL(url).pathname;
    const body = JSON.parse(options.body);
    calls.push(path);
    let result;
    if (path.endsWith('/wallet/getaccount')) {
      result = { address: body.address, balance: Number(native.get(body.address) ?? 0n) };
    } else if (path.endsWith('/wallet/getcontract')) {
      result = code.has(body.value)
        ? { contract_address: body.value, bytecode: '6000' }
        : {};
    } else if (path.endsWith('/wallet/getaccountresource')) {
      result = { EnergyLimit: energyLimit, EnergyUsed: 0, freeNetLimit: 600, freeNetUsed: 0 };
    } else if (path.endsWith('/wallet/triggerconstantcontract')) {
      const who = body.owner_address;
      if (body.function_selector === 'balanceOf(address)') {
        const ownerHex = '0x' + body.parameter.slice(-40);
        const owner = hex20ToTronAddress(ownerHex);
        result = {
          result: { result: true },
          energy_used: 1000,
          constant_result: [(token.get(owner) ?? 0n).toString(16).padStart(64, '0')],
        };
      } else if (body.function_selector === 'destination()') {
        const bound = destinations.get(body.contract_address);
        result = {
          result: { result: true },
          energy_used: 1000,
          constant_result: [tronToHex20(bound).slice(2).padStart(64, '0')],
        };
      } else {
        result = { result: { result: true }, energy_used: energyUsed, constant_result: [''] };
      }
      void who;
    } else if (path.endsWith('/wallet/triggersmartcontract')) {
      txCounter += 1;
      // Honest TronGrid shape: txID is sha256(raw_data_hex) and
      // raw_data carries the exact call, so the relayer's
      // pre-signing verification passes on merit.
      const rawDataHex = Buffer.from(JSON.stringify({ n: txCounter, body })).toString('hex');
      const txID = createHash('sha256').update(Buffer.from(rawDataHex, 'hex')).digest('hex');
      const selectorHash = bytesToHex(
        keccak256(new TextEncoder().encode(body.function_selector)).slice(0, 4),
      ).slice(2);
      result = {
        result: { result: true },
        transaction: {
          txID,
          raw_data: {
            contract: [{
              type: 'TriggerSmartContract',
              parameter: {
                value: {
                  owner_address: body.owner_address,
                  contract_address: body.contract_address,
                  data: selectorHash + (body.parameter ?? ''),
                  call_value: body.call_value ?? 0,
                },
              },
            }],
            fee_limit: body.fee_limit,
          },
          raw_data_hex: rawDataHex,
        },
      };
      infos.set(txID, { pending: body });
    } else if (path.endsWith('/wallet/broadcasttransaction')) {
      const tx = body;
      const sig = tx.signature[0];
      assert.equal(sig.length, 130, '65-byte signature');
      const signer = recoverAddress(hexToBytes(tx.txID), {
        r: BigInt('0x' + sig.slice(0, 64)),
        s: BigInt('0x' + sig.slice(64, 128)),
        recovery: parseInt(sig.slice(128, 130), 16) - 27,
      });
      assert.equal(
        hex20ToTronAddress(signer),
        privateKeyToTronAddress(KEY),
        'signed by relayer key',
      );
      const call = infos.get(tx.txID).pending;
      if (call.function_selector === 'deploy(bytes32)') {
        const salt = '0x' + call.parameter;
        const address = predictTronAddress(FACTORY, salt, INIT_HASH);
        code.add(address);
        destinations.set(address, DEST);
      } else if (call.function_selector === 'collect(address)') {
        const target = '0x' + call.parameter.slice(-40);
        const from = call.contract_address;
        if (target === '0x' + '0'.repeat(40)) {
          const amount = native.get(from) ?? 0n;
          native.set(from, 0n);
          native.set(DEST, (native.get(DEST) ?? 0n) + amount);
        } else {
          const amount = token.get(from) ?? 0n;
          token.set(from, 0n);
          token.set(DEST, (token.get(DEST) ?? 0n) + amount);
        }
      } else throw new Error(`mock: unexpected selector ${call.function_selector}`);
      infos.set(tx.txID, { receipt: { result: 'SUCCESS' } });
      result = { result: true, txid: tx.txID };
    } else if (path.endsWith('/wallet/gettransactioninfobyid')) {
      result = infos.get(body.value) ?? {};
    } else throw new Error(`mock: unexpected path ${path}`);
    return { ok: true, status: 200, json: async () => result };
  };
  return { fetchImpl, native, token, code, calls };
}

function makeRelayer(chain, extraEnv = {}) {
  const config = loadTronConfig({
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_CREATION_CODE: CREATION_CODE,
    ...extraEnv,
  });
  return new TronRelayer(config, { fetchImpl: chain.fetchImpl, confirmDelayMs: 0 });
}

test('tron address codec and prediction', () => {
  assert.equal(isTronAddress(USDT), true);
  assert.equal(tronToHex20(USDT), '0xa614f803b6fd780986a42c78ec9c7f77e6ded13c');
  assert.equal(hex20ToTronAddress(tronToHex20(USDT)), USDT);
  assert.notEqual(usageSalt('deposit', 'cust-1'), usageSalt('invoice', 'cust-1'));
  assert.throws(() => usageSalt('invoice', 'deposit:cust-1'), /must not start with 'deposit:'/);
  const predicted = predictTronAddress(FACTORY, usageSalt('invoice', 'order-1'), INIT_HASH);
  assert.equal(isTronAddress(predicted), true);
});

test('tron config refuses mainnet without acknowledgement', () => {
  assert.throws(() => loadTronConfig({
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_NETWORK: 'mainnet',
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: INIT_HASH,
  }), /unaudited/);
  assert.equal(loadTronConfig({}), null, 'unconfigured Tron stays off');
});

test('end to end: TRX arrives at predicted address, deploy + collect', async () => {
  const chain = mockTron();
  const relayer = makeRelayer(chain);
  const address = relayer.predictAddress('order-1');
  let result = await relayer.sweepInvoice({ externalId: 'order-1' });
  assert.equal(result.action, 'skip');
  chain.native.set(address, 50_000_000n);
  result = await relayer.sweepInvoice({ externalId: 'order-1' });
  assert.equal(result.action, 'swept', JSON.stringify(result));
  assert.equal(result.txs.length, 2, 'deploy + collect');
  assert.equal(chain.native.get(address), 0n);
  assert.equal(chain.native.get(DEST), 50_000_000n);
  result = await relayer.sweepInvoice({ externalId: 'order-1' });
  assert.equal(result.action, 'skip', 'idempotent rerun');
});

test('end to end: TRC-20 deposit collect', async () => {
  const chain = mockTron();
  const relayer = makeRelayer(chain);
  const address = relayer.predictAddress('cust-1', 'deposit');
  chain.token.set(address, 25_000_000n);
  const result = await relayer.sweepInvoice({
    externalId: 'cust-1', usage: 'deposit', token: USDT,
  });
  assert.equal(result.action, 'swept', JSON.stringify(result));
  assert.equal(chain.token.get(DEST), 25_000_000n);
});

test('tron config refuses zero/burn destination and factory', () => {
  const zero = hex20ToTronAddress('0x' + '0'.repeat(40));
  const burn = hex20ToTronAddress('0x' + '0'.repeat(36) + 'dead');
  for (const bad of [zero, burn]) {
    assert.throws(() => loadTronConfig({
      AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
      AUTOSWEEP_TRON_DESTINATION: bad,
      AUTOSWEEP_TRON_FACTORY: FACTORY,
      AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: INIT_HASH,
    }), /zero\/burn/);
    assert.throws(() => loadTronConfig({
      AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
      AUTOSWEEP_TRON_DESTINATION: DEST,
      AUTOSWEEP_TRON_FACTORY: bad,
      AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: INIT_HASH,
    }), /zero\/burn/);
  }
});

test('disabled Tron chain sweeps nothing in stateless mode', async () => {
  for (const extra of [
    { AUTOSWEEP_TRON_DISABLED: '1' },
    { AUTOSWEEP_DISABLED_CHAINS: '84532,tron-nile' },
  ]) {
    const chain = mockTron();
    const relayer = makeRelayer(chain, extra);
    const address = relayer.predictAddress('order-off');
    chain.native.set(address, 50_000_000n);
    const result = await relayer.sweepInvoice({ externalId: 'order-off' });
    assert.equal(result.action, 'skip-disabled');
    assert.equal(chain.calls.length, 0, 'no API calls, no energy spent');
    assert.equal(chain.native.get(address), 50_000_000n);
  }
});

test('unknown or insufficient energy defers, never broadcasts', async () => {
  for (const options of [{ energyUsed: 0 }, { energyLimit: 10 }]) {
    const chain = mockTron(options);
    const relayer = makeRelayer(chain);
    const address = relayer.predictAddress('order-energy');
    chain.native.set(address, 50_000_000n);
    const result = await relayer.sweepInvoice({ externalId: 'order-energy' });
    assert.equal(result.action, 'defer', JSON.stringify(result));
    assert.match(result.code, /^ENERGY_/);
    assert.ok(!chain.calls.some((c) => c.endsWith('/wallet/broadcasttransaction')));
    assert.equal(chain.native.get(address), 50_000_000n);
  }
});

test('creation code cross-checks the init-code hash', () => {
  const creationCode = '0x60006000';
  const derived = bytesToHex(keccak256(concatBytes(
    hexToBytes(creationCode),
    hexToBytes('0x' + tronToHex20(DEST).slice(2).padStart(64, '0')),
  )));
  const base = {
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_CREATION_CODE: creationCode,
  };
  assert.equal(loadTronConfig(base).initCodeHash, derived, 'derived when hash omitted');
  assert.equal(loadTronConfig({ ...base, AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: derived }).creationCodeVerified, true);
  assert.throws(() => loadTronConfig({ ...base, AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: '0x' + 'cd'.repeat(32) }), /does not match/);
  assert.throws(() => loadTronConfig({
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: INIT_HASH,
    AUTOSWEEP_TRON_REQUIRE_CREATION_CODE: '1',
  }), /FORWARDER_CREATION_CODE is required/);
});

test('factory code hash proof and verified prediction', async () => {
  const codeHash = bytesToHex(keccak256(hexToBytes('6000')));
  const ok = makeRelayer(mockTron(), { AUTOSWEEP_TRON_FACTORY_CODE_HASH: codeHash });
  assert.equal(await ok.predictVerified('order-1'), ok.predictAddress('order-1'));
  const bad = makeRelayer(mockTron(), { AUTOSWEEP_TRON_FACTORY_CODE_HASH: '0x' + '00'.repeat(32) });
  await assert.rejects(() => bad.predictVerified('order-1'), /bytecode hash mismatch/);
});

test('Tron API fetch timeout bounds a hung endpoint', async () => {
  const config = loadTronConfig({
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_CREATION_CODE: CREATION_CODE,
    AUTOSWEEP_TRON_API_TIMEOUT_MS: '20',
  });
  const relayer = new TronRelayer(config, { fetchImpl: () => new Promise(() => {}) });
  await assert.rejects(() => relayer.balanceOf(DEST), /timed out after 20ms/);
  assert.throws(() => loadTronConfig({
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_CREATION_CODE: CREATION_CODE,
    AUTOSWEEP_TRON_API_TIMEOUT_MS: 'soon',
  }), /TIMEOUT_MS/);
});

test('N-AS-01: relayer refuses to sign a hash the API made up', async () => {
  const { verifyTronTransaction } = await import('../src/tron.mjs');
  const chain = mockTron();
  const relayer = makeRelayer(chain);
  const address = relayer.predictAddress('order-forge');
  chain.native.set(address, 50_000_000n);
  // Forge: triggersmartcontract returns a txID that is not
  // sha256(raw_data_hex) — the old code signed it blindly.
  const forging = async (url, options) => {
    const response = await chain.fetchImpl(url, options);
    if (new URL(url).pathname.endsWith('/wallet/triggersmartcontract')) {
      const body = await response.json();
      body.transaction.txID = 'ff'.repeat(32);
      return { ok: true, status: 200, json: async () => body };
    }
    return response;
  };
  const forged = new TronRelayer(relayer.config, { fetchImpl: forging, confirmDelayMs: 0 });
  await assert.rejects(
    () => forged.sweepInvoice({ externalId: 'order-forge' }),
    /refusing to sign Tron transaction: txID does not equal sha256/,
  );
  assert.ok(!chain.calls.some((c) => c.endsWith('/wallet/broadcasttransaction')),
    'nothing broadcast, no signature produced');

  // Direct verifier cases: wrong contract, non-zero call value,
  // fee limit above the cap, and data for a different call.
  const rawDataHex = Buffer.from('honest').toString('hex');
  const honest = {
    txID: createHash('sha256').update(Buffer.from(rawDataHex, 'hex')).digest('hex'),
    raw_data_hex: rawDataHex,
    raw_data: {
      contract: [{
        type: 'TriggerSmartContract',
        parameter: {
          value: {
            owner_address: privateKeyToTronAddress(KEY),
            contract_address: FACTORY,
            data: bytesToHex(keccak256(new TextEncoder().encode('deploy(bytes32)')).slice(0, 4)).slice(2)
              + usageSalt('invoice', 'order-forge').slice(2),
            call_value: 0,
          },
        },
      }],
      fee_limit: 20_000_000,
    },
  };
  const expected = {
    owner: privateKeyToTronAddress(KEY), contract: FACTORY,
    functionSelector: 'deploy(bytes32)',
    parameter: usageSalt('invoice', 'order-forge').slice(2),
    feeLimitSun: 20_000_000,
  };
  assert.equal(verifyTronTransaction(honest, expected), honest.txID);
  const mutate = (fn) => {
    const copy = JSON.parse(JSON.stringify(honest));
    fn(copy);
    return copy;
  };
  assert.throws(() => verifyTronTransaction(
    mutate((tx) => { tx.raw_data.contract[0].parameter.value.contract_address = DEST; }),
    expected,
  ), /contract_address is not/);
  assert.throws(() => verifyTronTransaction(
    mutate((tx) => { tx.raw_data.contract[0].parameter.value.call_value = 1000000; }),
    expected,
  ), /call_value is not zero/);
  assert.throws(() => verifyTronTransaction(
    mutate((tx) => { tx.raw_data.fee_limit = 999_000_000; }),
    expected,
  ), /fee_limit .* exceeds/);
  assert.throws(() => verifyTronTransaction(
    mutate((tx) => { tx.raw_data.contract[0].parameter.value.data = 'deadbeef'; }),
    expected,
  ), /call data does not match/);
});

test('N-AS-09: bare init-code hash refuses by default, opt-out is explicit', () => {
  const base = {
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
    AUTOSWEEP_TRON_FACTORY: FACTORY,
    AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH: INIT_HASH,
  };
  assert.throws(() => loadTronConfig(base), /FORWARDER_CREATION_CODE is required/);
  const optedOut = loadTronConfig({
    ...base, AUTOSWEEP_TRON_ALLOW_UNVERIFIED_INIT_HASH: '1',
  });
  assert.equal(optedOut.creationCodeVerified, false);
});

test('N-AS-11: optional Tron variables alone do not stop the relayer', () => {
  for (const env of [
    { AUTOSWEEP_TRON_API_KEY: 'some-key' },
    { AUTOSWEEP_TRON_DISABLED: '1' },
    { AUTOSWEEP_TRON_FEE_LIMIT_SUN: '1000' },
    { AUTOSWEEP_TRON_NETWORK: 'nile' },
    { AUTOSWEEP_TRON_API_URL: 'https://example.invalid' },
    { AUTOSWEEP_TRON_MIN_SWEEP_SUN: '5' },
  ]) {
    assert.equal(loadTronConfig(env), null, JSON.stringify(env));
  }
  // Core configuration started but incomplete still refuses.
  assert.throws(() => loadTronConfig({
    AUTOSWEEP_RELAYER_PRIVATE_KEY: KEY,
    AUTOSWEEP_TRON_DESTINATION: DEST,
  }), /AUTOSWEEP_TRON_FACTORY must be a Tron address/);
});

test('N-AS-06: one sun / one base unit triggers no Tron deploy by default', async () => {
  const chain = mockTron();
  const relayer = makeRelayer(chain);
  assert.equal(relayer.config.minSweepSun, 1000000n);
  assert.equal(relayer.config.minSweepTokenUnits, 1000000n);
  const address = relayer.predictAddress('dust-tron');
  chain.native.set(address, 1n);
  assert.equal((await relayer.sweepInvoice({ externalId: 'dust-tron' })).action, 'skip');
  chain.token.set(address, 1n);
  assert.equal((await relayer.sweepInvoice({
    externalId: 'dust-tron', token: USDT,
  })).action, 'skip');
  assert.ok(!chain.calls.some((c) => c.endsWith('/wallet/broadcasttransaction')));
});

test('N-AS-05: issued Tron address mismatch refuses loudly', async () => {
  const chain = mockTron();
  const relayer = makeRelayer(chain);
  await assert.rejects(
    () => relayer.sweepInvoice({ externalId: 'order-issued', address: DEST }),
    (error) => error.code === 'CONFIG_CHANGED_STRANDED',
  );
});
