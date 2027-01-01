// apps/web/src/wallet/legacy-storage.ts
/**
 * Storage helpers for wallet records.
 *
 * Every record lives under its `chameleonkit-…` / `chameleonkit:…`
 * key. There is no pre-rename key namespace any more: the owner
 * ordered every trace of the old name removed, so the migration
 * that copied records forward from the old keys is gone with it.
 * These helpers keep the call sites that were written against the
 * migration API working as plain storage operations.
 *
 * One boot-time cleanup remains: `chameleonkit-vault-key` held a
 * raw vault key for the removed auto-unlock mechanism and is
 * deleted on sight, exactly as removeLegacyStoredKey() does.
 */

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/** Raw stored vault key that must be deleted, never read. */
const NEVER_READ_KEY = 'chameleonkit-vault-key';

/** No pre-rename key exists any more; always null. */
export function legacyStorageKey(_newKey: string): string | null {
  return null;
}

/** No pre-rename key exists any more; always null. */
export function migratedStorageKey(_legacyKey: string): string | null {
  return null;
}

/** Read a record under its current key. */
export function readMigratedItem(
  storage: StorageLike,
  newKey: string,
): string | null {
  return storage.getItem(newKey);
}

/** Write a record under its current key. */
export function writeMigratedItem(
  storage: StorageLike,
  newKey: string,
  value: string,
): void {
  storage.setItem(newKey, value);
}

/** Remove a record under its current key. */
export function removeMigratedItem(
  storage: StorageLike,
  newKey: string,
): void {
  storage.removeItem(newKey);
}

/**
 * Boot pass: delete the raw stored vault key if an old build left
 * one. Nothing is migrated; returns 0.
 */
export function migrateLegacyStorage(
  storage: Pick<Storage, 'getItem' | 'setItem' | 'removeItem' | 'key' | 'length'>,
): number {
  storage.removeItem(NEVER_READ_KEY);
  return 0;
}

/**
 * Clean both browser stores. Runs as a side effect of importing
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
