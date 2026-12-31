// Optional self-hostable bwk_ API-key verification (A-L4).
//
// The default Bawa deployment has no server and needs none: the
// bwk_ key is verified locally in the browser (apps/web/src/wallet/
// api-key.ts). This reference exists only for a merchant who chooses
// to run their own watch-only server and wants that server to check
// a presented bwk_ credential before accepting, for example, a
// watch-address registration.
//
// How verification works without seed material: the merchant enrols
// a one-way hash of the key (see hash-key.mjs), never the key itself
// and never the seed phrase, xpub or private key. The server hashes
// the presented key the same way and compares in constant time. A
// leaked hash cannot be reversed into the key (the key is 32 random
// HKDF bytes) and reveals nothing about the seed. An optional pepper
// (a server-only secret, kept apart from the hash list) makes a
// leaked hash list useless without the pepper as well.
//
// What a verified key proves: possession of the bwk_ credential for
// one phrase, nothing more. It does not prove control of funds, it
// cannot derive addresses, and it must never authorise signing,
// sweeping or spending. Watch-only means address lists only.
import { createHash, createHmac, timingSafeEqual } from 'node:crypto';

/** bwk_ + 43 base64url chars (32 bytes, unpadded) — api-key.ts. */
export const API_KEY_PATTERN = /^bwk_[A-Za-z0-9_-]{43}$/;

const HASH_HEX_PATTERN = /^[0-9a-f]{64}$/;
const DOMAIN = 'bawa/api-key-server/v1';

export function isWellFormedApiKey(value) {
  return typeof value === 'string' && API_KEY_PATTERN.test(value);
}

/**
 * One-way enrolment hash of a bwk_ key. With a pepper this is
 * HMAC-SHA256(pepper, domain + key); without, SHA-256(domain + key).
 * The same pepper (or none) must be used at enrolment and verify
 * time. Throws on a malformed key so a seed phrase, xpub or private
 * key can never be enrolled by mistake.
 */
export function hashApiKey(apiKey, pepper = '') {
  if (!isWellFormedApiKey(apiKey)) {
    throw new Error('Not a well-formed bwk_ API key; refusing to hash it.');
  }
  const material = `${DOMAIN}\0${apiKey}`;
  if (pepper !== '') {
    return createHmac('sha256', pepper).update(material).digest('hex');
  }
  return createHash('sha256').update(material).digest('hex');
}

/**
 * Parse the enrolled-hash configuration: a JSON array of
 * { id, hash, revoked? } records, or a comma-separated list of bare
 * hashes (ids assigned by position). Returns validated records.
 * Throws on anything malformed — the server must fail closed at
 * startup, never run with a silently empty or partial allow-list.
 */
export function parseEnrolledHashes(raw) {
  if (typeof raw !== 'string' || raw.trim() === '') {
    throw new Error('No enrolled API-key hashes configured.');
  }
  const trimmed = raw.trim();
  let records;
  if (trimmed.startsWith('[')) {
    let parsed;
    try {
      parsed = JSON.parse(trimmed);
    } catch {
      throw new Error('Enrolled API-key hashes are not valid JSON.');
    }
    if (!Array.isArray(parsed)) {
      throw new Error('Enrolled API-key hashes must be a JSON array.');
    }
    records = parsed.map((entry, index) => {
      if (entry === null || typeof entry !== 'object' || Array.isArray(entry)) {
        throw new Error(`Enrolled hash record ${index} is not an object.`);
      }
      const id = entry.id === undefined ? `key-${index + 1}` : entry.id;
      if (typeof id !== 'string' || id === '' || id.length > 64) {
        throw new Error(`Enrolled hash record ${index} has an invalid id.`);
      }
      return { id, hash: entry.hash, revoked: entry.revoked === true };
    });
  } else {
    records = trimmed
      .split(',')
      .map((hash, index) => ({ id: `key-${index + 1}`, hash: hash.trim(), revoked: false }));
  }
  if (records.length === 0 || records.length > 256) {
    throw new Error('Enrolled API-key hash count must be between 1 and 256.');
  }
  const ids = new Set();
  for (const record of records) {
    if (typeof record.hash !== 'string' || !HASH_HEX_PATTERN.test(record.hash)) {
      throw new Error(`Enrolled hash for ${record.id} is not a SHA-256 hex digest.`);
    }
    if (ids.has(record.id)) {
      throw new Error(`Duplicate enrolled hash id: ${record.id}.`);
    }
    ids.add(record.id);
  }
  return records;
}

/**
 * Verify a presented key against the enrolled hashes. Returns the
 * matching record id, or null. Every non-revoked record is compared
 * (no early exit on match position beyond the constant-time compare
 * itself) and malformed keys return null without hashing, so the
 * response never distinguishes malformed, unknown and revoked.
 */
export function verifyApiKey(apiKey, records, pepper = '') {
  if (!isWellFormedApiKey(apiKey)) return null;
  const candidate = Buffer.from(hashApiKey(apiKey, pepper), 'hex');
  let matchedId = null;
  for (const record of records) {
    const enrolled = Buffer.from(record.hash, 'hex');
    const equal =
      enrolled.length === candidate.length && timingSafeEqual(enrolled, candidate);
    if (equal && !record.revoked) matchedId = record.id;
  }
  return matchedId;
}

const XPUB_LIKE =
  /^(xpub|ypub|zpub|tpub|upub|vpub|xprv|yprv|zprv|tprv|uprv|vprv|Ltub|Mtub|dgub)[1-9A-HJ-NP-Za-km-z]{50,}$/;

/**
 * Watch-only guard for the example protected endpoint: an address
 * list entry must never carry secret material. Mirrors the refusal
 * rules in apps/web/src/wallet/payment-webhook.ts.
 */
export function looksLikeSecretMaterial(value) {
  if (typeof value !== 'string') return true;
  if (value.includes('bwk_')) return true;
  if (value.includes('-----BEGIN')) return true;
  if (XPUB_LIKE.test(value.trim())) return true;
  const words = value.trim().split(/\s+/);
  return words.length >= 12 && words.every((word) => /^[a-z]+$/.test(word));
}
