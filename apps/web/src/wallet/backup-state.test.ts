// @vitest-environment jsdom
import { describe, expect, it } from 'vitest';
import {
  clearBackupDone,
  readBackupDone,
  writeBackupDone,
} from './backup-state';
import { createVault, deleteVault } from './vault';

// S3-A (P1 item 8): the backup-completion flag. It records that the
// phrase was revealed on the Backup screen or a set of backup shares
// was created — nothing about the phrase itself is stored here.
describe('backup-state', () => {
  it('is unset by default, set by write, cleared by clear', () => {
    localStorage.clear();
    expect(readBackupDone()).toBe(false);
    writeBackupDone();
    expect(readBackupDone()).toBe(true);
    clearBackupDone();
    expect(readBackupDone()).toBe(false);
    localStorage.clear();
  });

  it('deleting the vault clears the flag', async () => {
    localStorage.clear();
    deleteVault();
    await createVault(
      'abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about',
      'correct horse battery staple',
      ['chameleonkit-evm-bip44-v1'],
    );
    writeBackupDone();
    expect(readBackupDone()).toBe(true);
    deleteVault();
    expect(readBackupDone()).toBe(false);
    localStorage.clear();
  });

  it('deleting the vault clears wallet-scoped leftovers (iter22)', async () => {
    localStorage.clear();
    deleteVault();
    await createVault(
      'abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about',
      'correct horse battery staple',
      ['chameleonkit-evm-bip44-v1'],
    );
    const leftovers = [
      'chameleonkit-vault-addresses:v1',
      'chameleonkit-vault-addresses-devnet:v1',
      'chameleonkit-vault-passphrase-used',
      'chameleonkit-discovered-receive:v1',
      'chameleonkit-receive-index:v1',
      'chameleonkit-api-key:v1',
      'chameleonkit:balances-cache:v1',
      'chameleonkit:history-cache:v1',
      'chameleonkit:token-balances-cache:v1',
    'chameleonkit:token-balances-cache:v2',
      'chameleonkit:hero-total-cache:v1',
    ];
    for (const key of leftovers) localStorage.setItem(key, 'x');
    localStorage.setItem('chameleonkit-watch-only-xpubs', 'keep');
    deleteVault();
    for (const key of leftovers) {
      expect(localStorage.getItem(key)).toBeNull();
    }
    // Watch-only wallets are a separate wallet type and survive.
    expect(localStorage.getItem('chameleonkit-watch-only-xpubs')).toBe('keep');
    localStorage.clear();
  });
});
