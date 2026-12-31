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
  it('maps dash and colon keys both ways', () => {
    expect(legacyStorageKey('chameleonkit-vault')).toBe('bawa-vault');
    expect(legacyStorageKey('chameleonkit:address-book:v1')).toBe(
      'bawa:address-book:v1',
    );
    expect(migratedStorageKey('bawa-pending-send-link')).toBe(
      'chameleonkit-pending-send-link',
    );
    expect(migratedStorageKey('unrelated')).toBeNull();
    expect(legacyStorageKey('unrelated')).toBeNull();
  });
});

describe('migrateLegacyStorage', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  it('copies an existing wallet record forward and removes the legacy key', () => {
    localStorage.setItem('bawa-vault', '{"envelope":true}');
    localStorage.setItem('bawa:address-book:v1', '[]');
    localStorage.setItem('other-app', 'keep');
    expect(migrateLegacyStorage(localStorage)).toBe(2);
    expect(localStorage.getItem('chameleonkit-vault')).toBe(
      '{"envelope":true}',
    );
    expect(localStorage.getItem('chameleonkit:address-book:v1')).toBe('[]');
    expect(localStorage.getItem('bawa-vault')).toBeNull();
    expect(localStorage.getItem('other-app')).toBe('keep');
  });

  it('new key wins over a stale legacy copy', () => {
    localStorage.setItem('bawa-vault', 'old');
    localStorage.setItem('chameleonkit-vault', 'new');
    migrateLegacyStorage(localStorage);
    expect(localStorage.getItem('chameleonkit-vault')).toBe('new');
    expect(localStorage.getItem('bawa-vault')).toBeNull();
  });

  it('deletes the legacy raw vault key instead of migrating it', () => {
    localStorage.setItem('bawa-vault-key', 'raw-key-material');
    migrateLegacyStorage(localStorage);
    expect(localStorage.getItem('bawa-vault-key')).toBeNull();
    expect(localStorage.getItem('bawa-vault-key')).toBeNull();
  });

  it('a wiped wallet is not resurrected by a later boot pass', () => {
    localStorage.setItem('bawa-vault', '{"envelope":true}');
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

  it('read falls back to the legacy key and copies it forward', () => {
    localStorage.setItem('bawa-api-key:v1', '{"fp":{}}');
    expect(readMigratedItem(localStorage, 'chameleonkit-api-key:v1')).toBe(
      '{"fp":{}}',
    );
    expect(localStorage.getItem('chameleonkit-api-key:v1')).toBe('{"fp":{}}');
    expect(localStorage.getItem('bawa-api-key:v1')).toBeNull();
  });

  it('write stores only the new key and drops the legacy copy', () => {
    localStorage.setItem('bawa-vault', 'old');
    writeMigratedItem(localStorage, 'chameleonkit-vault', 'new');
    expect(localStorage.getItem('chameleonkit-vault')).toBe('new');
    expect(localStorage.getItem('bawa-vault')).toBeNull();
  });
});
