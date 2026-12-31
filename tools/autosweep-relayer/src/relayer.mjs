// Chameleonkit auto-sweep relayer core.
//
// One gas-only key, one immutable collection destination per factory,
// fresh CREATE2 deposit address per invoice. The relayer can only pay
// gas and trigger sweeps; it cannot redirect funds (destination is a
// contract immutable) and it never holds a seed phrase or the
// collection wallet's key. See docs/AUTO-SWEEP.md.
//
// Two operating modes, same core:
// - Stored mode (VPS / home server): invoices persist in a JSON file,
//   a poll loop sweeps automatically.
// - Stateless mode (Vercel free tier): the merchant system holds the
//   invoice list and POSTs it to /sweep; nothing needs local disk.
//   There is no cron sweep in this mode — a cron invocation would
//   have no invoice list — so sweeping is triggered by checkout or
//   an external scheduler hitting /sweep. Hobby is also
//   non-commercial use only — a real merchant deployment belongs on
//   Pro or a VPS.
import { timingSafeEqual } from 'node:crypto';
import {
  bytesToHex, concatBytes, hexToBytes, keccak256, privateKeyToAddress, signTransaction,
} from './crypto.mjs';
import { gasLimitForEstimate, isRevertError } from './schedule.mjs';
import { parseTimeoutMs, withFetchTimeout } from './fetch-timeout.mjs';

export const TESTNETS = {
  11155111: { name: 'Ethereum Sepolia', rpc: 'https://ethereum-sepolia-rpc.publicnode.com' },
  84532: { name: 'Base Sepolia', rpc: 'https://base-sepolia-rpc.publicnode.com' },
  421614: { name: 'Arbitrum Sepolia', rpc: 'https://arbitrum-sepolia-rpc.publicnode.com' },
  11155420: { name: 'Optimism Sepolia', rpc: 'https://optimism-sepolia-rpc.publicnode.com' },
  80002: { name: 'Polygon Amoy', rpc: 'https://polygon-amoy-bor-rpc.publicnode.com' },
  97: { name: 'BNB Chain testnet', rpc: 'https://bsc-testnet-rpc.publicnode.com' },
};

const ADDRESS_RE = /^0x[0-9a-fA-F]{40}$/;
const ZERO = '0x0000000000000000000000000000000000000000';
const BURN = '0x000000000000000000000000000000000000dead';
const selector = (sig) => bytesToHex(keccak256(new TextEncoder().encode(sig)).slice(0, 4));
const padAddress = (a) => a.slice(2).toLowerCase().padStart(64, '0');

/** Same salt derivation as apps/web/src/wallet/autosweep.ts. */
export function invoiceSalt(externalId) {
  return usageSalt('invoice', externalId);
}

/**
 * Invoice and deposit addresses use separate salt namespaces, so a
 * customer id can never collide with an invoice id. Invoice salts
 * are unchanged from the original derivation. The namespaces only
 * stay separate if invoice ids cannot enter the deposit one: an
 * invoice id of 'deposit:alice' would hash the exact string a
 * deposit customer 'alice' hashes, so such invoice ids are
 * refused (already-issued addresses are unaffected).
 */
export function usageSalt(usage, externalId) {
  if (typeof externalId !== 'string' || externalId.trim() === '') {
    throw new Error('externalId is required');
  }
  if (externalId.length > 128) throw new Error('externalId must be at most 128 characters');
  if (usage !== 'invoice' && usage !== 'deposit') {
    throw new Error("usage must be 'invoice' or 'deposit'");
  }
  if (usage === 'invoice' && externalId.startsWith('deposit:')) {
    throw new Error("invoice externalId must not start with 'deposit:' (reserved for deposit addresses)");
  }
  const text = usage === 'deposit'
    ? `chameleonkit-autosweep:deposit:${externalId}`
    : `chameleonkit-autosweep:${externalId}`;
  return bytesToHex(keccak256(new TextEncoder().encode(text)));
}

export function isEvmAddress(value) {
  return typeof value === 'string' && ADDRESS_RE.test(value)
    && ![ZERO, BURN].includes(value.toLowerCase())
    && hasValidEip55Checksum(value);
}

/**
 * EIP-55 checksum check, mirroring apps/web/src/wallet/autosweep.ts.
 * Mixed-case addresses encode a checksum in their casing and a bad
 * one is refused; all-lower/all-upper encode none and pass as-is.
 */
export function hasValidEip55Checksum(value) {
  if (typeof value !== 'string' || !ADDRESS_RE.test(value)) return false;
  const hex = value.slice(2);
  if (hex === hex.toLowerCase() || hex === hex.toUpperCase()) return true;
  const lower = hex.toLowerCase();
  const hash = bytesToHex(keccak256(new TextEncoder().encode(lower))).slice(2);
  for (let i = 0; i < 40; i++) {
    const ch = lower[i];
    if (ch >= 'a' && ch <= 'f') {
      const expected = parseInt(hash[i], 16) >= 8 ? ch.toUpperCase() : ch;
      if (hex[i] !== expected) return false;
    }
  }
  return true;
}

/** Constant-time API-key check. An unset key never authenticates. */
export function apiKeyMatches(configured, presented) {
  if (!configured || typeof presented !== 'string') return false;
  const a = Buffer.from(configured);
  const b = Buffer.from(presented);
  return a.length === b.length && timingSafeEqual(a, b);
}

export function loadConfig(env = process.env) {
  const destination = env.AUTOSWEEP_DESTINATION ?? '';
  const factory = env.AUTOSWEEP_FACTORY ?? '';
  const privateKey = env.AUTOSWEEP_RELAYER_PRIVATE_KEY ?? '';
  for (const [field, value] of [['AUTOSWEEP_DESTINATION', destination], ['AUTOSWEEP_FACTORY', factory]]) {
    if (!ADDRESS_RE.test(value)) throw new Error(`${field} must be an EVM address`);
    if ([ZERO, BURN].includes(value.toLowerCase())) throw new Error(`${field} must not be zero/burn`);
    if (!hasValidEip55Checksum(value)) {
      throw new Error(`${field} has an invalid EIP-55 checksum; re-copy the address`);
    }
  }
  if (!/^0x[0-9a-fA-F]{64}$/.test(privateKey)) {
    throw new Error('AUTOSWEEP_RELAYER_PRIVATE_KEY must be a 32-byte hex gas-only key');
  }
  const relayer = privateKeyToAddress(privateKey);
  if (relayer.toLowerCase() === destination.toLowerCase()) {
    throw new Error('relayer must differ from destination: the gas key must never be the collection wallet');
  }
  if (relayer.toLowerCase() === factory.toLowerCase() || destination.toLowerCase() === factory.toLowerCase()) {
    throw new Error('destination, factory and relayer must all differ');
  }
  // The API can spend the relayer's gas (deploy + sweep), so it must
  // never run unauthenticated: a missing key is a startup error, not
  // an open endpoint.
  const apiKey = env.AUTOSWEEP_API_KEY ?? '';
  if (apiKey.length < 16) {
    throw new Error('AUTOSWEEP_API_KEY is required (at least 16 characters; use a long random value)');
  }
  // Dust floors default ON: one wei / one token base unit must
  // never trigger a paid deploy + collect. 0.001 native coin and
  // 1,000,000 token base units (1 whole 6-decimal stablecoin) are
  // the defaults; setting a variable to 0 explicitly opts out.
  const minSweepWeiRaw = env.AUTOSWEEP_MIN_SWEEP_WEI ?? '1000000000000000';
  if (!/^(0|[1-9][0-9]*)$/.test(minSweepWeiRaw)) {
    throw new Error('AUTOSWEEP_MIN_SWEEP_WEI must be a non-negative integer (wei)');
  }
  const factoryBytecode = env.AUTOSWEEP_FACTORY_BYTECODE ?? '';
  if (factoryBytecode && (!/^0x[0-9a-fA-F]+$/.test(factoryBytecode) || factoryBytecode.length % 2 !== 0)) {
    throw new Error('AUTOSWEEP_FACTORY_BYTECODE must be even-length hex');
  }
  const factoryCodeHash = env.AUTOSWEEP_FACTORY_CODE_HASH ?? '';
  if (factoryCodeHash && !/^0x[0-9a-fA-F]{64}$/.test(factoryCodeHash)) {
    throw new Error('AUTOSWEEP_FACTORY_CODE_HASH must be 32 bytes hex (keccak256 of deployed factory runtime code)');
  }
  // Deposit-address proof, required by default: the address shown
  // to a payer must not rest on one RPC answer. Supplying the
  // forwarder creation code lets the relayer derive the init-code
  // hash from the configured destination and cross-check every
  // factory predict() against local CREATE2; supplying the hash
  // directly does the same. Both together must agree. The only
  // way to run without the proof is the explicit opt-out below —
  // a lying or broken RPC could otherwise hand payers an address
  // no forwarder can ever occupy, stranding their payment.
  const forwarderCreationCode = env.AUTOSWEEP_FORWARDER_CREATION_CODE ?? '';
  if (forwarderCreationCode && !/^0x([0-9a-fA-F]{2})+$/.test(forwarderCreationCode)) {
    throw new Error('AUTOSWEEP_FORWARDER_CREATION_CODE must be even-length hex');
  }
  let forwarderInitCodeHash = env.AUTOSWEEP_FORWARDER_INIT_CODE_HASH ?? '';
  if (forwarderInitCodeHash && !/^0x[0-9a-fA-F]{64}$/.test(forwarderInitCodeHash)) {
    throw new Error('AUTOSWEEP_FORWARDER_INIT_CODE_HASH must be 32 bytes hex');
  }
  if (forwarderCreationCode) {
    const derived = bytesToHex(keccak256(concatBytes(
      hexToBytes(forwarderCreationCode),
      hexToBytes('0x' + destination.slice(2).toLowerCase().padStart(64, '0')),
    )));
    if (forwarderInitCodeHash
      && forwarderInitCodeHash.toLowerCase() !== derived.toLowerCase()) {
      throw new Error('AUTOSWEEP_FORWARDER_INIT_CODE_HASH does not match creation code + destination; refusing unverified deposit addresses');
    }
    forwarderInitCodeHash = derived;
  }
  const allowUnverifiedPredict = env.AUTOSWEEP_ALLOW_UNVERIFIED_PREDICT === '1';
  if (!forwarderInitCodeHash && !allowUnverifiedPredict) {
    throw new Error('deposit-address verification is required: set AUTOSWEEP_FORWARDER_CREATION_CODE (ChameleonkitForwarder creation bytecode from your compile) or AUTOSWEEP_FORWARDER_INIT_CODE_HASH so predict() is cross-checked against local CREATE2 before any payer sees an address; AUTOSWEEP_ALLOW_UNVERIFIED_PREDICT=1 opts out and trusts one RPC answer');
  }
  const rpcTimeoutMs = parseTimeoutMs('AUTOSWEEP_RPC_TIMEOUT_MS', env.AUTOSWEEP_RPC_TIMEOUT_MS);
  const checkRpc = (chainId, rpc) => {
    let url;
    try { url = new URL(rpc); } catch { throw new Error(`AUTOSWEEP_RPC_${chainId} must be an http(s) URL`); }
    if (url.protocol !== 'https:' && url.protocol !== 'http:') {
      throw new Error(`AUTOSWEEP_RPC_${chainId} must be an http(s) URL`);
    }
    return rpc;
  };
  // All supported networks at once; RPC overrides per chain:
  // AUTOSWEEP_RPC_84532=https://…  Mainnet chains can be added the same
  // way only with the unaudited acknowledgement (contracts unaudited).
  const chains = {};
  for (const [chainId, info] of Object.entries(TESTNETS)) {
    chains[chainId] = { ...info, rpc: checkRpc(chainId, env[`AUTOSWEEP_RPC_${chainId}`] ?? info.rpc) };
  }
  for (const key of Object.keys(env)) {
    const match = key.match(/^AUTOSWEEP_RPC_(\d+)$/);
    if (match && !chains[match[1]]) {
      if (Number(match[1]) <= 0) throw new Error(`chain id in ${key} must be positive`);
      if (env.AUTOSWEEP_ACKNOWLEDGE_UNAUDITED_MAINNET !== '1') {
        throw new Error(`chain ${match[1]} is not a supported testnet; mainnet refused without AUTOSWEEP_ACKNOWLEDGE_UNAUDITED_MAINNET=1 after your own audit`);
      }
      chains[match[1]] = { name: `chain ${match[1]}`, rpc: checkRpc(match[1], env[key]) };
    }
  }
  const nonNegativeInt = (name, raw) => {
    if (!/^(0|[1-9][0-9]*)$/.test(raw)) throw new Error(`${name} must be a non-negative integer`);
    return BigInt(raw);
  };
  // Per-chain auto-collect switch: a disabled chain keeps its
  // schedules but the relayer spends no gas deploying or sweeping
  // there; the merchant sweeps manually with the arguments the API
  // exposes. Re-enabling expedites pending schedules (server).
  const disabledChains = new Set(
    (env.AUTOSWEEP_DISABLED_CHAINS ?? '')
      .split(',').map((s) => s.trim()).filter(Boolean).map((s) => {
        if (/^[0-9]+$/.test(s)) return Number(s);
        if (/^tron-(nile|mainnet)$/.test(s)) return s;
        throw new Error('AUTOSWEEP_DISABLED_CHAINS must be comma-separated chain ids (or tron-nile/tron-mainnet)');
      }),
  );
  const collectDelayMs = Number(env.AUTOSWEEP_COLLECT_DELAY_MS ?? 60 * 60 * 1000);
  if (!Number.isFinite(collectDelayMs) || collectDelayMs < 0) {
    throw new Error('AUTOSWEEP_COLLECT_DELAY_MS must be a non-negative number');
  }
  const tronCollectDelayMs = Number(env.AUTOSWEEP_TRON_COLLECT_DELAY_MS ?? 360 * 60 * 1000);
  if (!Number.isFinite(tronCollectDelayMs) || tronCollectDelayMs < 0) {
    throw new Error('AUTOSWEEP_TRON_COLLECT_DELAY_MS must be a non-negative number');
  }
  const confirmations = Number(env.AUTOSWEEP_CONFIRMATIONS ?? 0);
  if (!Number.isInteger(confirmations) || confirmations < 0) {
    throw new Error('AUTOSWEEP_CONFIRMATIONS must be a non-negative integer');
  }
  return {
    destination, factory, privateKey, relayer, chains,
    apiKey,
    minSweepWei: BigInt(minSweepWeiRaw),
    minSweepTokenUnits: nonNegativeInt(
      'AUTOSWEEP_MIN_SWEEP_TOKEN_UNITS', env.AUTOSWEEP_MIN_SWEEP_TOKEN_UNITS ?? '1000000',
    ),
    minWorthMicroUsd: nonNegativeInt(
      'AUTOSWEEP_MIN_WORTH_MICRO_USD', env.AUTOSWEEP_MIN_WORTH_MICRO_USD ?? '0',
    ),
    factoryBytecode,
    factoryCodeHash: factoryCodeHash.toLowerCase(),
    forwarderInitCodeHash: forwarderInitCodeHash.toLowerCase(),
    predictVerified: Boolean(forwarderInitCodeHash),
    rpcTimeoutMs,
    disabledChains,
    collectDelayMs,
    tronCollectDelayMs,
    confirmations,
    predeployNative: env.AUTOSWEEP_PREDEPLOY_NATIVE === '1',
  };
}

export class Rpc {
  constructor(url, fetchImpl = fetch, timeoutMs = undefined) {
    this.url = url;
    this.fetch = fetchImpl;
    this.timeoutMs = timeoutMs;
    this.id = 0;
  }
  async call(method, params = []) {
    return withFetchTimeout(this.timeoutMs, `RPC ${method}`, async (signal) => {
      const response = await this.fetch(this.url, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ jsonrpc: '2.0', id: ++this.id, method, params }),
        signal,
      });
      if (!response.ok) throw new Error(`RPC HTTP ${response.status} for ${method}`);
      const body = await response.json();
      if (body.error) throw new Error(`RPC ${method}: ${body.error.message ?? 'error'}`);
      return body.result;
    });
  }
}

/** Local EIP-1014 prediction, for cross-checking factory predict(). */
export function predictCreate2Address(factory, salt, initCodeHash) {
  const payload = new Uint8Array(1 + 20 + 32 + 32);
  payload[0] = 0xff;
  payload.set(hexToBytes(factory), 1);
  payload.set(hexToBytes(salt), 21);
  payload.set(hexToBytes(initCodeHash), 53);
  return bytesToHex(keccak256(payload).slice(12));
}

/**
 * Serialise async work in this process. Used by the stateless
 * entry so concurrent invocations landing on one warm instance
 * cannot interleave sweeps; it cannot coordinate across instances
 * (see README: one instance per gas key, or one key per instance).
 */
export function createSerialQueue() {
  let queue = Promise.resolve();
  return (task) => {
    const run = queue.then(task);
    queue = run.catch(() => {});
    return run;
  };
}

export class Relayer {
  constructor(config, { fetchImpl = fetch } = {}) {
    this.config = config;
    this.rpcs = new Map(
      Object.entries(config.chains).map(([chainId, info]) => [Number(chainId), new Rpc(info.rpc, fetchImpl, config.rpcTimeoutMs)]),
    );
    this.verifiedFactories = new Set();
    this.sendQueues = new Map();
    this.disabledChains = new Set(config.disabledChains ?? []);
  }

  isChainEnabled(chainId) {
    return !this.disabledChains.has(Number(chainId));
  }

  setChainEnabled(chainId, enabled) {
    if (enabled) this.disabledChains.delete(Number(chainId));
    else this.disabledChains.add(Number(chainId));
    return this.isChainEnabled(chainId);
  }

  rpc(chainId) {
    const rpc = this.rpcs.get(Number(chainId));
    if (!rpc) throw new Error(`unsupported chain ${chainId}; configured: ${[...this.rpcs.keys()].join(', ')}`);
    return rpc;
  }

  /**
   * The configured factory must exist on this chain and be bound to
   * the configured destination. Without this, a factory deployed for
   * a different collection wallet (or missing on one of the networks)
   * would silently sweep somewhere other than AUTOSWEEP_DESTINATION,
   * or predict garbage addresses from an empty eth_call result.
   * Note: destination() matching is a consistency check, not proof
   * the bytecode is ChameleonkitForwarderFactory — verify the deployed code
   * against contracts/autosweep/ChameleonkitForwarder.sol before funding.
   */
  async verifyFactory(chainId) {
    const id = Number(chainId);
    if (this.verifiedFactories.has(id)) return;
    const rpc = this.rpc(chainId);
    const code = await rpc.call('eth_getCode', [this.config.factory, 'latest']);
    if (!code || code === '0x') {
      throw new Error(`factory ${this.config.factory} is not deployed on chain ${id}; deploy it there first`);
    }
    await this.verifyCodeHash(chainId, this.config.factory, code);
    const bound = await this.contractDestination(chainId, this.config.factory);
    if (bound.toLowerCase() !== this.config.destination.toLowerCase()) {
      throw new Error(`factory on chain ${id} is bound to ${bound}, not AUTOSWEEP_DESTINATION; refusing to sweep`);
    }
    this.verifiedFactories.add(id);
  }

  /**
   * Optional bytecode proof: when AUTOSWEEP_FACTORY_CODE_HASH is
   * set, the deployed runtime code must hash to it exactly.
   * destination() alone only proves some contract answers with
   * the right address; the hash pins which contract it is.
   */
  async verifyCodeHash(chainId, contract, knownCode = null) {
    const expected = this.config.factoryCodeHash;
    if (!expected) return;
    const code = knownCode ?? await this.rpc(chainId).call('eth_getCode', [contract, 'latest']);
    if (!code || code === '0x' || !/^0x([0-9a-fA-F]{2})+$/.test(code)) {
      throw new Error(`cannot verify factory bytecode at ${contract} on chain ${chainId}: no code returned`);
    }
    const actual = bytesToHex(keccak256(hexToBytes(code)));
    if (actual.toLowerCase() !== expected.toLowerCase()) {
      throw new Error(`factory bytecode hash mismatch on chain ${chainId}: deployed ${actual}, expected AUTOSWEEP_FACTORY_CODE_HASH; refusing`);
    }
  }

  async contractDestination(chainId, contract) {
    const result = await this.rpc(chainId).call('eth_call', [
      { to: contract, data: selector('destination()') }, 'latest',
    ]);
    if (!/^0x[0-9a-fA-F]{64}$/.test(result ?? '')) {
      throw new Error(`destination() call to ${contract} on chain ${chainId} returned no address`);
    }
    return '0x' + result.slice(-40);
  }

  /** Deposit address for an invoice/deposit, before the forwarder exists. */
  async predictAddress(chainId, externalId, usage = 'invoice') {
    await this.verifyFactory(chainId);
    const data = selector('predict(bytes32)') + usageSalt(usage, externalId).slice(2);
    const result = await this.rpc(chainId).call('eth_call', [{ to: this.config.factory, data }, 'latest']);
    if (!/^0x[0-9a-fA-F]{64}$/.test(result ?? '')) {
      throw new Error(`predict() on chain ${chainId} returned no address; is the factory deployed there?`);
    }
    const predicted = '0x' + result.slice(-40);
    // Predict consistency proof (required by default at config
    // load): the factory's answer must equal the local CREATE2
    // computation for this salt, so one RPC answer alone never
    // decides the address a payer is told to pay.
    if (this.config.forwarderInitCodeHash) {
      const local = predictCreate2Address(
        this.config.factory, usageSalt(usage, externalId), this.config.forwarderInitCodeHash,
      );
      if (local.toLowerCase() !== predicted.toLowerCase()) {
        throw new Error(`predict() on chain ${chainId} returned ${predicted}, local CREATE2 gives ${local}; refusing unverified address`);
      }
    }
    return predicted;
  }

  async confirmedBlockTag(chainId) {
    const confirmations = this.config.confirmations ?? 0;
    if (!confirmations) return 'latest';
    const head = BigInt(await this.rpc(chainId).call('eth_blockNumber', []));
    const target = head - BigInt(confirmations);
    return target < 0n ? '0x0' : `0x${target.toString(16)}`;
  }

  async balanceOf(chainId, address, token, { confirmed = false } = {}) {
    const blockTag = confirmed ? await this.confirmedBlockTag(chainId) : 'latest';
    if (!token) {
      return BigInt(await this.rpc(chainId).call('eth_getBalance', [address, blockTag]));
    }
    const data = selector('balanceOf(address)') + padAddress(address);
    const result = await this.rpc(chainId).call('eth_call', [{ to: token, data }, blockTag]);
    if (!/^0x[0-9a-fA-F]+$/.test(result ?? '')) {
      throw new Error(`balanceOf() for token ${token} on chain ${chainId} returned no value; is it an ERC-20 there?`);
    }
    return BigInt(result);
  }

  async relayerBalance(chainId) {
    return BigInt(await this.rpc(chainId).call(
      'eth_getBalance', [this.config.relayer, 'latest'],
    ));
  }

  async isDeployed(chainId, address) {
    const code = await this.rpc(chainId).call('eth_getCode', [address, 'latest']);
    return Boolean(code && code !== '0x');
  }

  /**
   * Deploy the forwarder now (idempotent). Used to pre-deploy EVM
   * native forwarders before the address is shown when the
   * operator opts in. Payment detection in this relayer is
   * balance polling either way — it does not subscribe to the
   * forwarder's NativeReceived log (that event exists for
   * external indexers); token and Tron forwarders deploy at
   * sweep time. Returns the address, the deploy transaction
   * (null if already deployed) and any native balance paid in
   * before deployment, which the caller schedules for immediate
   * collection.
   */
  async ensureDeployed(chainId, externalId, usage = 'invoice') {
    if (!this.isChainEnabled(chainId)) {
      throw new Error(`auto-collect disabled for chain ${chainId}; not deploying`);
    }
    const address = await this.predictAddress(chainId, externalId, usage);
    if (await this.isDeployed(chainId, address)) {
      return { address, tx: null, initialNativeBalance: (await this.balanceOf(chainId, address, null)).toString() };
    }
    const deployData = selector('deploy(bytes32)') + usageSalt(usage, externalId).slice(2);
    const { hash } = await this.send(chainId, this.config.factory, deployData);
    return {
      address,
      tx: hash,
      initialNativeBalance: (await this.balanceOf(chainId, address, null)).toString(),
    };
  }

  /**
   * Everything a merchant's own wallet needs to deploy and sweep
   * manually when auto-collect is disabled on a chain: all public
   * on-chain data, no derivation left to the caller.
   */
  async manualArgs(chainId, externalId, { usage = 'invoice', token = null } = {}) {
    const address = await this.predictAddress(chainId, externalId, usage);
    const tokenAddress = token ?? ZERO;
    return {
      externalId,
      usage,
      chainId: Number(chainId),
      address,
      factory: this.config.factory,
      destination: this.config.destination,
      salt: usageSalt(usage, externalId),
      token: tokenAddress,
      isDeployed: await this.isDeployed(chainId, address),
      balance: (await this.balanceOf(chainId, address, token)).toString(),
      deployCalldata: selector('deploy(bytes32)') + usageSalt(usage, externalId).slice(2),
      collectCalldata: selector('collect(address)') + padAddress(tokenAddress),
      autoCollectEnabled: this.isChainEnabled(chainId),
    };
  }

  /**
   * Sends on one chain are serialised: two concurrent sweeps would
   * otherwise read the same pending nonce and one transaction would
   * replace or collide with the other. (Across separate processes /
   * serverless instances this cannot help — run one relayer per key.)
   */
  send(chainId, to, data, value = 0n) {
    const id = Number(chainId);
    const prior = this.sendQueues.get(id) ?? Promise.resolve();
    const run = prior.then(() => this.sendNow(chainId, to, data, value));
    this.sendQueues.set(id, run.catch(() => {}));
    return run;
  }

  async sendNow(chainId, to, data, value = 0n) {
    // Bounded nonce-race retry: if another instance sharing this
    // gas key (stateless deployments scale out) consumed the nonce
    // first, re-read the pending nonce and re-sign instead of
    // failing the sweep. Deploy/collect are idempotent, so a
    // duplicate trigger wastes gas at most. This mitigates, not
    // eliminates, multi-instance races — see README.
    for (let attempt = 0; ; attempt++) {
      try {
        return await this.sendOnce(chainId, to, data, value);
      } catch (error) {
        const nonceRace = /nonce too low|invalid nonce|nonce.*already used/i
          .test(String(error.message ?? error));
        if (!nonceRace || attempt >= 2) throw error;
      }
    }
  }

  async sendOnce(chainId, to, data, value = 0n) {
    const rpc = this.rpc(chainId);
    const from = this.config.relayer;
    const [nonceHex, gasPriceHex] = await Promise.all([
      rpc.call('eth_getTransactionCount', [from, 'pending']),
      rpc.call('eth_gasPrice', []),
    ]);
    const gasPrice = BigInt(gasPriceHex);
    const tx = {
      chainId: Number(chainId),
      nonce: BigInt(nonceHex),
      // Headroom over the current gas price; the relayer only ever
      // pays for deploy/sweep calls, so overpaying slightly beats a
      // stuck sweep. Unused headroom is refunded by the protocol.
      maxPriorityFeePerGas: gasPrice / 10n + 1n,
      maxFeePerGas: gasPrice * 2n + 1n,
      to, data, value,
    };
    // Buffered estimate with a per-kind floor/ceiling. A failed
    // estimate must never become a blind broadcast: the old static
    // fallback (120k) under-gassed a forwarder deploy (~383k), so a
    // transient RPC error burnt gas and marked the invoice
    // terminally failed. Defer instead — a non-revert error backs
    // off and retries in stored mode; an estimate that fails
    // because the call itself would fail on-chain stays terminal,
    // just without burning gas to prove it.
    const kind = to === null
      ? 'factory-deploy'
      : (typeof data === 'string' && data.startsWith(selector('deploy(bytes32)'))
        ? 'forwarder-deploy'
        : 'sweep');
    let estimate;
    try {
      estimate = BigInt(await rpc.call('eth_estimateGas', [{
        from, to: to ?? undefined, data,
        value: '0x' + value.toString(16),
      }]));
    } catch (cause) {
      const error = new Error(
        `gas estimation failed for ${kind}; not broadcasting: ${cause.message ?? cause}`,
      );
      if (isRevertError(cause)) error.revert = true;
      throw error;
    }
    tx.gasLimit = gasLimitForEstimate(estimate, kind);
    const raw = signTransaction(this.config.privateKey, tx);
    const hash = await rpc.call('eth_sendRawTransaction', [raw]);
    return { hash, receipt: await this.waitReceipt(chainId, hash, { gasLimit: tx.gasLimit }) };
  }

  async waitReceipt(chainId, hash, { tries = 60, delayMs = 2000, gasLimit = null } = {}) {
    for (let i = 0; i < tries; i++) {
      const receipt = await this.rpc(chainId).call('eth_getTransactionReceipt', [hash]);
      if (receipt) {
        if (receipt.status !== '0x1') {
          // Out-of-gas is not a terminal failure: the call may
          // succeed with a proper limit, so it must back off and
          // retry, never mark the invoice failed for good.
          const gasUsed = receipt.gasUsed != null ? BigInt(receipt.gasUsed) : null;
          if (gasLimit != null && gasUsed != null && gasUsed >= BigInt(gasLimit)) {
            const error = new Error(
              `transaction ${hash} ran out of gas (used ${gasUsed} of ${gasLimit}); will retry`,
            );
            error.oog = true;
            throw error;
          }
          const error = new Error(`transaction ${hash} reverted`);
          error.revert = true;
          throw error;
        }
        return receipt;
      }
      await new Promise((resolve) => setTimeout(resolve, delayMs));
    }
    throw new Error(`transaction ${hash} not mined in time; reconcile before retrying`);
  }

  /**
   * Deploy the factory once per chain. Bytecode is operator-supplied
   * (compile contracts/autosweep/ChameleonkitForwarder.sol; see README) so this
   * service never ships unaudited bytecode it cannot show the source of.
   * The deployed address is deterministic only if the relayer nonce and
   * bytecode match across chains — configure AUTOSWEEP_FACTORY to the
   * result and redeploy per chain as needed.
   */
  async deployFactory(chainId) {
    if (!/^0x[0-9a-fA-F]+$/.test(this.config.factoryBytecode)) {
      throw new Error('AUTOSWEEP_FACTORY_BYTECODE is required to deploy the factory (see README compile step)');
    }
    const data = this.config.factoryBytecode + padAddress(this.config.destination);
    const { hash, receipt } = await this.send(chainId, null, data);
    if (!receipt.contractAddress) throw new Error('factory deployment receipt has no contract address');
    // Operator-supplied bytecode: confirm what landed is bound to the
    // configured destination before anyone configures it as factory.
    await this.verifyCodeHash(chainId, receipt.contractAddress);
    const bound = await this.contractDestination(chainId, receipt.contractAddress);
    if (bound.toLowerCase() !== this.config.destination.toLowerCase()) {
      throw new Error(`deployed factory is bound to ${bound}, not AUTOSWEEP_DESTINATION; do not use it`);
    }
    return { hash, factory: receipt.contractAddress };
  }

  /**
   * Sweep one invoice if it holds anything. Idempotent: an empty
   * forwarder sweeps as a no-op on-chain, and a zero balance here
   * sends nothing at all.
   */
  async sweepInvoice({
    externalId, chainId, token = null, usage = 'invoice', address: expectedAddress = null,
  }) {
    if (token !== null && !isEvmAddress(token)) {
      throw new Error(`token must be an ERC-20 address or null, got ${token}`);
    }
    const address = await this.predictAddress(chainId, externalId, usage);
    // Stranded-funds guard: an address already issued to a payer
    // was derived from the factory/destination configured then.
    // If the operator has since changed either, prediction now
    // lands elsewhere and sweeping the new address would silently
    // leave money at the issued one. Refuse loudly instead; the
    // fix is restoring the previous factory/destination (or
    // sweeping the issued address manually), never a silent skip.
    if (expectedAddress
      && expectedAddress.toLowerCase() !== address.toLowerCase()) {
      const error = new Error(
        `issued deposit address ${expectedAddress} does not match prediction ${address} `
        + `on chain ${chainId}: factory or destination changed since it was issued; `
        + 'funds at the issued address are NOT swept by this configuration — '
        + 'restore the previous AUTOSWEEP_FACTORY/AUTOSWEEP_DESTINATION or sweep it manually',
      );
      error.code = 'CONFIG_CHANGED_STRANDED';
      throw error;
    }
    if (!this.isChainEnabled(chainId)) {
      // Disabled chain: no deploy, no sweep, no gas. The schedule
      // is kept; the merchant can sweep manually (manualArgs).
      return {
        externalId, chainId: Number(chainId), address,
        action: 'skip-disabled',
      };
    }
    const balance = await this.balanceOf(chainId, address, token, { confirmed: true });
    // Dust thresholds are unit-specific: wei for native, token base
    // units for tokens. Comparing wei with a 6-decimal stablecoin
    // balance would silently never sweep it.
    const dust = token
      ? balance < (this.config.minSweepTokenUnits ?? 0n)
      : balance < this.config.minSweepWei;
    if (balance === 0n || dust) {
      return { externalId, chainId: Number(chainId), address, balance: balance.toString(), action: 'skip' };
    }
    // Confirmations idempotency: with AUTOSWEEP_CONFIRMATIONS set
    // the confirmed (head-N) balance still shows money a collect
    // already swept at the head, for N more blocks. Re-sending
    // collect for it burns gas on a no-op every poll. The head
    // balance is the existence check: nothing there means already
    // swept (or swept in a block that may reorg out — then the
    // balance returns and reconciliation reschedules). A smaller
    // head balance still sweeps: collect moves whatever is there.
    if ((this.config.confirmations ?? 0) > 0) {
      const latest = await this.balanceOf(chainId, address, token);
      if (latest === 0n) {
        return {
          externalId, chainId: Number(chainId), address,
          balance: balance.toString(), action: 'skip-already-swept',
        };
      }
    }
    if ((await this.relayerBalance(chainId)) === 0n) {
      return {
        externalId, chainId: Number(chainId), address,
        balance: balance.toString(), action: 'skip-no-gas',
        error: `relayer ${this.config.relayer} has no gas balance on chain ${chainId}`,
      };
    }
    const txs = [];
    if (!(await this.isDeployed(chainId, address))) {
      const deployData = selector('deploy(bytes32)') + usageSalt(usage, externalId).slice(2);
      txs.push((await this.send(chainId, this.config.factory, deployData)).hash);
    }
    // Whatever sits at the predicted address must be bound to the
    // configured destination before gas is spent sweeping it.
    const bound = await this.contractDestination(chainId, address);
    if (bound.toLowerCase() !== this.config.destination.toLowerCase()) {
      throw new Error(`forwarder ${address} on chain ${chainId} is bound to ${bound}, not AUTOSWEEP_DESTINATION; refusing to sweep`);
    }
    // Unified collect(address): zero address sweeps native.
    const sweepData = selector('collect(address)') + padAddress(token ?? ZERO);
    txs.push((await this.send(chainId, address, sweepData)).hash);
    const after = await this.balanceOf(chainId, address, token);
    // Share-based rebasing tokens (stETH-like) can leave a few
    // base units behind: balance is shares converted at a rate,
    // and transferring the full balance rounds the share amount
    // down. That residual is dust, not a partial sweep — calling
    // it partial would re-send collect forever. It stays in the
    // forwarder and sweeps with the next payment. The contract
    // accepts the same bounded residual instead of reverting.
    const residualDust = token !== null && after > 0n
      && (after <= 2n || after < (this.config.minSweepTokenUnits ?? 0n));
    return {
      externalId, chainId: Number(chainId), address,
      balance: balance.toString(), after: after.toString(),
      ...(residualDust ? { residual: after.toString() } : {}),
      action: after === 0n || residualDust ? 'swept' : 'partial', txs,
    };
  }

  /**
   * Sweep a batch across all configured networks. Chains run
   * concurrently — one hung chain (RPC timeouts stacking up)
   * must not stall sweeps on every other network — while items
   * on the same chain stay sequential so nonce order is never
   * raced. One failure never blocks the rest. Batches are capped
   * at 64 per run (gas/time bound); anything beyond the cap is
   * reported as deferred, never silently dropped, so callers can
   * rotate or retry the remainder. Results keep input order.
   */
  async sweepAll(invoices, { deadlineMs = null } = {}) {
    const results = new Array(invoices.length);
    const started = Date.now();
    const byChain = new Map();
    invoices.forEach((invoice, index) => {
      if (index >= 64) {
        results[index] = {
          externalId: invoice.externalId, chainId: Number(invoice.chainId),
          action: 'deferred', error: 'batch cap 64 reached; next run',
        };
        return;
      }
      const key = String(invoice.chainId);
      if (!byChain.has(key)) byChain.set(key, []);
      byChain.get(key).push([index, invoice]);
    });
    await Promise.all([...byChain.values()].map(async (items) => {
      for (const [position, [index, invoice]] of items.entries()) {
        // Cooperative time budget, checked between items on this
        // chain: at least one item per chain always runs, the
        // remainder defers to the next run instead of holding
        // the poll loop hostage on a hung chain.
        if (position > 0 && deadlineMs !== null && Date.now() - started > deadlineMs) {
          results[index] = {
            externalId: invoice.externalId, chainId: Number(invoice.chainId),
            action: 'deferred', error: 'time budget reached; next run',
          };
          continue;
        }
        try {
          results[index] = await this.sweepInvoice(invoice);
        } catch (error) {
          results[index] = {
            externalId: invoice.externalId, chainId: Number(invoice.chainId),
            action: 'error',
            error: String(error.message ?? error),
            revert: Boolean(error.revert) || isRevertError(error),
          };
        }
      }
    }));
    return results;
  }
}

export { hexToBytes };
