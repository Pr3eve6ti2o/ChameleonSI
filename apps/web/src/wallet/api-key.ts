// apps/web/src/wallet/api-key.ts
/**
 * S5 (UI/UX next-phase): one API key per seed phrase.
 *
 * DESIGN (owner spec 2026-12-02): one key per seed phrase — all wallets
 * on one phrase share one key; a wallet created with a new phrase gets a
 * new, different key; no email setup. The key is shown on the Security
 * page with copy, alongside the phrase's xpub, and it is what the S6
 * payment page is generated with.
 *
 * DERIVATION, not storage (the lane decision): the key is derived
 * one-way from the BIP-39 seed with HKDF-SHA256, domain-separated per
 * generation. That gives the owner spec for free — a restored phrase
 * yields the same key, a different phrase yields a different key — and
 * the key can never be reversed into the phrase: HKDF output reveals
 * nothing about its input, and the key is never the phrase, the xpub,
 * or a substring of either. Nothing secret is persisted: the only
 * stored record is a per-phrase { generation, createdAt } pair, keyed
 * by an HMAC fingerprint of the seed under a device-random salt
 * (A-L3: a plain SHA-256 of the seed was a stable identifier linking
 * the same wallet across devices to anyone reading browser storage;
 * the salted HMAC differs per install and cannot be matched
 * against a seed hash computed elsewhere).
 *
 * ROTATION: Regenerate bumps the stored generation, so the app derives
 * a new key and the old one stops verifying — the recovery path if a
 * key leaks. Verification (the S6 seam) re-derives at the stored
 * generation and compares in constant time.
 *
 * SHOW-ONCE vs PERSISTENT-SHOW (lane decision): persistent, masked by
 * default with eye reveal. The owner said "show the key with copy",
 * and show-once is meaningless for a derived key — it can always be
 * re-derived from the unlocked vault, so hiding it after first view
 * adds no security, only friction when the merchant needs it again
 * for a payment page.
 *
 * SCOPES: none. One key, one job (generate payment pages, S6). There
 * is no server API to enforce scopes, so inventing a scopes system
 * would be fiction. No rate limit is stated either — none exists to
 * enforce.
 *
 * SECRECY: no key value is ever logged, put in a URL, or printed by a
 * test. Tests use test phrases only and assert properties
 * (determinism, distinctness, format, verification), never values.
 * Seed bytes are wiped (fill(0)) as soon as derivation returns.
 */
import { mnemonicToSeedSync } from '@scure/bip39';
import { normalizeMnemonic, normalizePassphrase } from './passphrase';
import { hkdf } from '@noble/hashes/hkdf.js';
import { sha256 } from '@noble/hashes/sha2.js';
import { hmac } from '@noble/hashes/hmac.js';
import { bytesToHex, utf8ToBytes } from '@noble/hashes/utils.js';
import {
  API_KEY_RECORDS_KEY,
  API_KEY_REVOKED_KEY,
  MAX_API_KEY_GENERATION,
  readAllRecords,
  readApiKeyRecord,
  readRevokedGenerations,
  revokeApiKeyRecords,
  writeAllRecords,
  writeApiKeyRecord,
  type ApiKeyRecord,
} from './api-key-store';
import { readMigratedItem, writeMigratedItem } from './legacy-storage';

export {
  API_KEY_RECORDS_KEY,
  API_KEY_REVOKED_KEY,
  readApiKeyRecord,
  revokeApiKeyRecords,
  writeApiKeyRecord,
  type ApiKeyRecord,
};

/** Public prefix: every newly issued Chameleonkit API key starts with this. */
export const API_KEY_PREFIX = 'chk_';

/**
 * Pre-rebrand prefix. Keys issued before the ChameleonSI rebrand
 * start with `bwk_`; they keep verifying (see
 * verifyApiKeyAgainstSeed) because only the label changed — the
 * HKDF domain below is unchanged, so a legacy key and its `chk_`
 * re-issue carry the identical body. Rotation revokes both forms.
 */
export const LEGACY_API_KEY_PREFIX = 'bwk_';

/**
 * Domain separation for the derivation. Bumping the version string
 * derives a wholly different key family — the escape hatch if the
 * scheme itself ever needs replacing. The string keeps its
 * pre-rebrand value on purpose: it is a cryptographic domain, not
 * branding, and changing it would silently rekey every merchant.
 */
export const API_KEY_DOMAIN = 'bawa/api-key/v1';


/** HKDF output length: 32 bytes, rendered as 43 base64url chars. */
const API_KEY_BYTES = 32;


export interface ApiKeyIssue extends ApiKeyRecord {
  key: string;
  /** Salted HMAC hex of the seed — the record key, never the seed itself. */
  fingerprint: string;
}

const BASE64URL_ALPHABET =
  'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';

/** Base64url without padding (43 chars for 32 bytes). No Buffer: the browser build must not depend on Node globals. */
export function bytesToBase64Url(bytes: Uint8Array): string {
  let out = '';
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i] ?? 0;
    const b1 = i + 1 < bytes.length ? (bytes[i + 1] ?? 0) : 0;
    const b2 = i + 2 < bytes.length ? (bytes[i + 2] ?? 0) : 0;
    out += BASE64URL_ALPHABET[b0 >> 2];
    out += BASE64URL_ALPHABET[((b0 & 0x03) << 4) | (b1 >> 4)];
    if (i + 1 < bytes.length) {
      out += BASE64URL_ALPHABET[((b1 & 0x0f) << 2) | (b2 >> 6)];
    }
    if (i + 2 < bytes.length) {
      out += BASE64URL_ALPHABET[b2 & 0x3f];
    }
  }
  return out;
}

/**
 * Derive the API key for a seed at a generation. Deterministic: the
 * same seed + generation always yields the same key. Distinct seeds
 * yield distinct keys; bumping the generation yields a new key.
 * One-way: HKDF-SHA256 output cannot be reversed into the seed.
 */
export function deriveApiKey(seed: Uint8Array, generation = 0): string {
  if (!Number.isInteger(generation) || generation < 0) {
    throw new Error('Invalid API key generation.');
  }
  const salt = sha256(utf8ToBytes(API_KEY_DOMAIN));
  const info = utf8ToBytes(`${API_KEY_DOMAIN}/generation:${generation}`);
  const bytes = hkdf(sha256, seed, salt, info, API_KEY_BYTES);
  return `${API_KEY_PREFIX}${bytesToBase64Url(bytes)}`;
}

export const API_KEY_SALT_KEY = 'chameleonkit-api-key-salt:v1';

let memorySalt: Uint8Array | null = null;

/**
 * Device-random salt for the record fingerprint (A-L3). Created
 * once per install and kept in localStorage; if storage is
 * unavailable an in-memory salt keeps the session consistent
 * (records then do not persist either, and issue refuses).
 */
function apiKeySalt(): Uint8Array {
  if (memorySalt !== null) return memorySalt;
  try {
    const raw = globalThis.localStorage
      ? readMigratedItem(globalThis.localStorage, API_KEY_SALT_KEY)
      : null;
    if (raw !== null && raw !== undefined && /^[0-9a-f]{64}$/.test(raw)) {
      const bytes = new Uint8Array(32);
      for (let i = 0; i < 32; i += 1) {
        bytes[i] = parseInt(raw.slice(i * 2, i * 2 + 2), 16);
      }
      memorySalt = bytes;
      return bytes;
    }
    const bytes = new Uint8Array(32);
    globalThis.crypto.getRandomValues(bytes);
    if (globalThis.localStorage) {
      writeMigratedItem(
        globalThis.localStorage,
        API_KEY_SALT_KEY,
        bytesToHex(bytes),
      );
    }
    memorySalt = bytes;
    return bytes;
  } catch {
    const bytes = new Uint8Array(32);
    globalThis.crypto.getRandomValues(bytes);
    memorySalt = bytes;
    return bytes;
  }
}

/**
 * One-way fingerprint of a seed: the storage key for its record.
 * HMAC-SHA256 under the device salt (A-L3), so the stored value
 * is not a cross-device identifier for the wallet.
 */
export function apiKeyFingerprint(seed: Uint8Array): string {
  return bytesToHex(hmac(sha256, apiKeySalt(), seed));
}

/** Pre-A-L3 record key, read only to migrate an existing record. */
function legacyApiKeyFingerprint(seed: Uint8Array): string {
  return bytesToHex(sha256(seed));
}

/** Masked display: prefix + dots + last 4 chars, so keys stay distinguishable without exposure. */
export function maskApiKey(key: string): string {
  if (key.length < API_KEY_PREFIX.length + 4) return '•'.repeat(8);
  // Preserve the key's own prefix so a legacy bwk_ key masks as bwk_.
  const prefix = key.startsWith(LEGACY_API_KEY_PREFIX)
    ? LEGACY_API_KEY_PREFIX
    : API_KEY_PREFIX;
  return `${prefix}${'•'.repeat(8)}${key.slice(-4)}`;
}

/**
 * Constant-time verification against an explicit generation: the
 * candidate matches iff it is the key derived from this seed at this
 * generation. Lengths are compared first (a length leak is harmless —
 * every real key is the same length).
 */
export function verifyApiKeyAgainstSeed(
  candidate: string,
  seed: Uint8Array,
  generation = 0,
): boolean {
  const expected = deriveApiKey(seed, generation);
  // A pre-rebrand bwk_ key is the same key with the old label: the
  // body after the prefix is identical, so normalise the label and
  // compare the whole string in constant time as before.
  const normalised = candidate.startsWith(LEGACY_API_KEY_PREFIX)
    ? API_KEY_PREFIX + candidate.slice(LEGACY_API_KEY_PREFIX.length)
    : candidate;
  const a = utf8ToBytes(normalised);
  const b = utf8ToBytes(expected);
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= (a[i] ?? 0) ^ (b[i] ?? 0);
  }
  return diff === 0;
}

/** Highest generation a wipe revoked for this seed, or null. */
function revokedGenerationForSeed(seed: Uint8Array): number | null {
  const revoked = readRevokedGenerations();
  const generations = [
    revoked[apiKeyFingerprint(seed)],
    revoked[legacyApiKeyFingerprint(seed)],
  ].filter((value): value is number => value !== undefined);
  return generations.length === 0 ? null : Math.max(...generations);
}

/** Issue (first derive) the key for a seed. */
function readRecordMigrating(seed: Uint8Array): {
  fingerprint: string;
  record: ApiKeyRecord | null;
} {
  const fingerprint = apiKeyFingerprint(seed);
  const existing = readApiKeyRecord(fingerprint);
  if (existing !== null) return { fingerprint, record: existing };
  const legacy = legacyApiKeyFingerprint(seed);
  const legacyRecord = readApiKeyRecord(legacy);
  if (legacyRecord !== null) {
    // Move the record to the salted key and drop the linkable
    // legacy key. Best-effort: a failed write leaves the legacy
    // record readable for the next attempt.
    const records = readAllRecords();
    records[fingerprint] = legacyRecord;
    delete records[legacy];
    writeAllRecords(records);
    return { fingerprint, record: legacyRecord };
  }
  return { fingerprint, record: null };
}

export function issueApiKeyForSeed(seed: Uint8Array): ApiKeyIssue {
  const { fingerprint, record: existing } = readRecordMigrating(seed);
  // A-L2: a phrase whose key a wipe revoked starts past the
  // tombstone, never back at generation 0.
  const revoked = existing === null ? revokedGenerationForSeed(seed) : null;
  if (revoked !== null && revoked >= MAX_API_KEY_GENERATION) {
    throw new Error('API key generation exhausted on this device.');
  }
  const record: ApiKeyRecord = existing ?? {
    generation: revoked === null ? 0 : revoked + 1,
    createdAt: new Date().toISOString(),
  };
  if (existing === null && !writeApiKeyRecord(fingerprint, record)) {
    throw new Error(
      'API key not saved — storage is full or blocked on this device.',
    );
  }
  return {
    ...record,
    key: deriveApiKey(seed, record.generation),
    fingerprint,
  };
}

/** Rotate the key for a seed: bump the generation, stamp a new date. The old key stops verifying. */
export function regenerateApiKeyForSeed(seed: Uint8Array): ApiKeyIssue {
  const { fingerprint, record: existing } = readRecordMigrating(seed);
  // A-L2: regeneration also steps past any wipe tombstone, so a
  // post-wipe regenerate cannot land on a revoked generation.
  const revoked = revokedGenerationForSeed(seed);
  const record: ApiKeyRecord = {
    generation:
      Math.max(existing?.generation ?? 0, revoked ?? 0) + 1,
    createdAt: new Date().toISOString(),
  };
  if (!writeApiKeyRecord(fingerprint, record)) {
    throw new Error(
      'New key not saved — storage is full or blocked on this device. Your current key still works.',
    );
  }
  return {
    ...record,
    key: deriveApiKey(seed, record.generation),
    fingerprint,
  };
}

/**
 * S6 seam — verify a candidate key against a seed at the generation
 * currently stored for that seed. A key from an older generation does
 * not verify after regeneration. L-21: a key for a seed with NO stored
 * record does NOT verify — the old generation-0 default let a
 * revoked (pre-regeneration) key verify again after the record was
 * lost (storage cleared, fresh device), because the derivation itself
 * is deterministic. Fail closed: the record is created by
 * issueApiKeyForSeed when the key is first shown (Security page,
 * payment-create), so a never-issued key has nothing to verify
 * against; after storage loss the merchant re-issues and the current
 * key verifies again.
 */
export function verifyApiKey(candidate: string, seed: Uint8Array): boolean {
  const { record } = readRecordMigrating(seed);
  if (record === null) return false;
  return verifyApiKeyAgainstSeed(candidate, seed, record.generation);
}

// --- Vault bridging (the mnemonic never leaves the vault closure) ---

/**
 * Derive the vault phrase's key. The vault must be unlocked; the
 * mnemonic is borrowed inside the vault closure and the seed bytes
 * are wiped before this returns. The vault module is imported lazily
 * so unit tests of the pure functions above never load the vault (or
 * the WASM core behind it).
 */
export async function deriveApiKeyForVault(): Promise<ApiKeyIssue> {
  const vault = await import('./vault');
  return vault.withMnemonicAsync(async (mnemonic) => {
    const seed = mnemonicToSeedSync(normalizeMnemonic(mnemonic), normalizePassphrase(vault.getSessionPassphrase()));
    try {
      return issueApiKeyForSeed(seed);
    } finally {
      seed.fill(0);
    }
  });
}

/** Regenerate the vault phrase's key (revokes the old one). See deriveApiKeyForVault for the borrowing rules. */
export async function regenerateApiKeyForVault(): Promise<ApiKeyIssue> {
  const vault = await import('./vault');
  return vault.withMnemonicAsync(async (mnemonic) => {
    const seed = mnemonicToSeedSync(normalizeMnemonic(mnemonic), normalizePassphrase(vault.getSessionPassphrase()));
    try {
      return regenerateApiKeyForSeed(seed);
    } finally {
      seed.fill(0);
    }
  });
}

/**
 * S6 seam — verify a candidate key against the vault phrase, without
 * exposing the key or the phrase. Throws when the vault is locked.
 */
export async function verifyApiKeyForVault(candidate: string): Promise<boolean> {
  const vault = await import('./vault');
  return vault.withMnemonicAsync(async (mnemonic) => {
    const seed = mnemonicToSeedSync(normalizeMnemonic(mnemonic), normalizePassphrase(vault.getSessionPassphrase()));
    try {
      return verifyApiKey(candidate, seed);
    } finally {
      seed.fill(0);
    }
  });
}
