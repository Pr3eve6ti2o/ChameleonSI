// @vitest-environment jsdom
import { beforeEach, describe, expect, it } from 'vitest';
import {
  legacyStorageKey,
  migrateLegacyStorage,
  migratedStorageKey,
  readMigratedItem,
  removeMigratedItem,
  writeMigratedItem,
} from './legacy-storage';

describe('legacy storage key mapping', () => {
  it('has no pre-rename keys any more', () => {
    expect(legacyStorageKey('chameleonkit-vault')).toBeNull();
    expect(legacyStorageKey('chameleonkit:address-book:v1')).toBeNull();
    expect(migratedStorageKey('chameleonkit-pending-send-link')).toBeNull();
    expect(migratedStorageKey('unrelated')).toBeNull();
    expect(legacyStorageKey('unrelated')).toBeNull();
  });
});

describe('migrateLegacyStorage', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  it('leaves current wallet records untouched', () => {
    localStorage.setItem('chameleonkit-vault', '{"envelope":true}');
    localStorage.setItem('chameleonkit:address-book:v1', '[]');
    localStorage.setItem('other-app', 'keep');
    expect(migrateLegacyStorage(localStorage)).toBe(0);
    expect(localStorage.getItem('chameleonkit-vault')).toBe(
      '{"envelope":true}',
    );
    expect(localStorage.getItem('chameleonkit:address-book:v1')).toBe('[]');
    expect(localStorage.getItem('other-app')).toBe('keep');
  });

  it('deletes the raw stored vault key instead of reading it', () => {
    localStorage.setItem('chameleonkit-vault-key', 'raw-key-material');
    migrateLegacyStorage(localStorage);
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('a wiped wallet stays wiped after a later boot pass', () => {
    localStorage.setItem('chameleonkit-vault', '{"envelope":true}');
    migrateLegacyStorage(localStorage);
    removeMigratedItem(localStorage, 'chameleonkit-vault');
    migrateLegacyStorage(localStorage);
    expect(localStorage.getItem('chameleonkit-vault')).toBeNull();
  });
});

describe('read/write migrated item', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('read returns the record under its current key', () => {
    localStorage.setItem('chameleonkit-api-key:v1', '{"fp":{}}');
    expect(readMigratedItem(localStorage, 'chameleonkit-api-key:v1')).toBe(
      '{"fp":{}}',
    );
    expect(readMigratedItem(localStorage, 'chameleonkit-missing')).toBeNull();
  });

  it('write stores the record under its current key', () => {
    writeMigratedItem(localStorage, 'chameleonkit-vault', 'new');
    expect(localStorage.getItem('chameleonkit-vault')).toBe('new');
  });
});
