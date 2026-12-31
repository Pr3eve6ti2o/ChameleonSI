// apps/web/src/wallet/legacy-storage.ts
/**
 * ChameleonSI rebrand storage migration.
 *
 * Pre-rebrand builds stored every wallet record under `bawa-…` /
 * `bawa:…` localStorage/sessionStorage keys. Renaming the keys in
 * code without a migration would orphan an existing wallet: the new
 * build would look under `chameleonkit-…`, find nothing, and offer
 * to create a fresh wallet over the top of the user's real one.
 *
 * The migration is read-old-write-new:
 *  - At boot (main.tsx imports this module first), every legacy key
 *    is copied to its `chameleonkit-…` equivalent when the new key
 *    is absent, verified, and only then is the legacy key removed.
 *    Removing the legacy copy matters: if the user later wipes the
 *    wallet, a surviving legacy copy must not resurrect it on the
 *    next boot.
 *  - Critical readers (vault envelope, API-key records/salt) also
 *    fall back to the legacy key on read and write only the new
 *    key, so the wallet survives even if the boot pass could not
 *    run or a copy failed (quota, blocked storage).
 *  - `bawa-vault-key` is NEVER migrated: it held a raw vault key
 *    for the removed auto-unlock mechanism and is deleted on sight,
 *    exactly as removeLegacyStoredKey() always did.
 *
 * IndexedDB: the web wallet uses none (verified by grep over
 * apps/web/src), so there is no database name to migrate.
 */

const LEGACY_PREFIXES = ['bawa-', 'bawa:'] as const;
const NEW_PREFIXES = ['chameleonkit-', 'chameleonkit:'] as const;

/** Legacy key that must be deleted, never copied (raw stored key). */
const NEVER_MIGRATE_KEY = 'bawa-vault-key';

/** The pre-rebrand equivalent of a `chameleonkit-…`/`chameleonkit:…` key. */
export function legacyStorageKey(newKey: string): string | null {
  for (let i = 0; i < NEW_PREFIXES.length; i += 1) {
    const prefix = NEW_PREFIXES[i] as string;
    if (newKey.startsWith(prefix)) {
      return (LEGACY_PREFIXES[i] as string) + newKey.slice(prefix.length);
    }
  }
  return null;
}

/** The current equivalent of a legacy `bawa-…`/`bawa:…` key, if any. */
export function migratedStorageKey(legacyKey: string): string | null {
  for (let i = 0; i < LEGACY_PREFIXES.length; i += 1) {
    const prefix = LEGACY_PREFIXES[i] as string;
    if (legacyKey.startsWith(prefix)) {
      return (NEW_PREFIXES[i] as string) + legacyKey.slice(prefix.length);
    }
  }
  return null;
}

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/**
 * Read a record, falling back to its pre-rebrand key. A legacy hit
 * is copied forward (best-effort) and the legacy copy removed once
 * the new copy is verified, so later reads and writes use only the
 * new key.
 */
export function readMigratedItem(
  storage: StorageLike,
  newKey: string,
): string | null {
  const current = storage.getItem(newKey);
  if (current !== null) return current;
  const legacyKey = legacyStorageKey(newKey);
  if (legacyKey === null || legacyKey === NEVER_MIGRATE_KEY) return null;
  const legacy = storage.getItem(legacyKey);
  if (legacy === null) return null;
  try {
    storage.setItem(newKey, legacy);
    if (storage.getItem(newKey) === legacy) {
      storage.removeItem(legacyKey);
    }
  } catch {
    // Copy failed (quota/blocked): the legacy value is still
    // returned for this read and stays in place for the next one.
  }
  return legacy;
}

/** Write only the new key; drop any stale legacy copy of the record. */
export function writeMigratedItem(
  storage: StorageLike,
  newKey: string,
  value: string,
): void {
  storage.setItem(newKey, value);
  const legacyKey = legacyStorageKey(newKey);
  if (legacyKey !== null) {
    try {
      storage.removeItem(legacyKey);
    } catch {
      // A stale legacy copy is only read when the new key is
      // absent, and removeMigratedItem clears both on wipe.
    }
  }
}

/** Remove a record under both its new and pre-rebrand keys. */
export function removeMigratedItem(
  storage: StorageLike,
  newKey: string,
): void {
  storage.removeItem(newKey);
  const legacyKey = legacyStorageKey(newKey);
  if (legacyKey !== null) storage.removeItem(legacyKey);
}

/**
 * Boot pass: copy every legacy record to its new key. Returns the
 * number of records migrated. A record whose copy cannot be
 * verified keeps its legacy key (critical readers still fall back
 * to it); a record that already exists under the new key wins and
 * its stale legacy copy is removed.
 */
export function migrateLegacyStorage(
  storage: Pick<Storage, 'getItem' | 'setItem' | 'removeItem' | 'key' | 'length'>,
): number {
  const legacyKeys: string[] = [];
  for (let i = 0; i < storage.length; i += 1) {
    const key = storage.key(i);
    if (key !== null && migratedStorageKey(key) !== null) {
      legacyKeys.push(key);
    }
  }
  let migrated = 0;
  for (const legacyKey of legacyKeys) {
    try {
      if (legacyKey === NEVER_MIGRATE_KEY) {
        storage.removeItem(legacyKey);
        continue;
      }
      const newKey = migratedStorageKey(legacyKey) as string;
      const legacyValue = storage.getItem(legacyKey);
      if (legacyValue === null) continue;
      if (storage.getItem(newKey) === null) {
        storage.setItem(newKey, legacyValue);
        if (storage.getItem(newKey) !== legacyValue) continue;
        migrated += 1;
      }
      storage.removeItem(legacyKey);
    } catch {
      // Leave this record under its legacy key; the fallback
      // readers keep the wallet reachable and a later boot retries.
    }
  }
  return migrated;
}

/**
 * Migrate both browser stores. Runs as a side effect of importing
 * this module (main.tsx imports it before the app), and never
 * throws: a storage failure must not stop the wallet loading.
 */
export function migrateLegacyBrowserStorage(): void {
  try {
    if (globalThis.localStorage) migrateLegacyStorage(globalThis.localStorage);
  } catch {
    // Blocked storage: the app already handles unavailable storage.
  }
  try {
    if (globalThis.sessionStorage) {
      migrateLegacyStorage(globalThis.sessionStorage);
    }
  } catch {
    // As above.
  }
}

migrateLegacyBrowserStorage();
