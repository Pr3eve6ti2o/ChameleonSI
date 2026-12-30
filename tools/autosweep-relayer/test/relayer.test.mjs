// End-to-end relayer test against a mock JSON-RPC chain. The mock
// parses the real signed raw transactions the relayer broadcasts and
// simulates factory deploy + forwarder sweep balance movements, so
// signing, calldata, prediction and the sweep loop are all exercised.
// No network, no real funds, disposable keys only.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  bytesToHex, hexToBytes, keccak256, privateKeyToAddress,
  recoverAddress, rlpEncode, concatBytes,
} from '../src/crypto.mjs';
import { loadConfig, Relayer, invoiceSalt, usageSalt } from '../src/relayer.mjs';

const DEST = '0x1111111111111111111111111111111111111111';
const FACTORY = '0x2222222222222222222222222222222222222222';
const TOKEN = '0x4444444444444444444444444444444444444444';
const RELAYER_KEY = '0x' + '0'.repeat(63) + '1';
const RELAYER = privateKeyToAddress(RELAYER_KEY);
const CHAIN = 84532;
const INIT_HASH = '0x' + 'ab'.repeat(32);

function rlpDecode(bytes, offset = 0) {
  const first = bytes[offset];
  if (first < 0x80) return [bytes.slice(offset, offset + 1), offset + 1];
  if (first < 0xb8) {
    const len = first - 0x80;
    return [bytes.slice(offset + 1, offset + 1 + len), offset + 1 + len];
  }
  if (first < 0xc0) {
    const lenLen = first - 0xb7;
    const len = parseInt(bytesToHex(bytes.slice(offset + 1, offset + 1 + lenLen)), 16);
    return [bytes.slice(offset + 1 + lenLen, offset + 1 + lenLen + len), offset + 1 + lenLen + len];
  }
  const isShort = first < 0xf8;
  const lenLen = isShort ? 0 : first - 0xf7;
  const len = isShort ? first - 0xc0
    : parseInt(bytesToHex(bytes.slice(offset + 1, offset + 1 + lenLen)), 16);
  const start = offset + 1 + lenLen;
  const items = [];
  let cursor = start;
  while (cursor < start + len) {
    const [item, next] = rlpDecode(bytes, cursor);
    items.push(item);
    cursor = next;
  }
  return [items, start + len];
}

function mockChain({
  boundDestination = DEST, factoryDeployed = true,
  estimateError = null, receiptOverride = null, tokenResidual = 0n,
} = {}) {
  const native = new Map();
  const confirmedNative = new Map();
  const token = new Map();
  const code = new Set(factoryDeployed ? [FACTORY] : []);
  const receipts = new Map();
  const broadcasts = [];
  let nonce = 0;
  // Real EIP-1014 CREATE2, so the relayer's default predict
  // cross-check against local computation passes honestly.
  const predict = (saltHex) => bytesToHex(keccak256(concatBytes(
    new Uint8Array([0xff]), hexToBytes(FACTORY), hexToBytes(saltHex), hexToBytes(INIT_HASH),
  )).slice(12));
  const sel = (sig) => bytesToHex(keccak256(new TextEncoder().encode(sig)).slice(0, 4));

  const fetchImpl = async (_url, options) => {
    const { method, params } = JSON.parse(options.body);
    let result;
    if (method === 'eth_call') {
      const { to, data } = params[0];
      if (to.toLowerCase() === FACTORY && data.startsWith(sel('predict(bytes32)'))) {
        result = '0x' + predict('0x' + data.slice(10)).slice(2).padStart(64, '0');
      } else if (data.startsWith(sel('destination()'))) {
        result = '0x' + boundDestination.slice(2).padStart(64, '0');
      } else if (to.toLowerCase() === TOKEN && data.startsWith(sel('balanceOf(address)'))) {
        const who = '0x' + data.slice(-40);
        result = '0x' + (token.get(who.toLowerCase()) ?? 0n).toString(16).padStart(64, '0');
      } else throw new Error(`mock: unexpected eth_call ${to} ${data.slice(0, 10)}`);
    } else if (method === 'eth_getBalance') {
      const who = params[0].toLowerCase();
      const fallback = who === RELAYER.toLowerCase() ? 10n ** 18n : 0n;
      const atConfirmed = params[1] && params[1] !== 'latest'
        && confirmedNative.has(who);
      result = '0x' + ((atConfirmed ? confirmedNative.get(who) : native.get(who))
        ?? fallback).toString(16);
    } else if (method === 'eth_blockNumber') {
      result = '0x1000';
    } else if (method === 'eth_getCode') {
      result = code.has(params[0].toLowerCase()) ? '0x6000' : '0x';
    } else if (method === 'eth_getTransactionCount') {
      result = '0x' + nonce.toString(16);
    } else if (method === 'eth_gasPrice') {
      result = '0x3b9aca00';
    } else if (method === 'eth_estimateGas') {
      if (estimateError) throw new Error(estimateError);
      result = '0x30d40';
    } else if (method === 'eth_sendRawTransaction') {
      broadcasts.push(params[0]);
      const raw = hexToBytes(params[0]);
      assert.equal(raw[0], 0x02, 'EIP-1559 tx');
      const [fields] = rlpDecode(raw, 1);
      const [, txNonce, , , , toBytes, , dataBytes, , yParity, rBytes, sBytes] = fields;
      assert.equal(txNonce.length ? BigInt(bytesToHex(txNonce)) : 0n, BigInt(nonce), 'nonce sequence');
      nonce += 1;
      // The signer must be the gas-only relayer key.
      const asBigint = (b) => (b.length ? BigInt(bytesToHex(b)) : 0n);
      const signingFields = [
        asBigint(fields[0]), asBigint(fields[1]), asBigint(fields[2]),
        asBigint(fields[3]), asBigint(fields[4]), fields[5],
        asBigint(fields[6]), fields[7], [],
      ];
      const signingPayload = concatBytes(new Uint8Array([0x02]), rlpEncode(signingFields));
      const signer = recoverAddress(keccak256(signingPayload), {
        r: BigInt(bytesToHex(rBytes)), s: BigInt(bytesToHex(sBytes)),
        recovery: yParity.length ? yParity[0] : 0,
      });
      assert.equal(signer.toLowerCase(), RELAYER.toLowerCase(), 'signed by relayer');
      const to = toBytes.length ? bytesToHex(toBytes) : null;
      const data = bytesToHex(dataBytes);
      const hash = bytesToHex(keccak256(raw));
      let contractAddress = null;
      if (to === null) {
        contractAddress = '0x5555555555555555555555555555555555555555';
        code.add(contractAddress);
      } else if (to.toLowerCase() === FACTORY && data.startsWith(sel('deploy(bytes32)'))) {
        code.add(predict('0x' + data.slice(10)).toLowerCase());
      } else if (data.startsWith(sel('sweepNative()'))
        || (data.startsWith(sel('collect(address)'))
          && data.slice(-40) === '0'.repeat(40))) {
        const amount = native.get(to.toLowerCase()) ?? 0n;
        native.set(to.toLowerCase(), 0n);
        native.set(DEST.toLowerCase(), (native.get(DEST.toLowerCase()) ?? 0n) + amount);
      } else if (data.startsWith(sel('sweepToken(address)'))
        || data.startsWith(sel('collect(address)'))) {
        const amount = token.get(to.toLowerCase()) ?? 0n;
        token.set(to.toLowerCase(), tokenResidual);
        token.set(DEST.toLowerCase(), (token.get(DEST.toLowerCase()) ?? 0n) + amount);
      } else throw new Error(`mock: unexpected tx to ${to} ${data.slice(0, 10)}`);
      receipts.set(hash, receiptOverride
        ? { ...receiptOverride, contractAddress, transactionHash: hash }
        : { status: '0x1', contractAddress, transactionHash: hash });
      result = hash;
    } else if (method === 'eth_getTransactionReceipt') {
      result = receipts.get(params[0]) ?? null;
    } else throw new Error(`mock: unexpected method ${method}`);
    return { ok: true, status: 200, json: async () => ({ jsonrpc: '2.0', id: 1, result }) };
  };
  return { fetchImpl, native, confirmedNative, token, code, predict, broadcasts };
}

const API_KEY = 'test-api-key-0123456789';

function makeRelayer(chain, extraEnv = {}) {
  const config = loadConfig({
    AUTOSWEEP_DESTINATION: DEST,
    AUTOSWEEP_FACTORY: FACTORY,
    AUTOSWEEP_RELAYER_PRIVATE_KEY: RELAYER_KEY,
    AUTOSWEEP_API_KEY: API_KEY,
    AUTOSWEEP_FORWARDER_INIT_CODE_HASH: INIT_HASH,
    ...extraEnv,
  });
  return new Relayer(config, { fetchImpl: chain.fetchImpl });
}

test('crypto known vectors', () => {
  assert.equal(bytesToHex(keccak256(new Uint8Array(0))),
    '0xc5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470');
  assert.equal(RELAYER.toLowerCase(), '0x7e5f4552091a69125d5dfcb7b8c2659029395bdf');
});

test('config refuses relayer == destination and unacknowledged mainnet', () => {
  assert.throws(() => loadConfig({
    AUTOSWEEP_DESTINATION: RELAYER, AUTOSWEEP_FACTORY: FACTORY,
    AUTOSWEEP_RELAYER_PRIVATE_KEY: RELAYER_KEY,
  }), /relayer must differ/);
  assert.throws(() => loadConfig({
    AUTOSWEEP_DESTINATION: DEST, AUTOSWEEP_FACTORY: FACTORY,
    AUTOSWEEP_RELAYER_PRIVATE_KEY: RELAYER_KEY, AUTOSWEEP_API_KEY: API_KEY,
    AUTOSWEEP_FORWARDER_INIT_CODE_HASH: INIT_HASH,
    AUTOSWEEP_RPC_1: 'https://example.invalid',
  }), /mainnet refused/);
  // Mixed-case address with one letter's case flipped: bad EIP-55.
  assert.throws(() => loadConfig({
    AUTOSWEEP_DESTINATION: '0xd8da6BF26964aF9D7eEd9e03E53415D37aA96045',
    AUTOSWEEP_FACTORY: FACTORY,
    AUTOSWEEP_RELAYER_PRIVATE_KEY: RELAYER_KEY, AUTOSWEEP_API_KEY: API_KEY,
  }), /EIP-55 checksum/);
});

test('config refuses missing/short API key, negative dust threshold, bad RPC URL', () => {
  const base = {
    AUTOSWEEP_DESTINATION: DEST, AUTOSWEEP_FACTORY: FACTORY,
    AUTOSWEEP_RELAYER_PRIVATE_KEY: RELAYER_KEY,
  };
  // No key must never mean an unauthenticated gas-spending API.
  assert.throws(() => loadConfig(base), /AUTOSWEEP_API_KEY is required/);
  assert.throws(() => loadConfig({ ...base, AUTOSWEEP_API_KEY: 'short' }), /AUTOSWEEP_API_KEY is required/);
  assert.throws(() => loadConfig({
    ...base, AUTOSWEEP_API_KEY: API_KEY, AUTOSWEEP_MIN_SWEEP_WEI: '-1',
  }), /MIN_SWEEP_WEI/);
  assert.throws(() => loadConfig({
    ...base, AUTOSWEEP_API_KEY: API_KEY, AUTOSWEEP_FORWARDER_INIT_CODE_HASH: INIT_HASH, AUTOSWEEP_RPC_84532: 'not a url',
  }), /must be an http/);
});

test('end to end: predict, payment arrives, deploy + sweep native to destination', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain);
  const address = await relayer.predictAddress(CHAIN, 'order-1');
  assert.equal(address.toLowerCase(), chain.predict(invoiceSalt('order-1')).toLowerCase());

  // Nothing arrived yet: sweep is a no-op, sends nothing.
  let [result] = await relayer.sweepAll([{ externalId: 'order-1', chainId: CHAIN }]);
  assert.equal(result.action, 'skip');

  // Payer pays the predicted address before the forwarder exists.
  chain.native.set(address.toLowerCase(), 50000000000000000n);
  [result] = await relayer.sweepAll([{ externalId: 'order-1', chainId: CHAIN }]);
  assert.equal(result.action, 'swept', JSON.stringify(result));
  assert.equal(result.txs.length, 2, 'deploy + sweep');
  assert.equal(chain.native.get(address.toLowerCase()), 0n);
  assert.equal(chain.native.get(DEST.toLowerCase()), 50000000000000000n);

  // Idempotent: second run skips, destination unchanged.
  [result] = await relayer.sweepAll([{ externalId: 'order-1', chainId: CHAIN }]);
  assert.equal(result.action, 'skip');
  assert.equal(chain.native.get(DEST.toLowerCase()), 50000000000000000n);
});

test('end to end: ERC-20 sweep across a second invoice', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain);
  const address = await relayer.predictAddress(CHAIN, 'order-2');
  chain.token.set(address.toLowerCase(), 25000000n);
  const [result] = await relayer.sweepAll([{ externalId: 'order-2', chainId: CHAIN, token: TOKEN }]);
  assert.equal(result.action, 'swept', JSON.stringify(result));
  assert.equal(chain.token.get(DEST.toLowerCase()), 25000000n);
});

test('factory bound to a different destination, or not deployed, refuses before any sweep', async () => {
  const wrong = makeRelayer(mockChain({ boundDestination: '0x9999999999999999999999999999999999999999' }));
  await assert.rejects(() => wrong.predictAddress(CHAIN, 'order-x'), /bound to/);
  const missing = makeRelayer(mockChain({ factoryDeployed: false }));
  await assert.rejects(() => missing.predictAddress(CHAIN, 'order-x'), /not deployed/);
});

test('wei dust threshold applies to native only, never to token base units', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain, { AUTOSWEEP_MIN_SWEEP_WEI: '1000000000000000000' });
  const tokenAddress = await relayer.predictAddress(CHAIN, 'order-token');
  chain.token.set(tokenAddress.toLowerCase(), 25000000n); // 25 units of a 6-decimal token
  const [tokenResult] = await relayer.sweepAll([{ externalId: 'order-token', chainId: CHAIN, token: TOKEN }]);
  assert.equal(tokenResult.action, 'swept', JSON.stringify(tokenResult));

  const nativeAddress = await relayer.predictAddress(CHAIN, 'order-dust');
  chain.native.set(nativeAddress.toLowerCase(), 50000000000000000n); // below 1 ether threshold
  const [nativeResult] = await relayer.sweepAll([{ externalId: 'order-dust', chainId: CHAIN }]);
  assert.equal(nativeResult.action, 'skip');
});

test('concurrent sweeps on one chain do not collide on nonce', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain);
  for (const id of ['order-a', 'order-b']) {
    const address = await relayer.predictAddress(CHAIN, id);
    chain.native.set(address.toLowerCase(), 10000000000000000n);
  }
  const [a, b] = await Promise.all([
    relayer.sweepAll([{ externalId: 'order-a', chainId: CHAIN }]),
    relayer.sweepAll([{ externalId: 'order-b', chainId: CHAIN }]),
  ]);
  assert.equal(a[0].action, 'swept', JSON.stringify(a));
  assert.equal(b[0].action, 'swept', JSON.stringify(b));
  assert.equal(chain.native.get(DEST.toLowerCase()), 20000000000000000n);
});

test('batch cap reports deferred invoices instead of silently dropping them', async () => {
  const relayer = makeRelayer(mockChain());
  const invoices = Array.from({ length: 65 }, (_, i) => ({ externalId: `order-${i}`, chainId: CHAIN }));
  const results = await relayer.sweepAll(invoices);
  assert.equal(results.length, 65);
  assert.equal(results[64].action, 'deferred');
});

test('invalid token address is an error entry, not a sweep attempt', async () => {
  const relayer = makeRelayer(mockChain());
  const [result] = await relayer.sweepAll([{ externalId: 'order-t', chainId: CHAIN, token: '0x123' }]);
  assert.equal(result.action, 'error');
  assert.match(result.error, /token must be/);
});

test('RPC fetch timeout is configurable and bounds a hung endpoint', async () => {
  const hanging = () => new Promise(() => {});
  const relayer = makeRelayer({ fetchImpl: hanging }, { AUTOSWEEP_RPC_TIMEOUT_MS: '20' });
  await assert.rejects(() => relayer.predictAddress(CHAIN, 'order-slow'), /timed out after 20ms/);
  assert.throws(() => makeRelayer(mockChain(), { AUTOSWEEP_RPC_TIMEOUT_MS: '-5' }), /RPC_TIMEOUT_MS/);
  assert.throws(() => makeRelayer(mockChain(), { AUTOSWEEP_FACTORY_CODE_HASH: '0x123' }), /FACTORY_CODE_HASH/);
});

test('factory code hash proof: matching runtime code passes, mismatch refuses', async () => {
  const codeHash = bytesToHex(keccak256(hexToBytes('0x6000')));
  const ok = makeRelayer(mockChain(), { AUTOSWEEP_FACTORY_CODE_HASH: codeHash });
  assert.ok(await ok.predictAddress(CHAIN, 'order-hash'));
  const bad = makeRelayer(mockChain(), { AUTOSWEEP_FACTORY_CODE_HASH: '0x' + '00'.repeat(32) });
  await assert.rejects(() => bad.predictAddress(CHAIN, 'order-hash'), /bytecode hash mismatch/);
});

test('predict cross-check against local CREATE2 when init-code hash configured', async () => {
  const { predictCreate2Address } = await import('../src/relayer.mjs');
  const initHash = '0x' + 'ab'.repeat(32);
  const chain = mockChain();
  const sel = (sig) => bytesToHex(keccak256(new TextEncoder().encode(sig)).slice(0, 4));
  const matching = async (url, options) => {
    const { method, params } = JSON.parse(options.body);
    if (method === 'eth_call' && params[0].data.startsWith(sel('predict(bytes32)'))) {
      const salt = '0x' + params[0].data.slice(10);
      const local = predictCreate2Address(FACTORY, salt, initHash);
      return {
        ok: true, status: 200,
        json: async () => ({ jsonrpc: '2.0', id: 1, result: '0x' + local.slice(2).padStart(64, '0') }),
      };
    }
    return chain.fetchImpl(url, options);
  };
  const ok = makeRelayer({ fetchImpl: matching }, { AUTOSWEEP_FORWARDER_INIT_CODE_HASH: initHash });
  assert.equal(
    (await ok.predictAddress(CHAIN, 'order-predict')).toLowerCase(),
    predictCreate2Address(FACTORY, invoiceSalt('order-predict'), initHash).toLowerCase(),
  );
  const bad = makeRelayer(mockChain(), { AUTOSWEEP_FORWARDER_INIT_CODE_HASH: '0x' + 'cd'.repeat(32) });
  await assert.rejects(() => bad.predictAddress(CHAIN, 'order-predict'), /local CREATE2/);
});

test('nonce-too-low from a racing instance retries with a fresh nonce', async () => {
  const chain = mockChain();
  let rawSends = 0;
  const racing = async (url, options) => {
    const { method } = JSON.parse(options.body);
    if (method === 'eth_sendRawTransaction' && ++rawSends === 1) {
      return {
        ok: true, status: 200,
        json: async () => ({ jsonrpc: '2.0', id: 1, error: { message: 'nonce too low' } }),
      };
    }
    return chain.fetchImpl(url, options);
  };
  const relayer = makeRelayer({ fetchImpl: racing });
  const address = await relayer.predictAddress(CHAIN, 'order-race');
  chain.native.set(address.toLowerCase(), 10000000000000000n);
  const [result] = await relayer.sweepAll([{ externalId: 'order-race', chainId: CHAIN }]);
  assert.equal(result.action, 'swept', JSON.stringify(result));
  assert.equal(rawSends, 3, 'failed deploy attempt + deploy + collect');
});

test('serial queue runs tasks one at a time in order', async () => {
  const { createSerialQueue } = await import('../src/relayer.mjs');
  const serialise = createSerialQueue();
  const order = [];
  await Promise.all([30, 10, 0].map((delay, i) => serialise(async () => {
    await new Promise((r) => setTimeout(r, delay));
    order.push(i);
  })));
  assert.deepEqual(order, [0, 1, 2]);
});

test('invoice id cannot enter the deposit salt namespace', () => {
  // 'deposit:alice' as an invoice would hash the exact string a
  // deposit customer 'alice' hashes — same salt, same address.
  assert.throws(() => usageSalt('invoice', 'deposit:alice'), /must not start with 'deposit:'/);
  assert.throws(() => invoiceSalt('deposit:alice'), /must not start with 'deposit:'/);
  assert.notEqual(usageSalt('deposit', 'alice'), usageSalt('invoice', 'alice'));
  // Deposit ids themselves are unrestricted.
  assert.equal(usageSalt('deposit', 'deposit:alice'), usageSalt('deposit', 'deposit:alice'));
});

test('failed gas estimate defers without broadcasting', async () => {
  const chain = mockChain({ estimateError: 'rate limited' });
  const relayer = makeRelayer(chain);
  const address = await relayer.predictAddress(CHAIN, 'order-estimate');
  chain.native.set(address.toLowerCase(), 10000000000000000n);
  const [result] = await relayer.sweepAll([{ externalId: 'order-estimate', chainId: CHAIN }]);
  assert.equal(result.action, 'error', JSON.stringify(result));
  assert.match(result.error, /gas estimation failed.*not broadcasting/);
  assert.equal(result.revert, false, 'transient estimate failure must retry, not fail terminally');
  assert.equal(chain.broadcasts.length, 0, 'nothing broadcast on a failed estimate');
});

test('estimate failure from an on-chain failure stays terminal, still no broadcast', async () => {
  const chain = mockChain({ estimateError: 'execution reverted: TransferFailed' });
  const relayer = makeRelayer(chain);
  const address = await relayer.predictAddress(CHAIN, 'order-estimate-revert');
  chain.native.set(address.toLowerCase(), 10000000000000000n);
  const [result] = await relayer.sweepAll([{ externalId: 'order-estimate-revert', chainId: CHAIN }]);
  assert.equal(result.action, 'error', JSON.stringify(result));
  assert.equal(result.revert, true);
  assert.equal(chain.broadcasts.length, 0);
});

test('out-of-gas receipt is retryable, a plain failure receipt is terminal', async () => {
  const sel = (sig) => bytesToHex(keccak256(new TextEncoder().encode(sig)).slice(0, 4));
  const deployData = sel('deploy(bytes32)') + usageSalt('invoice', 'order-oog').slice(2);
  // Mock estimate is 200k; the forwarder-deploy floor makes the
  // limit 450k, and the receipt reports all of it used.
  const oogChain = mockChain({
    receiptOverride: { status: '0x0', gasUsed: '0x' + (450_000).toString(16) },
  });
  await assert.rejects(
    makeRelayer(oogChain).send(CHAIN, FACTORY, deployData),
    (error) => error.oog === true && !error.revert && /ran out of gas/.test(error.message),
  );
  const failChain = mockChain({
    receiptOverride: { status: '0x0', gasUsed: '0x5208' },
  });
  await assert.rejects(
    makeRelayer(failChain).send(CHAIN, FACTORY, deployData),
    (error) => error.revert === true && !error.oog,
  );
});

test('N-AS-02: unverified deposit prediction refuses by default', () => {
  const base = {
    AUTOSWEEP_DESTINATION: DEST, AUTOSWEEP_FACTORY: FACTORY,
    AUTOSWEEP_RELAYER_PRIVATE_KEY: RELAYER_KEY, AUTOSWEEP_API_KEY: API_KEY,
  };
  assert.throws(() => loadConfig(base), /deposit-address verification is required/);
  const optedOut = loadConfig({ ...base, AUTOSWEEP_ALLOW_UNVERIFIED_PREDICT: '1' });
  assert.equal(optedOut.predictVerified, false);
  // Creation code derives the hash from the destination; a hash
  // that disagrees with it refuses.
  const creationCode = '0x60006000';
  const derived = bytesToHex(keccak256(concatBytes(
    hexToBytes(creationCode),
    hexToBytes('0x' + DEST.slice(2).padStart(64, '0')),
  )));
  const fromCode = loadConfig({ ...base, AUTOSWEEP_FORWARDER_CREATION_CODE: creationCode });
  assert.equal(fromCode.forwarderInitCodeHash, derived);
  assert.equal(fromCode.predictVerified, true);
  assert.throws(() => loadConfig({
    ...base,
    AUTOSWEEP_FORWARDER_CREATION_CODE: creationCode,
    AUTOSWEEP_FORWARDER_INIT_CODE_HASH: INIT_HASH,
  }), /does not match creation code/);
});

test('N-AS-06: one unit of dust triggers no deploy by default', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain);
  assert.equal(relayer.config.minSweepWei, 1000000000000000n);
  assert.equal(relayer.config.minSweepTokenUnits, 1000000n);
  const nativeAddress = await relayer.predictAddress(CHAIN, 'dust-native');
  chain.native.set(nativeAddress.toLowerCase(), 1n);
  const [nativeResult] = await relayer.sweepAll([{ externalId: 'dust-native', chainId: CHAIN }]);
  assert.equal(nativeResult.action, 'skip');
  const tokenAddress = await relayer.predictAddress(CHAIN, 'dust-token');
  chain.token.set(tokenAddress.toLowerCase(), 1n);
  const [tokenResult] = await relayer.sweepAll([
    { externalId: 'dust-token', chainId: CHAIN, token: TOKEN },
  ]);
  assert.equal(tokenResult.action, 'skip');
  assert.equal(chain.broadcasts.length, 0, 'no paid deploy for dust');
  // Explicit 0 opts out of the floor.
  const optedOut = makeRelayer(chain, {
    AUTOSWEEP_MIN_SWEEP_WEI: '0', AUTOSWEEP_MIN_SWEEP_TOKEN_UNITS: '0',
  });
  const [swept] = await optedOut.sweepAll([{ externalId: 'dust-native', chainId: CHAIN }]);
  assert.equal(swept.action, 'swept');
});

test('N-AS-04: confirmations lag does not re-send collect for swept money', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain, { AUTOSWEEP_CONFIRMATIONS: '12' });
  const address = await relayer.predictAddress(CHAIN, 'order-confirmed');
  // Confirmed (head-12) balance still shows the payment; the head
  // balance is zero because collect already swept it.
  chain.confirmedNative.set(address.toLowerCase(), 50000000000000000n);
  chain.native.set(address.toLowerCase(), 0n);
  const [result] = await relayer.sweepAll([{ externalId: 'order-confirmed', chainId: CHAIN }]);
  assert.equal(result.action, 'skip-already-swept', JSON.stringify(result));
  assert.equal(chain.broadcasts.length, 0, 'no repeat collect broadcast');
  // Money still at the head sweeps normally.
  chain.native.set(address.toLowerCase(), 50000000000000000n);
  const [swept] = await relayer.sweepAll([{ externalId: 'order-confirmed', chainId: CHAIN }]);
  assert.equal(swept.action, 'swept', JSON.stringify(swept));
});

test('N-AS-05: issued address mismatch refuses instead of stranding silently', async () => {
  const chain = mockChain();
  const relayer = makeRelayer(chain);
  const issued = '0x3333333333333333333333333333333333333333';
  await assert.rejects(
    () => relayer.sweepInvoice({ externalId: 'order-issued', chainId: CHAIN, address: issued }),
    (error) => error.code === 'CONFIG_CHANGED_STRANDED'
      && /NOT swept by this configuration/.test(error.message),
  );
  const predicted = await relayer.predictAddress(CHAIN, 'order-issued');
  const ok = await relayer.sweepInvoice({
    externalId: 'order-issued', chainId: CHAIN, address: predicted,
  });
  assert.equal(ok.action, 'skip', 'matching issued address proceeds');
});

test('N-AS-07: a hung chain does not stall sweeps on other chains', async () => {
  const chain = mockChain();
  const okAddress = chain.predict(invoiceSalt('order-ok'));
  chain.native.set(okAddress.toLowerCase(), 50000000000000000n);
  let okBroadcastAt = null;
  const started = Date.now();
  const fetchImpl = async (url, options) => {
    if (String(url).includes('hung.invalid')) {
      await new Promise((resolve) => setTimeout(resolve, 400));
      throw new Error('hung chain RPC failure');
    }
    const response = await chain.fetchImpl(url, options);
    const { method } = JSON.parse(options.body);
    if (method === 'eth_sendRawTransaction' && okBroadcastAt === null) {
      okBroadcastAt = Date.now() - started;
    }
    return response;
  };
  const relayer = makeRelayer({ fetchImpl }, {
    AUTOSWEEP_RPC_84532: 'https://hung.invalid',
    AUTOSWEEP_RPC_11155111: 'https://ok.invalid',
  });
  const results = await relayer.sweepAll([
    { externalId: 'order-hung', chainId: 84532 },
    { externalId: 'order-ok', chainId: 11155111 },
  ]);
  assert.equal(results[0].action, 'error', JSON.stringify(results[0]));
  assert.equal(results[1].action, 'swept', JSON.stringify(results[1]));
  assert.ok(okBroadcastAt !== null && okBroadcastAt < 300,
    `healthy chain broadcast at ${okBroadcastAt}ms, before the hung chain failed at ~400ms`);
});

test('N-AS-08: rebasing residual dust is swept, a real partial is not', async () => {
  const dustChain = mockChain({ tokenResidual: 2n });
  const dustRelayer = makeRelayer(dustChain);
  const dustAddress = await dustRelayer.predictAddress(CHAIN, 'order-rebase');
  dustChain.token.set(dustAddress.toLowerCase(), 25000000n);
  const [dustResult] = await dustRelayer.sweepAll([
    { externalId: 'order-rebase', chainId: CHAIN, token: TOKEN },
  ]);
  assert.equal(dustResult.action, 'swept', JSON.stringify(dustResult));
  assert.equal(dustResult.residual, '2');

  const partialChain = mockChain({ tokenResidual: 20000000n });
  const partialRelayer = makeRelayer(partialChain);
  const partialAddress = await partialRelayer.predictAddress(CHAIN, 'order-partial');
  partialChain.token.set(partialAddress.toLowerCase(), 25000000n);
  const [partialResult] = await partialRelayer.sweepAll([
    { externalId: 'order-partial', chainId: CHAIN, token: TOKEN },
  ]);
  assert.equal(partialResult.action, 'partial', JSON.stringify(partialResult));
});
