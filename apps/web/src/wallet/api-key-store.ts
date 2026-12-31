// apps/web/src/wallet/api-key-store.ts
// Generation records + revocation tombstones (public metadata only).
// Split from api-key.ts so vault.ts can revoke on wipe without a
// dependency cycle (api-key lazily imports vault).

import { readMigratedItem, removeMigratedItem } from './legacy-storage';

/** localStorage record: one { generation, createdAt } per phrase. */
export const API_KEY_RECORDS_KEY = 'chameleonkit-api-key:v1';

/**
 * A-L2: revocation tombstones, fingerprint -> highest generation
 * revoked by a wallet wipe (delete/replace) on this device. The
 * derivation is deterministic, so deleting the generation record
 * alone let a re-imported phrase fall back to generation 0 — the
 * key the user had regenerated away came back. A wipe therefore
 * moves each record's generation here instead of dropping it, and
 * the next issue for that phrase starts one generation past the
 * tombstone: neither the original nor the regenerated key returns.
 * Only the salted fingerprint and a generation number are kept —
 * the same public metadata the record held, minus the date. A
 * fresh device / cleared storage has no tombstone and cannot be
 * protected this way (no server exists to remember for it);
 * verifyApiKey still fails closed until a key is re-issued there.
 */
export const API_KEY_REVOKED_KEY = 'chameleonkit-api-key-revoked:v1';

export interface ApiKeyRecord {
  generation: number;
  /** ISO timestamp of the first derivation (or last regeneration). */
  createdAt: string;
}


// --- Generation records (localStorage, public metadata only) ---

// Iter27: no in-memory fallback for writes. A rotation that cannot
// persist must refuse, not claim the old key is dead while a reload
// resurrects it. memoryRecords stays empty and read-only legacy.
const memoryRecords: Record<string, ApiKeyRecord> = {};

// Iter46: records were trusted by type only — generation any
// non-negative integer, createdAt any string, and the map
// unbounded in keys with every write re-persisting the whole
// crafted map. Only well-formed records survive a read: a
// SHA-256 hex fingerprint key, a sane generation, and a
// bounded parseable creation date.
export const MAX_API_KEY_GENERATION = 1_000_000;
const MAX_API_KEY_RECORDS = 256;

function isValidApiKeyRecord(value: unknown): value is ApiKeyRecord {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) {
    return false;
  }
  const record = value as Record<string, unknown>;
  if (
    typeof record.generation !== 'number' ||
    !Number.isSafeInteger(record.generation) ||
    record.generation < 0 ||
    record.generation > MAX_API_KEY_GENERATION
  ) {
    return false;
  }
  if (typeof record.createdAt !== 'string' || record.createdAt.length > 64) {
    return false;
  }
  const createdMs = Date.parse(record.createdAt);
  return (
    Number.isFinite(createdMs) &&
    createdMs > 0 &&
    createdMs <= Date.now() + 24 * 60 * 60 * 1000
  );
}

export function readAllRecords(): Record<string, ApiKeyRecord> {
  try {
    const raw = globalThis.localStorage ? readMigratedItem(globalThis.localStorage, API_KEY_RECORDS_KEY) : null;
    if (raw === null || raw === undefined || raw.length > 262_144) {
      return { ...memoryRecords };
    }
    const parsed: unknown = JSON.parse(raw);
    if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { ...memoryRecords };
    }
    const out: Record<string, ApiKeyRecord> = {};
    for (const [fingerprint, record] of Object.entries(
      parsed as Record<string, unknown>,
    ).slice(0, 10_000)) {
      if (!/^[0-9a-f]{64}$/.test(fingerprint)) continue;
      if (!isValidApiKeyRecord(record)) continue;
      out[fingerprint] = {
        generation: record.generation,
        createdAt: record.createdAt,
      };
      if (Object.keys(out).length >= MAX_API_KEY_RECORDS) break;
    }
    return { ...out, ...memoryRecords };
  } catch {
    return { ...memoryRecords };
  }
}

export function writeAllRecords(records: Record<string, ApiKeyRecord>): boolean {
  try {
    if (globalThis.localStorage === undefined) return false;
    globalThis.localStorage.setItem(
      API_KEY_RECORDS_KEY,
      JSON.stringify(records),
    );
    return true;
  } catch {
    return false;
  }
}

export function readApiKeyRecord(fingerprint: string): ApiKeyRecord | null {
  const record = readAllRecords()[fingerprint];
  return record === undefined ? null : record;
}

export function writeApiKeyRecord(
  fingerprint: string,
  record: ApiKeyRecord,
): boolean {
  const records = readAllRecords();
  records[fingerprint] = record;
  return writeAllRecords(records);
}

// --- Revocation tombstones (A-L2) ---

export function readRevokedGenerations(): Record<string, number> {
  try {
    const raw = globalThis.localStorage ? readMigratedItem(globalThis.localStorage, API_KEY_REVOKED_KEY) : null;
    if (raw === null || raw === undefined || raw.length > 262_144) return {};
    const parsed: unknown = JSON.parse(raw);
    if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return {};
    }
    const out: Record<string, number> = {};
    for (const [fingerprint, generation] of Object.entries(
      parsed as Record<string, unknown>,
    ).slice(0, 10_000)) {
      if (!/^[0-9a-f]{64}$/.test(fingerprint)) continue;
      if (
        typeof generation !== 'number' ||
        !Number.isSafeInteger(generation) ||
        generation < 0 ||
        generation > MAX_API_KEY_GENERATION
      ) {
        continue;
      }
      out[fingerprint] = generation;
      if (Object.keys(out).length >= MAX_API_KEY_RECORDS) break;
    }
    return out;
  } catch {
    return {};
  }
}

function writeRevokedGenerations(
  revoked: Record<string, number>,
): boolean {
  try {
    if (globalThis.localStorage === undefined) return false;
    globalThis.localStorage.setItem(
      API_KEY_REVOKED_KEY,
      JSON.stringify(revoked),
    );
    return true;
  } catch {
    return false;
  }
}
/**
 * Wallet wipe (delete/replace): revoke every issued key on this
 * device. Each record's generation moves to the tombstone store
 * and the records themselves are removed, so re-importing the
 * same phrase issues a fresh generation instead of resurrecting
 * generation 0 or the last regenerated key (A-L2). Fail-closed:
 * if the tombstones cannot be stored the records stay — a kept
 * generation record is a smaller harm than a revoked key
 * returning. Returns whether the records were cleared.
 */
export function revokeApiKeyRecords(): boolean {
  const records = readAllRecords();
  const fingerprints = Object.keys(records);
  if (fingerprints.length === 0) {
    // No valid generation to tombstone; still clear any corrupt
    // leftover so a wipe leaves no wallet-scoped record behind.
    try {
      if (globalThis.localStorage) removeMigratedItem(globalThis.localStorage, API_KEY_RECORDS_KEY);
    } catch {
      return false;
    }
    return true;
  }
  const revoked = readRevokedGenerations();
  for (const fingerprint of fingerprints) {
    const generation = records[fingerprint]?.generation ?? 0;
    revoked[fingerprint] = Math.max(revoked[fingerprint] ?? 0, generation);
  }
  if (!writeRevokedGenerations(revoked)) return false;
  try {
    if (globalThis.localStorage) removeMigratedItem(globalThis.localStorage, API_KEY_RECORDS_KEY);
  } catch {
    return false;
  }
  return true;
}

