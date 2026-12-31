// Optional auto-sweep module (EVM and Tron, testnet-first).
//
// Original, minimal implementation of the fixed-destination forwarder
// pattern: a fresh deposit address per invoice and batched sweeping into
// a fixed collection wallet, with a gas-only system wallet. Behaviours
// (idempotent sweeps, one pending sweep per forwarder/token,
// burn-address refusal) are noted where they appear.
// See docs/AUTO-SWEEP.md.
//
// Safety invariants enforced in code:
// - The collection destination is fixed at configuration time and is baked
//   into every forwarder contract as an immutable. Nothing in this module
//   can change it, and the relayer key can only pay gas and trigger sweeps.
// - No seed phrase, vault key or main-wallet private key is ever accepted
//   by this module. The only key a deployment holds is the relayer's.
// - Mainnet chain ids are refused unless the operator explicitly
//   acknowledges the contracts are unaudited. Testnets are the default.

import { sha256 } from '@noble/hashes/sha2.js';
import { keccak_256 } from '@noble/hashes/sha3.js';

export const AUTOSWEEP_TESTNET_CHAIN_IDS = [
  11155111, // Ethereum Sepolia
  84532, // Base Sepolia
  421614, // Arbitrum Sepolia
  11155420, // Optimism Sepolia
  80002, // Polygon Amoy
  97, // BNB Chain testnet
] as const;

export interface AutosweepConfig {
  chainId: number;
  /** Immutable collection wallet. Every sweep lands here. */
  destination: string;
  /** CREATE2 factory that deploys forwarders for `destination`. */
  factory: string;
  /** Gas-only relayer address. Must differ from the destination. */
  relayer: string;
  /** Required, and only honoured, for non-testnet chain ids. */
  acknowledgeUnauditedMainnet?: boolean;
}

export type AutosweepConfigResult =
  | { ok: true; config: AutosweepConfig }
  | { ok: false; reason: string };

const ADDRESS_RE = /^0x[0-9a-fA-F]{40}$/;
const ZERO_ADDRESS = '0x0000000000000000000000000000000000000000';
// Conventional burn address: no known key, so a destination here would
// destroy collections and a relayer/factory here could never act.
const BURN_ADDRESS = '0x000000000000000000000000000000000000dead';

export function isEvmAddress(value: string): boolean {
  return ADDRESS_RE.test(value);
}

/**
 * EIP-55 checksum check. A mixed-case address encodes a checksum in
 * its letter casing, so a single mistyped or case-flipped letter is
 * detectable and must be refused rather than saved. All-lowercase
 * and all-uppercase addresses encode no checksum and are accepted
 * as-is — there is nothing to verify them against.
 */
export function hasValidEip55Checksum(value: string): boolean {
  if (!isEvmAddress(value)) return false;
  const hex = value.slice(2);
  if (hex === hex.toLowerCase() || hex === hex.toUpperCase()) return true;
  const lower = hex.toLowerCase();
  const hash = bytesToHex(keccak_256(new TextEncoder().encode(lower)));
  for (let i = 0; i < 40; i++) {
    const ch = lower[i]!;
    if (ch >= 'a' && ch <= 'f') {
      const expected = parseInt(hash[i]!, 16) >= 8 ? ch.toUpperCase() : ch;
      if (hex[i] !== expected) return false;
    }
  }
  return true;
}

export function validateAutosweepConfig(input: AutosweepConfig): AutosweepConfigResult {
  for (const [field, value] of [
    ['destination', input.destination],
    ['factory', input.factory],
    ['relayer', input.relayer],
  ] as const) {
    if (!isEvmAddress(value)) return { ok: false, reason: `${field} is not an EVM address` };
    if (value.toLowerCase() === ZERO_ADDRESS) return { ok: false, reason: `${field} is the zero address` };
    if (value.toLowerCase() === BURN_ADDRESS) return { ok: false, reason: `${field} is a burn address` };
    if (!hasValidEip55Checksum(value)) {
      return { ok: false, reason: `${field} has an invalid EIP-55 checksum; re-copy the address` };
    }
  }
  if (input.destination.toLowerCase() === input.relayer.toLowerCase()) {
    return { ok: false, reason: 'relayer must differ from destination: the gas key must never be the collection wallet' };
  }
  if (input.destination.toLowerCase() === input.factory.toLowerCase()) {
    return { ok: false, reason: 'destination must differ from factory: the factory cannot receive or rescue swept funds' };
  }
  if (input.relayer.toLowerCase() === input.factory.toLowerCase()) {
    return { ok: false, reason: 'relayer must differ from factory: the factory holds no gas key' };
  }
  if (!Number.isInteger(input.chainId) || input.chainId <= 0) {
    return { ok: false, reason: 'chainId must be a positive integer' };
  }
  const isTestnet = (AUTOSWEEP_TESTNET_CHAIN_IDS as readonly number[]).includes(input.chainId);
  if (!isTestnet && input.acknowledgeUnauditedMainnet !== true) {
    return {
      ok: false,
      reason: 'mainnet auto-sweep refused: contracts are unaudited; set acknowledgeUnauditedMainnet only after your own audit and testnet proof',
    };
  }
  return { ok: true, config: { ...input } };
}

function hexToBytes(hex: string): Uint8Array {
  const clean = hex.startsWith('0x') ? hex.slice(2) : hex;
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  return out;
}

function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

/**
 * Deterministic CREATE2 salt for one invoice. Same invoice, same
 * address. An invoice id starting with 'deposit:' would hash the
 * exact string a deposit customer id hashes (see
 * autosweepUsageSalt), so it is refused; already-issued addresses
 * are unaffected.
 */
export function autosweepSalt(invoiceId: string): string {
  if (!invoiceId) throw new Error('invoiceId is required');
  if (invoiceId.startsWith('deposit:')) {
    throw new Error("invoice id must not start with 'deposit:' (reserved for deposit addresses)");
  }
  return `0x${bytesToHex(keccak_256(new TextEncoder().encode(`chameleonkit-autosweep:${invoiceId}`)))}`;
}

/**
 * Predict a forwarder address before deployment (EIP-1014):
 * keccak256(0xff ++ factory ++ salt ++ keccak256(initCode))[12:].
 * `initCodeHash` must be the hash of the forwarder creation code with the
 * destination constructor argument appended — a different destination
 * therefore predicts a different address, which is the point.
 */
export function predictForwarderAddress(factory: string, salt: string, initCodeHash: string): string {
  if (!isEvmAddress(factory)) throw new Error('factory is not an EVM address');
  if (!/^0x[0-9a-fA-F]{64}$/.test(salt)) throw new Error('salt must be 32 bytes hex');
  if (!/^0x[0-9a-fA-F]{64}$/.test(initCodeHash)) throw new Error('initCodeHash must be 32 bytes hex');
  const payload = new Uint8Array(1 + 20 + 32 + 32);
  payload[0] = 0xff;
  payload.set(hexToBytes(factory), 1);
  payload.set(hexToBytes(salt), 21);
  payload.set(hexToBytes(initCodeHash), 53);
  return `0x${bytesToHex(keccak_256(payload).slice(12))}`;
}

export interface SweepCandidate {
  forwarder: string;
  /** ERC-20 contract, or null for the native coin. */
  token: string | null;
  balance: bigint;
}

export interface SweepPlanItem extends SweepCandidate {
  action: 'sweep' | 'skip';
  reason: string;
}

export const MAX_SWEEP_BATCH = 64;

/**
 * Decide what to sweep. Pure and deterministic so it can be unit-tested
 * and dry-run before any transaction is signed. Dust below `minBalance`
 * is skipped (sweeping it would cost more gas than it moves), zero
 * balances are skipped, and a batch is capped so one relayer transaction
 * list stays bounded. One pending sweep per (forwarder, token): a
 * duplicate candidate is the same balance counted twice, and sweeping
 * it again would only waste gas and a batch slot — the first entry
 * wins, later duplicates are skipped.
 */
export function planSweeps(
  candidates: readonly SweepCandidate[],
  minBalance: bigint,
  maxBatch: number = MAX_SWEEP_BATCH,
): SweepPlanItem[] {
  if (minBalance < 0n) throw new Error('minBalance must not be negative');
  const cap = Math.max(0, Math.min(maxBatch, MAX_SWEEP_BATCH));
  let planned = 0;
  const seen = new Set<string>();
  return candidates.map((c) => {
    if (!isEvmAddress(c.forwarder)) return { ...c, action: 'skip', reason: 'invalid forwarder address' };
    if (c.token !== null && !isEvmAddress(c.token)) return { ...c, action: 'skip', reason: 'invalid token address' };
    const key = `${c.forwarder.toLowerCase()}:${c.token === null ? 'native' : c.token.toLowerCase()}`;
    if (seen.has(key)) return { ...c, action: 'skip', reason: 'duplicate candidate; first entry wins' };
    seen.add(key);
    if (c.balance === 0n) return { ...c, action: 'skip', reason: 'zero balance' };
    if (c.balance < minBalance) return { ...c, action: 'skip', reason: 'below sweep threshold' };
    if (planned >= cap) return { ...c, action: 'skip', reason: 'batch cap reached; next run' };
    planned += 1;
    return { ...c, action: 'sweep', reason: 'ready' };
  });
}

/** Calldata for ChameleonkitForwarder.sweepToken(address) / sweepNative(). */
export function sweepCalldata(token: string | null): string {
  if (token === null) {
    return `0x${bytesToHex(keccak_256(new TextEncoder().encode('sweepNative()')).slice(0, 4))}`;
  }
  if (!isEvmAddress(token)) throw new Error('token is not an EVM address');
  const selector = bytesToHex(keccak_256(new TextEncoder().encode('sweepToken(address)')).slice(0, 4));
  return `0x${selector}${token.slice(2).toLowerCase().padStart(64, '0')}`;
}

/**
 * Calldata for the unified collect(address) entry point: the zero
 * address sweeps the native coin, any other address sweeps that
 * token. One selector for both keeps relayer/task code chain-family
 * agnostic (Tron forwarders expose the same entry point).
 */
export function collectCalldata(token: string | null): string {
  const target = token === null ? ZERO_ADDRESS : token;
  if (!isEvmAddress(target)) throw new Error('token is not an EVM address');
  const selector = bytesToHex(keccak_256(new TextEncoder().encode('collect(address)')).slice(0, 4));
  return `0x${selector}${target.slice(2).toLowerCase().padStart(64, '0')}`;
}

/**
 * Salt per usage. Invoice salts are exactly `autosweepSalt`, so
 * addresses already shown to payers never move. Deposit addresses
 * (one dedicated address per customer, paid any amount at any time)
 * use a separate namespace, and invoice ids starting with
 * 'deposit:' are refused, so a customer id can never collide with
 * an invoice id and reuse its address.
 */
export function autosweepUsageSalt(usage: 'invoice' | 'deposit', id: string): string {
  if (!id) throw new Error('id is required');
  if (usage === 'invoice') return autosweepSalt(id);
  return `0x${bytesToHex(keccak_256(new TextEncoder().encode(`chameleonkit-autosweep:deposit:${id}`)))}`;
}

// --- Tron -----------------------------------------------------------
//
// Tron forwarders follow the same fixed-destination design. Two
// Tron-specific facts shape this section:
// - Addresses are base58check over a 0x41-prefixed 20-byte payload.
// - TVM CREATE2 prediction uses a 0x41 preimage byte where EVM uses
//   0xff, so an on-chain Solidity predict() would compute the EVM
//   address, not the Tron one. Prediction is therefore off-chain,
//   from the factory address, salt and forwarder init-code hash.

const BASE58_ALPHABET = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';

function base58Decode(value: string): Uint8Array | null {
  let num = 0n;
  for (const ch of value) {
    const digit = BASE58_ALPHABET.indexOf(ch);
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

function base58Encode(bytes: Uint8Array): string {
  let num = 0n;
  for (const b of bytes) num = num * 256n + BigInt(b);
  let encoded = '';
  while (num > 0n) {
    encoded = BASE58_ALPHABET[Number(num % 58n)] + encoded;
    num /= 58n;
  }
  let leading = 0;
  while (leading < bytes.length && bytes[leading] === 0) leading += 1;
  return '1'.repeat(leading) + encoded;
}

function tronPayload(address: string): Uint8Array | null {
  if (address.length !== 34 || !address.startsWith('T')) return null;
  const decoded = base58Decode(address);
  if (decoded === null || decoded.length !== 25 || decoded[0] !== 0x41) return null;
  const payload = decoded.slice(0, 21);
  const checksum = sha256(sha256(payload)).slice(0, 4);
  for (let i = 0; i < 4; i++) {
    if (decoded[21 + i] !== checksum[i]) return null;
  }
  return payload;
}

export function isTronAddress(value: string): boolean {
  return tronPayload(value) !== null;
}

/** 20-byte hex form used in Solidity ABI arguments on Tron. */
export function tronAddressToHex20(address: string): string {
  const payload = tronPayload(address);
  if (payload === null) throw new Error('not a Tron address');
  return `0x${bytesToHex(payload.slice(1))}`;
}

export function hex20ToTronAddress(hex20: string): string {
  if (!isEvmAddress(hex20)) throw new Error('not a 20-byte hex address');
  const payload = new Uint8Array(21);
  payload[0] = 0x41;
  payload.set(hexToBytes(hex20), 1);
  const checksum = sha256(sha256(payload)).slice(0, 4);
  const full = new Uint8Array(25);
  full.set(payload);
  full.set(checksum, 21);
  return base58Encode(full);
}

/**
 * Predict a Tron forwarder address before deployment:
 * keccak256(0x41 ++ factory20 ++ salt ++ initCodeHash)[12:], then
 * base58check with the 0x41 prefix. `initCodeHash` is the hash of
 * the forwarder creation code with the destination argument
 * appended, exactly as on EVM — only the preimage byte differs.
 */
export function predictTronForwarderAddress(
  factory: string,
  salt: string,
  initCodeHash: string,
): string {
  if (!isTronAddress(factory)) throw new Error('factory is not a Tron address');
  if (!/^0x[0-9a-fA-F]{64}$/.test(salt)) throw new Error('salt must be 32 bytes hex');
  if (!/^0x[0-9a-fA-F]{64}$/.test(initCodeHash)) throw new Error('initCodeHash must be 32 bytes hex');
  const payload = new Uint8Array(1 + 20 + 32 + 32);
  payload[0] = 0x41;
  payload.set(hexToBytes(tronAddressToHex20(factory)), 1);
  payload.set(hexToBytes(salt), 21);
  payload.set(hexToBytes(initCodeHash), 53);
  return hex20ToTronAddress(`0x${bytesToHex(keccak_256(payload).slice(12))}`);
}

export interface TronAutosweepConfig {
  network: 'nile' | 'mainnet';
  destination: string;
  factory: string;
  relayer: string;
  acknowledgeUnauditedMainnet?: boolean;
}

export function validateTronAutosweepConfig(
  input: TronAutosweepConfig,
): { ok: true; config: TronAutosweepConfig } | { ok: false; reason: string } {
  for (const [field, value] of [
    ['destination', input.destination],
    ['factory', input.factory],
    ['relayer', input.relayer],
  ] as const) {
    if (!isTronAddress(value)) return { ok: false, reason: `${field} is not a Tron address` };
    // Zero / burn in Tron encoding: valid base58check, no known
    // key — a destination there destroys collections.
    const hex20 = tronAddressToHex20(value).toLowerCase();
    if (hex20 === ZERO_ADDRESS) return { ok: false, reason: `${field} is the zero address` };
    if (hex20 === BURN_ADDRESS) return { ok: false, reason: `${field} is a burn address` };
  }
  if (input.destination === input.relayer) {
    return { ok: false, reason: 'relayer must differ from destination: the gas key must never be the collection wallet' };
  }
  if (input.destination === input.factory || input.relayer === input.factory) {
    return { ok: false, reason: 'destination, factory and relayer must all differ' };
  }
  if (input.network === 'mainnet' && input.acknowledgeUnauditedMainnet !== true) {
    return {
      ok: false,
      reason: 'mainnet auto-sweep refused: contracts are unaudited; set acknowledgeUnauditedMainnet only after your own audit and testnet proof',
    };
  }
  if (input.network !== 'nile' && input.network !== 'mainnet') {
    return { ok: false, reason: 'network must be nile or mainnet' };
  }
  return { ok: true, config: { ...input } };
}
