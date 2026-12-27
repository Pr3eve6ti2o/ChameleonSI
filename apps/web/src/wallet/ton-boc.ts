// Minimal browser-safe TON BoC reader (no Node Buffer global).
// Only what STON.fi signing needs: root-cell bit parsing for
// decode-before-sign and the root cell hash for broadcast binding.
// @ton/core stays a devDependency for tests; importing it in
// production broke the Swap chunk in browsers (Buffer is not defined).
import { sha256 } from '@noble/hashes/sha2.js';

interface BocCell {
  refs: number[];
  data: Uint8Array;
  bitLength: number;
  descriptor1: number;
  descriptor2: number;
}

export interface BocRoot {
  cells: BocCell[];
  rootIndex: number;
}

function readInt(bytes: Uint8Array, offset: number, size: number): number {
  let value = 0;
  for (let i = 0; i < size; i += 1) {
    value = value * 256 + (bytes[offset + i] ?? 0);
  }
  return value;
}

export function parseBoc(bytes: Uint8Array): BocRoot {
  if (bytes.length < 10) throw new Error('BoC too short');
  const magic = readInt(bytes, 0, 4);
  if (magic !== 0xb5ee9c72) throw new Error('Bad BoC magic');
  const flags = bytes[4] ?? 0;
  const hasIndex = (flags & 0x80) !== 0;
  const sizeBytes = flags & 0x07;
  if (sizeBytes === 0 || sizeBytes > 4) throw new Error('Bad BoC size');
  let offset = 5;
  const offsetBytes = bytes[offset] ?? 0;
  offset += 1;
  if (offsetBytes === 0 || offsetBytes > 8) throw new Error('Bad BoC offset size');
  const cellCount = readInt(bytes, offset, sizeBytes); offset += sizeBytes;
  const rootCount = readInt(bytes, offset, sizeBytes); offset += sizeBytes;
  offset += sizeBytes; // absent count
  const totalSize = readInt(bytes, offset, offsetBytes); offset += offsetBytes;
  if (cellCount === 0 || cellCount > 100000 || rootCount === 0) {
    throw new Error('Bad BoC counts');
  }
  const rootIndex = readInt(bytes, offset, sizeBytes); offset += sizeBytes;
  // Skip any extra root indices.
  offset += sizeBytes * (rootCount - 1);
  if (hasIndex) offset += offsetBytes * cellCount;
  const cellsStart = offset;
  const cells: BocCell[] = [];
  for (let i = 0; i < cellCount; i += 1) {
    const d1 = bytes[offset] ?? 0; offset += 1;
    const d2 = bytes[offset] ?? 0; offset += 1;
    const refCount = d1 & 0x07;
    const hasHashes = (d1 & 0x10) !== 0;
    if (hasHashes) throw new Error('BoC with embedded hashes unsupported');
    if (refCount > 4) throw new Error('Bad BoC ref count');
    const dataBytes = Math.ceil(d2 / 2);
    const data = bytes.slice(offset, offset + dataBytes); offset += dataBytes;
    if (data.length !== dataBytes) throw new Error('Truncated BoC cell');
    let bitLength = dataBytes * 8;
    if (d2 % 2 === 1) {
      const last = data[dataBytes - 1] ?? 0;
      if (last === 0) throw new Error('Bad BoC augmentation');
      let trailing = 0;
      let v = last;
      while ((v & 1) === 0) { trailing += 1; v >>= 1; }
      bitLength = (dataBytes - 1) * 8 + (7 - trailing);
    }
    const refs: number[] = [];
    for (let r = 0; r < refCount; r += 1) {
      refs.push(readInt(bytes, offset, sizeBytes)); offset += sizeBytes;
    }
    cells.push({ refs, data, bitLength, descriptor1: d1, descriptor2: d2 });
  }
  if (offset - cellsStart > totalSize + offsetBytes * cellCount) {
    throw new Error('BoC size mismatch');
  }
  if (rootIndex >= cellCount) throw new Error('Bad BoC root');
  return { cells, rootIndex };
}

export class BitReader {
  private pos = 0;
  constructor(private readonly cell: BocCell) {}
  get remainingBits(): number { return this.cell.bitLength - this.pos; }
  bit(): number {
    if (this.pos >= this.cell.bitLength) throw new Error('Bit underflow');
    const byte = this.cell.data[Math.floor(this.pos / 8)] ?? 0;
    const value = (byte >> (7 - (this.pos % 8))) & 1;
    this.pos += 1;
    return value;
  }
  uint(bits: number): bigint {
    let value = 0n;
    for (let i = 0; i < bits; i += 1) value = (value << 1n) | BigInt(this.bit());
    return value;
  }
  coins(): bigint {
    const length = Number(this.uint(4));
    return length === 0 ? 0n : this.uint(length * 8);
  }
  address(): string {
    const type = Number(this.uint(2));
    if (type !== 2) throw new Error('Unsupported TON address type');
    if (this.bit() === 1) {
      const depth = Number(this.uint(5));
      this.uint(depth);
    }
    const workchain = Number(this.uint(8));
    const hash = new Uint8Array(32);
    for (let i = 0; i < 32; i += 1) hash[i] = Number(this.uint(8));
    return friendlyAddress(workchain > 127 ? workchain - 256 : workchain, hash);
  }
  maybeAddress(): string | undefined {
    // MsgAddress encodes addr_none as type 0, with no leading bit.
    const saved = this.pos;
    const type = Number(this.uint(2));
    if (type === 0) return undefined;
    this.pos = saved;
    return this.address();
  }
  maybeRef(): void { this.bit(); }
}

function crc16(bytes: Uint8Array): number {
  let crc = 0;
  for (const byte of bytes) {
    crc ^= byte << 8;
    for (let i = 0; i < 8; i += 1) {
      crc = (crc & 0x8000) !== 0 ? ((crc << 1) ^ 0x1021) & 0xffff : (crc << 1) & 0xffff;
    }
  }
  return crc;
}

function friendlyAddress(workchain: number, hash: Uint8Array): string {
  const payload = new Uint8Array(36);
  payload[0] = 0x11; // bounceable
  payload[1] = workchain & 0xff;
  payload.set(hash, 2);
  const crc = crc16(payload.subarray(0, 34));
  payload[34] = crc >> 8;
  payload[35] = crc & 0xff;
  let binary = '';
  for (const byte of payload) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_');
}

export function bocRootHashHex(bytes: Uint8Array): string {
  const { cells, rootIndex } = parseBoc(bytes);
  const hashes = new Array<Uint8Array | undefined>(cells.length);
  const depths = new Array<number | undefined>(cells.length);
  const visiting = new Set<number>();
  const compute = (index: number): { hash: Uint8Array; depth: number } => {
    const cachedHash = hashes[index];
    const cachedDepth = depths[index];
    if (cachedHash !== undefined && cachedDepth !== undefined) {
      return { hash: cachedHash, depth: cachedDepth };
    }
    if (visiting.has(index)) throw new Error('BoC cycle');
    const cell = cells[index];
    if (cell === undefined) throw new Error('Bad BoC ref');
    visiting.add(index);
    const refParts: Uint8Array[] = [];
    let depth = 0;
    for (const ref of cell.refs) {
      const child = compute(ref);
      depth = Math.max(depth, child.depth + 1);
      refParts.push(new Uint8Array([child.depth >> 8, child.depth & 0xff]), child.hash);
    }
    visiting.delete(index);
    const head = new Uint8Array(2 + cell.data.length);
    head[0] = cell.descriptor1 & 0xef; // strip with-hashes bit
    head[1] = cell.descriptor2;
    head.set(cell.data, 2);
    const total = head.length + refParts.reduce((sum, part) => sum + part.length, 0);
    const repr = new Uint8Array(total);
    repr.set(head, 0);
    let at = head.length;
    for (const part of refParts) { repr.set(part, at); at += part.length; }
    const hash = sha256(repr);
    hashes[index] = hash;
    depths[index] = depth;
    return { hash, depth };
  };
  return Array.from(compute(rootIndex).hash, (b) => b.toString(16).padStart(2, '0')).join('');
}

export function base64ToBytes(base64: string): Uint8Array {
  const binary = atob(base64);
  return Uint8Array.from(binary, (ch) => ch.charCodeAt(0));
}
