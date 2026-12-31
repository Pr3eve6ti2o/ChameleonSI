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
  bytesToHex, concatBytes, hexToBytes, keccak256, privateKeyToAddress, signHash,
} from './crypto.mjs';
import { parseTimeoutMs, withFetchTimeout } from './fetch-timeout.mjs';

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

const TRON_ZERO_HEX20 = '0x' + '0'.repeat(40);
const TRON_BURN_HEX20 = '0x' + '0'.repeat(36) + 'dead';

/** Zero / conventional burn address in Tron encoding. A valid
 * base58check string, but no known key: a destination there
 * destroys collections, exactly as on EVM. */
export function isZeroOrBurnTronAddress(value) {
  if (!isTronAddress(value)) return false;
  const hex20 = tronToHex20(value).toLowerCase();
  return hex20 === TRON_ZERO_HEX20 || hex20 === TRON_BURN_HEX20;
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

/**
 * Same salt derivation as apps/web/src/wallet/autosweep.ts. An
 * invoice id starting with 'deposit:' would hash the exact string
 * a deposit customer id hashes, so it is refused.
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
 * Tron is opt-in. It is enabled by its core variables
 * (AUTOSWEEP_TRON_DESTINATION / AUTOSWEEP_TRON_FACTORY): setting
 * either one makes the rest of the core configuration mandatory
 * and partial configuration is a startup error, never a silent
 * half-configured sweep path. Optional variables alone (API key,
 * fee limit, disabled flag, timeouts, …) do NOT enable Tron and
 * must never stop the whole relayer — an operator who set only
 * AUTOSWEEP_TRON_API_KEY has not configured Tron at all.
 */
export function loadTronConfig(env = process.env) {
  const coreSet = Boolean(env.AUTOSWEEP_TRON_DESTINATION || env.AUTOSWEEP_TRON_FACTORY);
  if (!coreSet) return null;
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
    if (isZeroOrBurnTronAddress(value)) throw new Error(`${field} must not be zero/burn`);
  }
  if (destination === factory) throw new Error('Tron destination and factory must differ');
  // Predict proof: the init-code hash decides every deposit
  // address, and a wrong hash strands payments at an address no
  // forwarder can ever occupy. Supplying the forwarder creation
  // code lets the relayer recompute the hash from the configured
  // destination and refuse any mismatch; supplying both must agree.
  const creationCode = env.AUTOSWEEP_TRON_FORWARDER_CREATION_CODE ?? '';
  if (creationCode && (!/^0x([0-9a-fA-F]{2})+$/.test(creationCode))) {
    throw new Error('AUTOSWEEP_TRON_FORWARDER_CREATION_CODE must be even-length hex');
  }
  // Verified prediction is the default, not an opt-in: the
  // init-code hash decides every address payers are told to pay,
  // and nothing on-chain checks an operator-supplied hash against
  // the factory before then. Recomputing it from the forwarder
  // creation code + destination is the proof; running on a bare
  // hash needs the explicit opt-out. (REQUIRE_CREATION_CODE=1 is
  // the older spelling of the same demand and still refuses.)
  if (!creationCode && env.AUTOSWEEP_TRON_ALLOW_UNVERIFIED_INIT_HASH !== '1') {
    throw new Error('AUTOSWEEP_TRON_FORWARDER_CREATION_CODE is required so the Tron init-code hash is verified against the destination before any payer sees an address; AUTOSWEEP_TRON_ALLOW_UNVERIFIED_INIT_HASH=1 opts out and trusts the supplied hash unchecked');
  }
  let initCodeHash = env.AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH ?? '';
  if (creationCode) {
    const derived = bytesToHex(keccak256(concatBytes(
      hexToBytes(creationCode),
      hexToBytes('0x' + tronToHex20(destination).slice(2).padStart(64, '0')),
    )));
    if (initCodeHash && initCodeHash.toLowerCase() !== derived.toLowerCase()) {
      throw new Error('AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH does not match creation code + destination; refusing unverified Tron prediction');
    }
    initCodeHash = derived;
  }
  if (!/^0x[0-9a-fA-F]{64}$/.test(initCodeHash)) {
    throw new Error('AUTOSWEEP_TRON_FORWARDER_INIT_CODE_HASH must be 32 bytes hex (keccak of forwarder creation code + destination argument)');
  }
  const factoryCodeHash = env.AUTOSWEEP_TRON_FACTORY_CODE_HASH ?? '';
  if (factoryCodeHash && !/^0x[0-9a-fA-F]{64}$/.test(factoryCodeHash)) {
    throw new Error('AUTOSWEEP_TRON_FACTORY_CODE_HASH must be 32 bytes hex (keccak256 of deployed factory bytecode)');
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
  // Dust floors default ON (1 TRX native, 1,000,000 token base
  // units): one sun / one base unit must never trigger a paid
  // deploy + collect. Setting a variable to 0 opts out.
  const minSweepSunRaw = env.AUTOSWEEP_TRON_MIN_SWEEP_SUN ?? '1000000';
  if (!/^(0|[1-9][0-9]*)$/.test(minSweepSunRaw)) {
    throw new Error('AUTOSWEEP_TRON_MIN_SWEEP_SUN must be a non-negative integer (sun)');
  }
  const minSweepTokenUnitsRaw = env.AUTOSWEEP_TRON_MIN_SWEEP_TOKEN_UNITS ?? '1000000';
  if (!/^(0|[1-9][0-9]*)$/.test(minSweepTokenUnitsRaw)) {
    throw new Error('AUTOSWEEP_TRON_MIN_SWEEP_TOKEN_UNITS must be a non-negative integer (token base units)');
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
    minSweepTokenUnits: BigInt(minSweepTokenUnitsRaw),
    creationCodeVerified: Boolean(creationCode),
    factoryCodeHash: factoryCodeHash.toLowerCase(),
    apiTimeoutMs: parseTimeoutMs(
      'AUTOSWEEP_TRON_API_TIMEOUT_MS',
      env.AUTOSWEEP_TRON_API_TIMEOUT_MS ?? env.AUTOSWEEP_RPC_TIMEOUT_MS,
    ),
    // Disabled-chain parity with EVM, including stateless mode:
    // AUTOSWEEP_TRON_DISABLED=1 or tron-<network> listed in
    // AUTOSWEEP_DISABLED_CHAINS. Stored mode can also toggle it.
    disabled: env.AUTOSWEEP_TRON_DISABLED === '1'
      || (env.AUTOSWEEP_DISABLED_CHAINS ?? '').split(',').map((x) => x.trim())
        .includes(`tron-${network}`),
  };
}

const padHex20 = (hex20) => hex20.slice(2).toLowerCase().padStart(64, '0');

/**
 * Verify a TronGrid-built transaction before signing it. The
 * relayer must never sign whatever 32-byte hash the API returns:
 * a compromised or buggy endpoint could hand back a transaction
 * that sends the relayer's TRX somewhere else, and the signature
 * would authorise exactly that. Tron txID is sha256 of the
 * serialised raw_data, so recompute it from raw_data_hex and
 * require equality, then require the single contract call inside
 * to be exactly the call that was asked for: same owner, same
 * contract, same selector+parameter data, zero call value, and a
 * fee limit no higher than configured. Anything unverifiable
 * refuses — no signature is produced.
 */
export function verifyTronTransaction(tx, {
  owner, contract, functionSelector, parameter = '', feeLimitSun,
}) {
  const refuse = (why) => {
    throw new Error(`refusing to sign Tron transaction: ${why}`);
  };
  if (!tx || typeof tx.txID !== 'string' || !/^[0-9a-fA-F]{64}$/.test(tx.txID)) {
    refuse('API returned no 32-byte txID');
  }
  if (typeof tx.raw_data_hex !== 'string'
    || !/^([0-9a-fA-F]{2})+$/.test(tx.raw_data_hex)) {
    refuse('API returned no raw_data_hex to recompute the txID from');
  }
  const recomputed = bytesToHex(sha256(hexToBytes(tx.raw_data_hex))).slice(2);
  if (recomputed.toLowerCase() !== tx.txID.toLowerCase()) {
    refuse('txID does not equal sha256(raw_data_hex); the hash does not describe this transaction');
  }
  const contracts = tx.raw_data?.contract;
  if (!Array.isArray(contracts) || contracts.length !== 1) {
    refuse('raw_data must contain exactly one contract call');
  }
  const [call] = contracts;
  if (call.type && call.type !== 'TriggerSmartContract') {
    refuse(`unexpected contract type ${call.type}`);
  }
  const value = call.parameter?.value;
  if (!value) refuse('contract call has no parameter value');
  const normaliseAddress = (raw) => {
    if (typeof raw !== 'string') return null;
    if (isTronAddress(raw)) return tronToHex20(raw).toLowerCase();
    const clean = raw.replace(/^0x/i, '').toLowerCase();
    // TronGrid hex form is 41 + 20 bytes; bare 20-byte hex too.
    if (/^41[0-9a-f]{40}$/.test(clean)) return `0x${clean.slice(2)}`;
    if (/^[0-9a-f]{40}$/.test(clean)) return `0x${clean}`;
    return null;
  };
  if (normaliseAddress(value.owner_address) !== tronToHex20(owner).toLowerCase()) {
    refuse('owner_address is not the relayer');
  }
  if (normaliseAddress(value.contract_address) !== tronToHex20(contract).toLowerCase()) {
    refuse('contract_address is not the contract that was asked for');
  }
  const expectedData = (bytesToHex(
    keccak256(new TextEncoder().encode(functionSelector)).slice(0, 4),
  ).slice(2) + parameter).toLowerCase();
  const actualData = String(value.data ?? '').replace(/^0x/i, '').toLowerCase();
  if (actualData !== expectedData) {
    refuse(`call data does not match ${functionSelector} with the requested parameter`);
  }
  if (Number(value.call_value ?? 0) !== 0) {
    refuse('call_value is not zero; a sweep never sends TRX with the call');
  }
  const feeLimit = Number(tx.raw_data?.fee_limit ?? value.fee_limit ?? 0);
  if (!Number.isFinite(feeLimit) || feeLimit < 0 || feeLimit > feeLimitSun) {
    refuse(`fee_limit ${feeLimit} exceeds the configured ${feeLimitSun} sun`);
  }
  return tx.txID.toLowerCase();
}

export class TronRelayer {
  constructor(config, { fetchImpl = fetch, confirmDelayMs = 3000, confirmTries = 40 } = {}) {
    this.config = config;
    this.fetch = fetchImpl;
    this.confirmDelayMs = confirmDelayMs;
    this.confirmTries = confirmTries;
    this.verifiedFactory = false;
    this.sendQueue = Promise.resolve();
    this.disabled = Boolean(config.disabled);
  }

  isEnabled() { return !this.disabled; }

  setEnabled(enabled) {
    this.disabled = !enabled;
    return this.isEnabled();
  }

  async api(path, body) {
    const headers = { 'content-type': 'application/json' };
    if (this.config.apiKey) headers['TRON-PRO-API-KEY'] = this.config.apiKey;
    return withFetchTimeout(this.config.apiTimeoutMs, `Tron API ${path}`, async (signal) => {
      const response = await this.fetch(`${this.config.apiUrl}${path}`, {
        method: 'POST',
        headers,
        body: JSON.stringify(body),
        signal,
      });
      if (!response.ok) throw new Error(`Tron API HTTP ${response.status} for ${path}`);
      return response.json();
    });
  }

  predictAddress(externalId, usage = 'invoice') {
    return predictTronAddress(
      this.config.factory,
      usageSalt(usage, externalId),
      this.config.initCodeHash,
    );
  }

  /**
   * Prediction for display to a payer: verify the factory exists,
   * is bound to the configured destination (and matches the
   * expected bytecode hash when configured) before handing out an
   * address derived from the init-code hash.
   */
  async predictVerified(externalId, usage = 'invoice') {
    await this.verifyFactory();
    return this.predictAddress(externalId, usage);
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
    const contract = await this.api('/wallet/getcontract', {
      value: this.config.factory, visible: true,
    });
    if (!(contract && (contract.bytecode || contract.contract_address))) {
      throw new Error(`Tron factory ${this.config.factory} is not deployed on ${this.config.network}; deploy it there first`);
    }
    if (this.config.factoryCodeHash) {
      const bytecode = String(contract.bytecode ?? '').replace(/^0x/i, '');
      if (!/^([0-9a-fA-F]{2})+$/.test(bytecode)) {
        throw new Error('cannot verify Tron factory bytecode: getcontract returned no bytecode; refusing');
      }
      const actual = bytesToHex(keccak256(hexToBytes(bytecode)));
      if (actual.toLowerCase() !== this.config.factoryCodeHash.toLowerCase()) {
        throw new Error(`Tron factory bytecode hash mismatch: deployed ${actual}, expected AUTOSWEEP_TRON_FACTORY_CODE_HASH; refusing`);
      }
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
    const estimated = Number(estimate.energy_used ?? estimate.energy_required);
    // Fail closed: a missing/zero/non-numeric estimate is unknown
    // energy, not free energy. Broadcasting anyway burns TRX up
    // to the fee limit; deferring costs one poll interval.
    if (!Number.isFinite(estimated) || estimated <= 0) {
      const error = new Error(
        `Tron energy estimate unavailable for ${functionSelector}; deferring instead of burning TRX`,
      );
      error.code = 'ENERGY_UNKNOWN';
      error.defer = true;
      throw error;
    }
    const required = Math.ceil(estimated * 1.2);
    let available;
    try {
      available = await this.availableEnergy();
    } catch (cause) {
      const error = new Error(
        `Tron energy check failed (${cause.message ?? cause}); deferring instead of burning TRX`,
      );
      error.code = 'ENERGY_UNKNOWN';
      error.defer = true;
      throw error;
    }
    if (available < required) {
      const error = new Error(
        `Tron energy insufficient: required=${required} available=${available}; stake TRX for energy or wait`,
      );
      error.code = 'ENERGY_INSUFFICIENT';
      error.defer = true;
      throw error;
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
    // Never sign the API's hash on trust: recompute the txID
    // from raw_data_hex and require the built call to be exactly
    // the deploy/collect that was asked for (see
    // verifyTronTransaction). A mismatch produces no signature.
    verifyTronTransaction(tx, {
      owner: this.config.relayer,
      contract,
      functionSelector,
      parameter,
      feeLimitSun: this.config.feeLimitSun,
    });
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
  async sweepInvoice({
    externalId, usage = 'invoice', token = null, address: expectedAddress = null,
  }) {
    if (token !== null && (!isTronAddress(token) || isZeroOrBurnTronAddress(token))) {
      throw new Error(`token must be a TRC-20 address or null, got ${token}`);
    }
    if (!this.isEnabled()) {
      // Disabled chain parity with EVM, in every mode: no deploy,
      // no sweep, no energy — the schedule/manual path remains.
      return {
        externalId, chainId: `tron-${this.config.network}`,
        address: this.predictAddress(externalId, usage),
        action: 'skip-disabled',
      };
    }
    await this.verifyFactory();
    const address = this.predictAddress(externalId, usage);
    // Stranded-funds guard, as on EVM: an issued address derived
    // from a previous factory/destination/init-code hash must
    // never be silently skipped because prediction moved.
    if (expectedAddress && expectedAddress !== address) {
      const error = new Error(
        `issued Tron deposit address ${expectedAddress} does not match prediction ${address}: `
        + 'factory, destination or init-code hash changed since it was issued; '
        + 'funds at the issued address are NOT swept by this configuration — '
        + 'restore the previous Tron configuration or sweep it manually',
      );
      error.code = 'CONFIG_CHANGED_STRANDED';
      throw error;
    }
    const balance = await this.balanceOf(address, token);
    const dust = token
      ? balance < (this.config.minSweepTokenUnits ?? 0n)
      : balance < this.config.minSweepSun;
    if (balance === 0n || dust) {
      return {
        externalId, chainId: `tron-${this.config.network}`, address,
        balance: balance.toString(), action: 'skip',
      };
    }
    const txs = [];
    try {
      if (!(await this.isDeployed(address))) {
        txs.push(await this.sendContract(
          this.config.factory, 'deploy(bytes32)', usageSalt(usage, externalId).slice(2),
        ));
        // Predict consistency, checked on-chain: code must now
        // exist at the predicted address. If it does not, the
        // init-code hash does not describe this factory's
        // forwarder — stop before collect, and say so plainly
        // instead of failing obscurely on destination().
        if (!(await this.isDeployed(address))) {
          throw new Error(
            `Tron deploy landed elsewhere: no code at predicted ${address}; `
            + 'init-code hash does not match this factory (set AUTOSWEEP_TRON_FORWARDER_CREATION_CODE to verify it)',
          );
        }
      }
      const bound = await this.contractDestination(address);
      if (bound !== this.config.destination) {
        throw new Error(`Tron forwarder ${address} is bound to ${bound}, not AUTOSWEEP_TRON_DESTINATION; refusing to sweep`);
      }
      txs.push(await this.sendContract(
        address, 'collect(address)', padHex20(token ? tronToHex20(token) : ZERO20),
      ));
    } catch (error) {
      if (error.defer) {
        return {
          externalId, chainId: `tron-${this.config.network}`, address,
          balance: balance.toString(), action: 'defer',
          error: String(error.message ?? error), code: error.code, txs,
        };
      }
      throw error;
    }
    const after = await this.balanceOf(address, token);
    // Share-based rebasing TRC-20s can leave a few base units of
    // rounding residual; that is dust for the next payment, not
    // a partial sweep to retry forever (contract accepts the
    // same bounded residual instead of reverting).
    const residualDust = token !== null && after > 0n
      && (after <= 2n || after < (this.config.minSweepTokenUnits ?? 0n));
    return {
      externalId, chainId: `tron-${this.config.network}`, address,
      balance: balance.toString(), after: after.toString(),
      ...(residualDust ? { residual: after.toString() } : {}),
      action: after === 0n || residualDust ? 'swept' : 'partial', txs,
    };
  }

  async relayerBalance() {
    return this.balanceOf(this.config.relayer, null);
  }
}
