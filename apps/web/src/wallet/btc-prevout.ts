// B15 (2026-12-26): Bitcoin prevout verification before signing.
//
// BIP-143 sighash commits to the amount of the input being
// signed, but the amount the wallet believes each UTXO holds
// comes from an indexer response. A lying or stale indexer
// that inflates a UTXO value makes the planned fee/change
// wrong in the direction that burns the difference as fee.
// Before signing, every UTXO is checked against its previous
// transaction on an Esplora-shaped source: the previous
// transaction's id must be the claimed txid, the claimed
// vout must exist, its value must equal the claimed value,
// and its address must be the sending address. Any mismatch
// refuses; a source that cannot answer is unavailable, never
// a silent pass. A mismatch on one source is final — the
// check does not shop for a source that agrees.
//
// B15 wave 3: the JSON fields alone are still the source's
// word — a lying source can echo the claimed txid, value
// and address. So the raw previous transaction is fetched
// too, its txid recomputed (double-SHA256 of the
// witness-stripped serialisation), and the claimed output's
// value and script read from the raw bytes: the script must
// be the P2WPKH script of the sending address. A source can
// then only pass by serving the real previous transaction.
import { sha256 } from '@noble/hashes/sha2.js';
import { isRecord, ownValue, readBoundedBodyJson } from './guards';

export interface BtcPrevoutUtxo {
  txid: string;
  vout: number;
  valueBaseUnits: string;
}

export type BtcPrevoutResult =
  | { status: 'ok' }
  | { status: 'mismatch'; reason: string }
  | { status: 'unavailable'; reason: string };

const ESPLORA_BASES = [
  'https://mempool.space/api',
  'https://blockstream.info/api',
] as const;

interface BtcPrevoutDeps {
  fetchFn?: typeof fetch;
  bases?: readonly string[];
}

const MISMATCH_REASON =
  'A Bitcoin input could not be verified against its previous transaction, so the send was not signed. Fetch fresh inputs and review again.';
const UNAVAILABLE_REASON =
  'Bitcoin inputs could not be verified before signing. Check your connection and try again.';

const BECH32_CHARSET = 'qpzry9x8gf2tvdw0s3jn54khce6mua7l';

/**
 * P2WPKH scriptPubKey (OP_0 PUSH20 program) for a bc1q/tb1q
 * address, or null when the address is not a version-0
 * 20-byte witness program with a valid bech32 checksum.
 */
export function p2wpkhScriptHex(address: string): string | null {
  const lower = address.toLowerCase();
  if (address !== lower && address !== address.toUpperCase()) return null;
  const split = lower.lastIndexOf('1');
  if (split < 1) return null;
  const hrp = lower.slice(0, split);
  if (hrp !== 'bc' && hrp !== 'tb') return null;
  const dataPart = lower.slice(split + 1);
  if (dataPart.length < 6) return null;
  const values: number[] = [];
  for (const char of dataPart) {
    const value = BECH32_CHARSET.indexOf(char);
    if (value === -1) return null;
    values.push(value);
  }
  // Bech32 checksum (BIP-173 polymod must equal 1).
  const generators = [0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3];
  let checksum = 1;
  const hrpExpanded = [
    ...[...hrp].map((char) => char.charCodeAt(0) >> 5),
    0,
    ...[...hrp].map((char) => char.charCodeAt(0) & 31),
  ];
  for (const value of [...hrpExpanded, ...values]) {
    const top = checksum >> 25;
    checksum = ((checksum & 0x1ffffff) << 5) ^ value;
    for (let i = 0; i < 5; i += 1) {
      if ((top >> i) & 1) checksum ^= generators[i] as number;
    }
  }
  if (checksum !== 1) return null;
  const payload = values.slice(0, -6);
  if (payload[0] !== 0) return null; // witness version 0 only
  // Convert the 5-bit groups after the version to bytes.
  let accumulator = 0;
  let bits = 0;
  const program: number[] = [];
  for (const value of payload.slice(1)) {
    accumulator = (accumulator << 5) | value;
    bits += 5;
    if (bits >= 8) {
      bits -= 8;
      program.push((accumulator >> bits) & 0xff);
    }
  }
  if (bits >= 5 || ((accumulator << (8 - bits)) & 0xff) !== 0) return null;
  if (program.length !== 20) return null;
  return (
    '0014' +
    program.map((byte) => byte.toString(16).padStart(2, '0')).join('')
  );
}

interface RawPrevTx {
  txidHex: string;
  outputs: Array<{ value: bigint; scriptHex: string }>;
}

/**
 * Parse a raw Bitcoin transaction: recompute its txid from
 * the witness-stripped serialisation and list its outputs.
 * Null on any structural defect — never a partial parse.
 */
export function parseRawPrevTx(hex: string): RawPrevTx | null {
  const clean = hex.trim().toLowerCase();
  if (
    clean.length === 0 ||
    clean.length > 2_000_000 ||
    clean.length % 2 !== 0 ||
    !/^[0-9a-f]+$/.test(clean)
  ) {
    return null;
  }
  const bytes = new Uint8Array(clean.length / 2);
  for (let i = 0; i < bytes.length; i += 1) {
    bytes[i] = Number.parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  let cursor = 0;
  const take = (count: number): Uint8Array | null => {
    if (count < 0 || cursor + count > bytes.length) return null;
    const slice = bytes.slice(cursor, cursor + count);
    cursor += count;
    return slice;
  };
  const varint = (): number | null => {
    const first = take(1)?.[0];
    if (first === undefined) return null;
    if (first < 0xfd) return first;
    const width = first === 0xfd ? 2 : first === 0xfe ? 4 : 8;
    const raw = take(width);
    if (raw === null) return null;
    let value = 0n;
    for (let i = width - 1; i >= 0; i -= 1) {
      value = (value << 8n) | BigInt(raw[i] as number);
    }
    return value > 1_000_000n ? null : Number(value);
  };
  if (take(4) === null) return null; // version
  let segwit = false;
  if (bytes[cursor] === 0x00 && bytes[cursor + 1] === 0x01) {
    segwit = true;
    cursor += 2;
  }
  const inputsStart = cursor;
  const inputCount = varint();
  if (inputCount === null || inputCount === 0) return null;
  for (let i = 0; i < inputCount; i += 1) {
    if (take(36) === null) return null; // prev txid + vout
    const scriptLength = varint();
    if (scriptLength === null || take(scriptLength) === null) return null;
    if (take(4) === null) return null; // sequence
  }
  const outputCount = varint();
  if (outputCount === null || outputCount === 0) return null;
  const outputs: RawPrevTx['outputs'] = [];
  for (let i = 0; i < outputCount; i += 1) {
    const valueBytes = take(8);
    if (valueBytes === null) return null;
    let value = 0n;
    for (let j = 7; j >= 0; j -= 1) {
      value = (value << 8n) | BigInt(valueBytes[j] as number);
    }
    const scriptLength = varint();
    const script = scriptLength === null ? null : take(scriptLength);
    if (script === null) return null;
    outputs.push({
      value,
      scriptHex: [...script]
        .map((byte) => byte.toString(16).padStart(2, '0'))
        .join(''),
    });
  }
  const outputsEnd = cursor;
  if (segwit) {
    for (let i = 0; i < inputCount; i += 1) {
      const stackItems = varint();
      if (stackItems === null) return null;
      for (let j = 0; j < stackItems; j += 1) {
        const itemLength = varint();
        if (itemLength === null || take(itemLength) === null) return null;
      }
    }
  }
  if (take(4) === null || cursor !== bytes.length) return null; // locktime, no trailing bytes
  // Txid preimage: version + inputs/outputs + locktime,
  // without the segwit marker/flag or witness stacks.
  const stripped = segwit
    ? new Uint8Array([
        ...bytes.slice(0, 4),
        ...bytes.slice(inputsStart, outputsEnd),
        ...bytes.slice(bytes.length - 4),
      ])
    : bytes;
  const digest = sha256(sha256(stripped));
  const txidHex = [...digest]
    .reverse()
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
  return { txidHex, outputs };
}

export async function verifyBtcPrevouts(
  utxos: readonly BtcPrevoutUtxo[],
  fromAddress: string,
  deps: BtcPrevoutDeps = {},
): Promise<BtcPrevoutResult> {
  if (utxos.length === 0) {
    return { status: 'mismatch', reason: MISMATCH_REASON };
  }
  const fetchFn =
    deps.fetchFn ??
    (typeof fetch === 'function'
      ? fetch
      : () => {
          throw new Error('fetch is not available in this runtime.');
        });
  const bases = deps.bases ?? ESPLORA_BASES;
  for (const utxo of utxos) {
    if (
      !/^[0-9a-fA-F]{64}$/.test(utxo.txid) ||
      !Number.isSafeInteger(utxo.vout) ||
      utxo.vout < 0 ||
      !/^\d+$/.test(utxo.valueBaseUnits)
    ) {
      return { status: 'mismatch', reason: MISMATCH_REASON };
    }
    let answered = false;
    let verified = false;
    for (const base of bases) {
      let raw: unknown;
      try {
        const response = await fetchFn(
          `${base}/tx/${utxo.txid.toLowerCase()}`,
          { signal: AbortSignal.timeout(15_000) },
        );
        if (!response.ok) continue;
        raw = await readBoundedBodyJson(response, 4_000_000);
      } catch {
        continue;
      }
      if (!isRecord(raw)) continue;
      answered = true;
      const txid = ownValue(raw, 'txid');
      const vouts = ownValue(raw, 'vout');
      if (
        typeof txid !== 'string' ||
        txid.toLowerCase() !== utxo.txid.toLowerCase() ||
        !Array.isArray(vouts) ||
        utxo.vout >= vouts.length
      ) {
        return { status: 'mismatch', reason: MISMATCH_REASON };
      }
      const prevout = vouts[utxo.vout];
      if (!isRecord(prevout)) {
        return { status: 'mismatch', reason: MISMATCH_REASON };
      }
      const value = ownValue(prevout, 'value');
      const address = ownValue(prevout, 'scriptpubkey_address');
      const valueMatches =
        (typeof value === 'number' &&
          Number.isSafeInteger(value) &&
          BigInt(value) === BigInt(utxo.valueBaseUnits)) ||
        (typeof value === 'string' &&
          /^\d+$/.test(value) &&
          BigInt(value) === BigInt(utxo.valueBaseUnits));
      if (!valueMatches || address !== fromAddress) {
        return { status: 'mismatch', reason: MISMATCH_REASON };
      }
      // B15 wave 3: bind the JSON claim to the raw previous
      // transaction. A hex fetch that cannot answer tries
      // the next source; raw bytes that do not hash to the
      // claimed txid, or whose output value/script differ,
      // are a final mismatch.
      let rawHex: string | null = null;
      try {
        const hexResponse = await fetchFn(
          `${base}/tx/${utxo.txid.toLowerCase()}/hex`,
          { signal: AbortSignal.timeout(15_000) },
        );
        if (hexResponse.ok) {
          const text = await hexResponse.text();
          if (text.length <= 2_000_000) rawHex = text;
        }
      } catch {
        rawHex = null;
      }
      if (rawHex === null) continue;
      const parsed = parseRawPrevTx(rawHex);
      const expectedScript = p2wpkhScriptHex(fromAddress);
      const rawOutput = parsed?.outputs[utxo.vout];
      if (
        parsed === null ||
        parsed.txidHex !== utxo.txid.toLowerCase() ||
        rawOutput === undefined ||
        rawOutput.value !== BigInt(utxo.valueBaseUnits) ||
        expectedScript === null ||
        rawOutput.scriptHex !== expectedScript
      ) {
        return { status: 'mismatch', reason: MISMATCH_REASON };
      }
      verified = true;
      break;
    }
    if (!answered || !verified) {
      return { status: 'unavailable', reason: UNAVAILABLE_REASON };
    }
  }
  return { status: 'ok' };
}
