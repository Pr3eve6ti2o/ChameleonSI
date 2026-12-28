// Tron auto-sweep relayer: TRX + TRC-20 collection through the
// fixed-destination forwarder in contracts/autosweep/tron/.
//
// Original implementation over the TronGrid HTTP API. The gas-only
// key pays energy/bandwidth and triggers deploy/collect; the
// destination is a contract immutable, verified on-chain before
// gas is spent, exactly as on EVM. Two Tron specifics:
// - CREATE2 prediction is off-chain with a 0x41 preimage byte
//   (TVM), where EVM uses 0xff — an on-chain Solidity predict()
//   would compute the wrong address, so there is none.
// - Energy is checked before broadcast: if staked energy cannot
//   cover the estimated call (plus margin), the sweep defers
//   instead of burning TRX at the fee limit.
import { createHash } from 'node:crypto';
import {
  bytesToHex, hexToBytes, keccak256, privateKeyToAddress, signHash,
} from './crypto.mjs';

const BASE58 = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
const ZERO20 = '0x' + '0'.repeat(40);

function sha256(bytes) {
  return new Uint8Array(createHash('sha256').update(bytes).digest());
}

function base58Decode(value) {
  let num = 0n;
  for (const ch of value) {
    const digit = BASE58.indexOf(ch);
    if (digit < 0) return null;
    num = num * 58n + BigInt(digit);
  }
  let hex = num.toString(16);
  if (hex.length % 2 === 1) hex = `0${hex}`;
  const body = num === 0n ? new Uint8Array(0) : hexToBytes(hex);
  let leading = 0;
  while (leading < value.length && value[leading] === '1') leading += 1;
  const out = new Uint8Array(leading + body.length);
  out.set(body, leading);
  return out;
}

function base58Encode(bytes) {
  let num = 0n;
  for (const b of bytes) num = num * 256n + BigInt(b);
  let encoded = '';
  while (num > 0n) {
    encoded = BASE58[Number(num % 58n)] + encoded;
    num /= 58n;
  }
  let leading = 0;
  while (leading < bytes.length && bytes[leading] === 0) leading += 1;
  return '1'.repeat(leading) + encoded;
}

function tronPayload(address) {
  if (typeof address !== 'string' || address.length !== 34 || !address.startsWith('T')) {
    return null;
  }
  const decoded = base58Decode(address);
  if (!decoded || decoded.length !== 25 || decoded[0] !== 0x41) return null;
  const payload = decoded.slice(0, 21);
  const checksum = sha256(sha256(payload)).slice(0, 4);
  for (let i = 0; i < 4; i++) if (decoded[21 + i] !== checksum[i]) return null;
  return payload;
}

export function isTronAddress(value) {
  return tronPayload(value) !== null;
}

export function tronToHex20(address) {
  const payload = tronPayload(address);
  if (!payload) throw new Error(`not a Tron address: ${address}`);
  return bytesToHex(payload.slice(1));
}

export function hex20ToTronAddress(hex20) {
  const clean = hex20.startsWith('0x') ? hex20.slice(2) : hex20;
  if (!/^[0-9a-fA-F]{40}$/.test(clean)) throw new Error('not a 20-byte hex address');
  const payload = new Uint8Array(21);
  payload[0] = 0x41;
  payload.set(hexToBytes(clean), 1);
  const full = new Uint8Array(25);
  full.set(payload);
  full.set(sha256(sha256(payload)).slice(0, 4), 21);
  return base58Encode(full);
}

export function privateKeyToTronAddress(privateKey) {
  return hex20ToTronAddress(privateKeyToAddress(privateKey));
}

/** Same salt derivation as apps/web/src/wallet/autosweep.ts. */
export function usageSalt(usage, externalId) {
  if (typeof externalId !== 'string' || externalId.trim() === '') {
    throw new Error('externalId is required');
  }
  if (externalId.length > 128) throw new Error('externalId must be at most 128 characters');
  const text = usage === 'deposit'
    ? `bawa-autosweep:deposit:${externalId}`
    : `bawa-autosweep:${externalId}`;
  return bytesToHex(keccak256(new TextEncoder().encode(text)));
}

export function predictTronAddress(factory, salt, initCodeHash) {
  if (!isTronAddress(factory)) throw new Error('factory is not a Tron address');
  for (const [field, value] of [['salt', salt], ['initCodeHash', initCodeHash]]) {
    if (!/^0x[0-9a-fA-F]{64}$/.test(value)) throw new Error(`${field} must be 32 bytes hex`);
  }
  const payload = new Uint8Array(1 + 20 + 32 + 32);
  payload[0] = 0x41;
  payload.set(hexToBytes(tronToHex20(factory)), 1);
  payload.set(hexToBytes(salt), 21);
  payload.set(hexToBytes(initCodeHash), 53);
  return hex20ToTronAddress(bytesToHex(keccak256(payload).slice(12)));
}

const TRON_NETWORKS = {
  nile: 'https://nile.trongrid.io',
  mainnet: 'https://api.trongrid.io',
};

/**
 * Tron is opt-in: no AUTOSWEEP_TRON_* variables means no Tron
 * relayer. Partial configuration is a startup error, never a
 * silent half-configured sweep path.
 */
export function loadTronConfig(env = process.env) {
  const anySet = Object.keys(env).some((k) => k.startsWith('AUTOSWEEP_TRON_'));
  if (!anySet) return null;
  const network = env.AUTOSWEEP_TRON_NETWORK ?? 'nile';
  if (!TRON_NETWORKS[network]) throw new Error('AUTOSWEEP_TRON_NETWORK must be nile or mainnet');
  if (network === 'mainnet' && env.AUTOSWEEP_ACKNOWLEDGE_UNAUDITED_MAINNET !== '1') {
    throw new Error('Tron mainnet auto-sweep refused: contracts are unaudited; set AUTOSWEEP_ACKNOWLEDGE_UNAUDITED_MAINNET=1 only after your own audit and Nile proof');
  }
  const destination = env.AUTOSWEEP_TRON_DESTINATION ?? '';
  const factory = env.AUTOSWEEP_TRON_FACTORY ?? '';
  for (const [field, value] of [
    ['AUTOSWEEP_TRON_DESTINATION', destination],
    ['AUTOSWEEP_TRON_FACTORY', factory],
  ]) {
    if (!isTronAddress(value)) throw new Error(`${field} must be a Tron address`);
  }
  if (destination === factory) throw new Error('Tron destination and factory must differ');
  const initCodeHash = env.AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH ?? '';
  if (!/^0x[0-9a-fA-F]{64}$/.test(initCodeHash)) {
    throw new Error('AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH must be 32 bytes hex (keccak of forwarder creation code + destination argument)');
  }
  const privateKey = env.AUTOSWEEP_TRON_RELAYER_PRIVATE_KEY
    ?? env.AUTOSWEEP_RELAYER_PRIVATE_KEY ?? '';
  if (!/^0x[0-9a-fA-F]{64}$/.test(privateKey)) {
    throw new Error('AUTOSWEEP_TRON_RELAYER_PRIVATE_KEY (or AUTOSWEEP_RELAYER_PRIVATE_KEY) must be a 32-byte hex gas-only key');
  }
  const relayer = privateKeyToTronAddress(privateKey);
  if (relayer === destination) {
    throw new Error('Tron relayer must differ from destination: the gas key must never be the collection wallet');
  }
  if (relayer === factory) throw new Error('Tron relayer must differ from factory');
  const feeLimitRaw = env.AUTOSWEEP_TRON_FEE_LIMIT_SUN ?? '20000000';
  if (!/^(0|[1-9][0-9]*)$/.test(feeLimitRaw)) {
    throw new Error('AUTOSWEEP_TRON_FEE_LIMIT_SUN must be a non-negative integer (sun)');
  }
  const minSweepSunRaw = env.AUTOSWEEP_TRON_MIN_SWEEP_SUN ?? '0';
  if (!/^(0|[1-9][0-9]*)$/.test(minSweepSunRaw)) {
    throw new Error('AUTOSWEEP_TRON_MIN_SWEEP_SUN must be a non-negative integer (sun)');
  }
  const apiUrl = (env.AUTOSWEEP_TRON_API_URL ?? TRON_NETWORKS[network]).replace(/\/$/, '');
  let parsed;
  try { parsed = new URL(apiUrl); } catch { throw new Error('AUTOSWEEP_TRON_API_URL must be an http(s) URL'); }
  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
    throw new Error('AUTOSWEEP_TRON_API_URL must be an http(s) URL');
  }
  return {
    network,
    apiUrl,
    apiKey: env.AUTOSWEEP_TRON_API_KEY ?? '',
    destination,
    factory,
    initCodeHash,
    privateKey,
    relayer,
    feeLimitSun: Number(feeLimitRaw),
    minSweepSun: BigInt(minSweepSunRaw),
  };
}

const padHex20 = (hex20) => hex20.slice(2).toLowerCase().padStart(64, '0');

export class TronRelayer {
  constructor(config, { fetchImpl = fetch, confirmDelayMs = 3000, confirmTries = 40 } = {}) {
    this.config = config;
    this.fetch = fetchImpl;
    this.confirmDelayMs = confirmDelayMs;
    this.confirmTries = confirmTries;
    this.verifiedFactory = false;
    this.sendQueue = Promise.resolve();
  }

  async api(path, body) {
    const headers = { 'content-type': 'application/json' };
    if (this.config.apiKey) headers['TRON-PRO-API-KEY'] = this.config.apiKey;
    const response = await this.fetch(`${this.config.apiUrl}${path}`, {
      method: 'POST',
      headers,
      body: JSON.stringify(body),
    });
    if (!response.ok) throw new Error(`Tron API HTTP ${response.status} for ${path}`);
    return response.json();
  }

  predictAddress(externalId, usage = 'invoice') {
    return predictTronAddress(
      this.config.factory,
      usageSalt(usage, externalId),
      this.config.initCodeHash,
    );
  }

  async balanceOf(address, token = null) {
    if (!token) {
      const account = await this.api('/wallet/getaccount', { address, visible: true });
      return BigInt(account.balance ?? 0);
    }
    const result = await this.constantCall(token, 'balanceOf(address)', padHex20(tronToHex20(address)));
    const raw = result.constant_result?.[0];
    if (!raw) throw new Error(`balanceOf() for token ${token} returned no value; is it a TRC-20 there?`);
    return BigInt(`0x${raw}`);
  }

  async isDeployed(address) {
    const contract = await this.api('/wallet/getcontract', { value: address, visible: true });
    return Boolean(contract && (contract.bytecode || contract.contract_address));
  }

  async constantCall(contract, functionSelector, parameter = '') {
    const result = await this.api('/wallet/triggerconstantcontract', {
      owner_address: this.config.relayer,
      contract_address: contract,
      function_selector: functionSelector,
      parameter,
      visible: true,
    });
    if (result.result?.result !== true) {
      const code = result.result?.code ?? '';
      const message = result.result?.message ?? 'constant call failed';
      const error = new Error(`Tron constant call ${functionSelector} failed: ${code} ${message}`);
      // CONTRACT_EXE_ERROR means the call itself reverts; waiting
      // will not change that. Other codes are treated as transient.
      error.revert = code === 'CONTRACT_EXE_ERROR';
      throw error;
    }
    return result;
  }

  async contractDestination(contract) {
    const result = await this.constantCall(contract, 'destination()');
    const raw = result.constant_result?.[0];
    if (!raw || raw.length < 40) {
      throw new Error(`destination() call to ${contract} returned no address`);
    }
    return hex20ToTronAddress(`0x${raw.slice(-40)}`);
  }

  async verifyFactory() {
    if (this.verifiedFactory) return;
    if (!(await this.isDeployed(this.config.factory))) {
      throw new Error(`Tron factory ${this.config.factory} is not deployed on ${this.config.network}; deploy it there first`);
    }
    const bound = await this.contractDestination(this.config.factory);
    if (bound !== this.config.destination) {
      throw new Error(`Tron factory is bound to ${bound}, not AUTOSWEEP_TRON_DESTINATION; refusing to sweep`);
    }
    this.verifiedFactory = true;
  }

  async availableEnergy() {
    const resource = await this.api('/wallet/getaccountresource', {
      address: this.config.relayer, visible: true,
    });
    const limit = Number(resource.EnergyLimit ?? 0);
    const used = Number(resource.EnergyUsed ?? 0);
    return Math.max(limit - used, 0);
  }

  sendContract(contract, functionSelector, parameter = '') {
    const run = this.sendQueue.then(
      () => this.sendContractNow(contract, functionSelector, parameter),
    );
    this.sendQueue = run.catch(() => {});
    return run;
  }

  async sendContractNow(contract, functionSelector, parameter) {
    // Estimate first, and refuse to broadcast when staked energy
    // cannot cover the call: the alternative is burning TRX up to
    // the fee limit for a sweep that can wait for energy.
    const estimate = await this.constantCall(contract, functionSelector, parameter);
    const estimated = Number(estimate.energy_used ?? estimate.energy_required ?? 0);
    if (estimated > 0) {
      const required = Math.ceil(estimated * 1.2);
      const available = await this.availableEnergy();
      if (available < required) {
        const error = new Error(
          `Tron energy insufficient: required=${required} available=${available}; stake TRX for energy or wait`,
        );
        error.code = 'ENERGY_INSUFFICIENT';
        throw error;
      }
    }
    const built = await this.api('/wallet/triggersmartcontract', {
      owner_address: this.config.relayer,
      contract_address: contract,
      function_selector: functionSelector,
      parameter,
      fee_limit: this.config.feeLimitSun,
      call_value: 0,
      visible: true,
    });
    if (built.result?.result !== true || !built.transaction?.txID) {
      throw new Error(`Tron trigger ${functionSelector} failed: ${built.result?.message ?? 'no transaction'}`);
    }
    const tx = built.transaction;
    const { r, s, recovery } = signHash(this.config.privateKey, hexToBytes(tx.txID));
    const signature = r.toString(16).padStart(64, '0')
      + s.toString(16).padStart(64, '0')
      + (recovery + 27).toString(16).padStart(2, '0');
    const broadcast = await this.api('/wallet/broadcasttransaction', {
      ...tx,
      signature: [signature],
    });
    if (broadcast.result !== true) {
      throw new Error(`Tron broadcast failed: ${broadcast.message ?? broadcast.code ?? 'unknown'}`);
    }
    await this.waitConfirmed(tx.txID);
    return tx.txID;
  }

  async waitConfirmed(txID) {
    for (let i = 0; i < this.confirmTries; i++) {
      const info = await this.api('/wallet/gettransactioninfobyid', { value: txID });
      const result = info.receipt?.result;
      if (result === 'SUCCESS') return info;
      if (result && result !== 'SUCCESS') {
        const error = new Error(`Tron transaction ${txID} reverted (${result})`);
        error.revert = true;
        throw error;
      }
      if (info.result === 'FAILED') {
        const error = new Error(`Tron transaction ${txID} reverted (FAILED)`);
        error.revert = true;
        throw error;
      }
      if (this.confirmDelayMs > 0) {
        await new Promise((resolve) => setTimeout(resolve, this.confirmDelayMs));
      }
    }
    throw new Error(`Tron transaction ${txID} not confirmed in time; reconcile before retrying`);
  }

  /**
   * Sweep one invoice/deposit if it holds anything. Idempotent:
   * zero balance sends nothing, an existing forwarder is not
   * redeployed, and destination binding is verified before gas.
   */
  async sweepInvoice({ externalId, usage = 'invoice', token = null }) {
    if (token !== null && !isTronAddress(token)) {
      throw new Error(`token must be a TRC-20 address or null, got ${token}`);
    }
    await this.verifyFactory();
    const address = this.predictAddress(externalId, usage);
    const balance = await this.balanceOf(address, token);
    if (balance === 0n || (!token && balance < this.config.minSweepSun)) {
      return {
        externalId, chainId: `tron-${this.config.network}`, address,
        balance: balance.toString(), action: 'skip',
      };
    }
    const txs = [];
    if (!(await this.isDeployed(address))) {
      txs.push(await this.sendContract(
        this.config.factory, 'deploy(bytes32)', usageSalt(usage, externalId).slice(2),
      ));
    }
    const bound = await this.contractDestination(address);
    if (bound !== this.config.destination) {
      throw new Error(`Tron forwarder ${address} is bound to ${bound}, not AUTOSWEEP_TRON_DESTINATION; refusing to sweep`);
    }
    txs.push(await this.sendContract(
      address, 'collect(address)', padHex20(token ? tronToHex20(token) : ZERO20),
    ));
    const after = await this.balanceOf(address, token);
    return {
      externalId, chainId: `tron-${this.config.network}`, address,
      balance: balance.toString(), after: after.toString(),
      action: after === 0n ? 'swept' : 'partial', txs,
    };
  }

  async relayerBalance() {
    return this.balanceOf(this.config.relayer, null);
  }
}
