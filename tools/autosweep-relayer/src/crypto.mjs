// Zero-dependency Ethereum primitives for the auto-sweep relayer:
// Keccak-256, secp256k1 signing (RFC 6979, low-s) and RLP encoding.
// Keeping this dependency-free is deliberate: the relayer holds a
// gas-only key, so its supply chain should be as small as possible —
// Node's built-ins plus this file, nothing installed from a registry.
import { createHmac } from 'node:crypto';

// ---- hex helpers -------------------------------------------------------
export const hexToBytes = (hex) => {
  const clean = hex.startsWith('0x') ? hex.slice(2) : hex;
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  return out;
};
export const bytesToHex = (bytes) =>
  '0x' + Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
export const concatBytes = (...parts) => {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let offset = 0;
  for (const part of parts) { out.set(part, offset); offset += part.length; }
  return out;
};
const bigintToBytes = (value, length) => {
  const hex = value.toString(16).padStart(length * 2, '0');
  return hexToBytes(hex.slice(-length * 2));
};
const bytesToBigint = (bytes) =>
  bytes.length === 0 ? 0n : BigInt(bytesToHex(bytes));

// ---- Keccak-256 (Keccak-f[1600], rate 1088, suffix 0x01) ---------------
const RC = [
  0x0000000000000001n, 0x0000000000008082n, 0x800000000000808an, 0x8000000080008000n,
  0x000000000000808bn, 0x0000000080000001n, 0x8000000080008081n, 0x8000000000008009n,
  0x000000000000008an, 0x0000000000000088n, 0x0000000080008009n, 0x000000008000000an,
  0x000000008000808bn, 0x800000000000008bn, 0x8000000000008089n, 0x8000000000008003n,
  0x8000000000008002n, 0x8000000000000080n, 0x000000000000800an, 0x800000008000000an,
  0x8000000080008081n, 0x8000000000008080n, 0x0000000080000001n, 0x8000000080008008n,
];
// Rho offsets and Pi permutation, flattened in lane order i = x + 5y.
const RHO = [
  0, 1, 62, 28, 27,
  36, 44, 6, 55, 20,
  3, 10, 43, 25, 39,
  41, 45, 15, 21, 8,
  18, 2, 61, 56, 14,
];
const PI = [
  0, 10, 20, 5, 15,
  16, 1, 11, 21, 6,
  7, 17, 2, 12, 22,
  23, 8, 18, 3, 13,
  14, 24, 9, 19, 4,
];
const MASK64 = (1n << 64n) - 1n;
const rotl = (x, n) => (n === 0 ? x : ((x << BigInt(n)) | (x >> BigInt(64 - n))) & MASK64);

function keccakF(state) {
  for (let round = 0; round < 24; round++) {
    const c = [];
    for (let x = 0; x < 5; x++) {
      c[x] = state[x] ^ state[x + 5] ^ state[x + 10] ^ state[x + 15] ^ state[x + 20];
    }
    const d = [];
    for (let x = 0; x < 5; x++) d[x] = c[(x + 4) % 5] ^ rotl(c[(x + 1) % 5], 1);
    for (let i = 0; i < 25; i++) state[i] ^= d[i % 5];
    const b = new Array(25);
    // Rho offsets are indexed [x][y] flattened as x + 5y in the spec;
    // RHO above is generated in lane order i = x + 5y via t(t+1)/2.
    for (let i = 0; i < 25; i++) b[PI[i]] = rotl(state[i], RHO[i]);
    for (let y = 0; y < 5; y++) {
      for (let x = 0; x < 5; x++) {
        state[x + 5 * y] =
          b[x + 5 * y] ^ (~b[((x + 1) % 5) + 5 * y] & b[((x + 2) % 5) + 5 * y]);
      }
    }
    state[0] ^= RC[round];
    for (let i = 0; i < 25; i++) state[i] &= MASK64;
  }
}

export function keccak256(data) {
  const rate = 136;
  const state = new Array(25).fill(0n);
  const padded = new Uint8Array(data.length + (rate - (data.length % rate)));
  padded.set(data);
  padded[data.length] |= 0x01;
  padded[padded.length - 1] |= 0x80;
  for (let block = 0; block < padded.length; block += rate) {
    for (let i = 0; i < rate / 8; i++) {
      let lane = 0n;
      for (let j = 7; j >= 0; j--) lane = (lane << 8n) | BigInt(padded[block + i * 8 + j]);
      state[i] ^= lane;
    }
    keccakF(state);
  }
  const out = new Uint8Array(32);
  for (let i = 0; i < 4; i++) {
    let lane = state[i];
    for (let j = 0; j < 8; j++) { out[i * 8 + j] = Number(lane & 0xffn); lane >>= 8n; }
  }
  return out;
}

// ---- secp256k1 ---------------------------------------------------------
const P = 0xfffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc2fn;
const N = 0xfffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141n;
const G = [
  0x79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798n,
  0x483ada7726a3c4655da4fbfc0e1108a8fd17b448a68554199c47d08ffb10d4b8n,
];
const mod = (a, m = P) => ((a % m) + m) % m;
const modInv = (a, m = P) => {
  let [oldR, r] = [mod(a, m), m];
  let [oldS, s] = [1n, 0n];
  while (r !== 0n) {
    const q = oldR / r;
    [oldR, r] = [r, oldR - q * r];
    [oldS, s] = [s, oldS - q * s];
  }
  return mod(oldS, m);
};
const pointAdd = (a, b) => {
  if (a === null) return b;
  if (b === null) return a;
  const [x1, y1] = a;
  const [x2, y2] = b;
  if (x1 === x2 && mod(y1 + y2) === 0n) return null;
  const slope = x1 === x2
    ? mod(3n * x1 * x1 * modInv(2n * y1))
    : mod((y2 - y1) * modInv(x2 - x1));
  const x3 = mod(slope * slope - x1 - x2);
  return [x3, mod(slope * (x1 - x3) - y1)];
};
const pointMul = (scalar, point = G) => {
  let result = null;
  let addend = point;
  let k = mod(scalar, N);
  while (k > 0n) {
    if (k & 1n) result = pointAdd(result, addend);
    addend = pointAdd(addend, addend);
    k >>= 1n;
  }
  return result;
};

export function privateKeyToAddress(privateKeyHex) {
  const d = bytesToBigint(hexToBytes(privateKeyHex));
  if (d === 0n || d >= N) throw new Error('invalid private key');
  const [x, y] = pointMul(d);
  const pub = concatBytes(bigintToBytes(x, 32), bigintToBytes(y, 32));
  return bytesToHex(keccak256(pub).slice(12));
}

function rfc6979(privateKeyBytes, hashBytes) {
  const bx = concatBytes(privateKeyBytes, bigintToBytes(mod(bytesToBigint(hashBytes), N), 32));
  let v = new Uint8Array(32).fill(0x01);
  let k = new Uint8Array(32).fill(0x00);
  const hmac = (key, ...parts) => {
    const h = createHmac('sha256', key);
    for (const part of parts) h.update(part);
    return new Uint8Array(h.digest());
  };
  k = hmac(k, v, new Uint8Array([0x00]), bx);
  v = hmac(k, v);
  k = hmac(k, v, new Uint8Array([0x01]), bx);
  v = hmac(k, v);
  for (;;) {
    v = hmac(k, v);
    const candidate = bytesToBigint(v);
    if (candidate >= 1n && candidate < N) return candidate;
    k = hmac(k, v, new Uint8Array([0x00]));
    v = hmac(k, v);
  }
}

/** Sign a 32-byte hash; returns {r, s, recovery} with low-s. */
export function signHash(privateKeyHex, hashBytes) {
  const d = bytesToBigint(hexToBytes(privateKeyHex));
  const z = bytesToBigint(hashBytes);
  const k = rfc6979(bigintToBytes(d, 32), hashBytes);
  const [rx, ry] = pointMul(k);
  const r = mod(rx, N);
  let recovery = Number(ry & 1n) | (rx >= N ? 2 : 0);
  let s = mod(modInv(k, N) * mod(z + r * d, N), N);
  if (s > N / 2n) { s = N - s; recovery ^= 1; }
  return { r, s, recovery };
}

/** Recover the signer address from a signature (used by tests). */
export function recoverAddress(hashBytes, { r, s, recovery }) {
  const x = r + BigInt(recovery >> 1) * N;
  if (x >= P) throw new Error('invalid recovery');
  const alpha = mod(x * x * x + 7n);
  let y = 1n;
  // p % 4 == 3, so sqrt(alpha) = alpha^((p+1)/4).
  let base = alpha;
  let exp = (P + 1n) / 4n;
  let result = 1n;
  while (exp > 0n) {
    if (exp & 1n) result = mod(result * base);
    base = mod(base * base);
    exp >>= 1n;
  }
  y = result;
  if (Number(y & 1n) !== (recovery & 1)) y = P - y;
  const rInv = modInv(r, N);
  const z = bytesToBigint(hashBytes);
  const point = pointMul(rInv, pointAdd(pointMul(s, [x, y]), pointMul(mod(-z, N))));
  const pub = concatBytes(bigintToBytes(point[0], 32), bigintToBytes(point[1], 32));
  return bytesToHex(keccak256(pub).slice(12));
}

// ---- RLP ---------------------------------------------------------------
export function rlpEncode(item) {
  if (Array.isArray(item)) {
    const payload = concatBytes(...item.map(rlpEncode));
    return concatBytes(rlpLength(payload.length, 0xc0), payload);
  }
  const bytes = typeof item === 'bigint'
    ? (item === 0n ? new Uint8Array(0) : hexToBytes(item.toString(16).padStart(item.toString(16).length % 2 ? item.toString(16).length + 1 : item.toString(16).length, '0')))
    : item;
  if (bytes.length === 1 && bytes[0] < 0x80) return bytes;
  return concatBytes(rlpLength(bytes.length, 0x80), bytes);
}
function rlpLength(length, offset) {
  if (length < 56) return new Uint8Array([offset + length]);
  const lenBytes = hexToBytes(length.toString(16).padStart(length.toString(16).length % 2 ? length.toString(16).length + 1 : length.toString(16).length, '0'));
  return concatBytes(new Uint8Array([offset + 55 + lenBytes.length]), lenBytes);
}

/**
 * Sign an EIP-1559 transaction. Returns the raw signed transaction hex.
 * `to` may be null for contract creation.
 */
export function signTransaction(privateKeyHex, tx) {
  const fields = [
    BigInt(tx.chainId),
    BigInt(tx.nonce),
    BigInt(tx.maxPriorityFeePerGas),
    BigInt(tx.maxFeePerGas),
    BigInt(tx.gasLimit),
    tx.to ? hexToBytes(tx.to) : new Uint8Array(0),
    BigInt(tx.value ?? 0),
    tx.data ? hexToBytes(tx.data) : new Uint8Array(0),
    [],
  ];
  const signingPayload = concatBytes(new Uint8Array([0x02]), rlpEncode(fields));
  const hash = keccak256(signingPayload);
  const { r, s, recovery } = signHash(privateKeyHex, hash);
  const signed = concatBytes(
    new Uint8Array([0x02]),
    rlpEncode([...fields, BigInt(recovery), r, s]),
  );
  return bytesToHex(signed);
}
