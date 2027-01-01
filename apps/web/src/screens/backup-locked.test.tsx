// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest';
import { createRoot } from 'react-dom/client';
import { act } from 'react-dom/test-utils';
import { MemoryRouter } from 'react-router';
import { BackupScreen } from './backup';
import { useWallet } from '../state/wallet-context';
import { createVault, deleteVault } from '../wallet/vault';

// Backup shares were removed: even a locked vault landing on the
// old ?tab=shares link gets the recovery phrase screen only —
// no shares tab, no create/check shares controls.
vi.mock('../state/wallet-context', () => ({
  useWallet: vi.fn(),
}));

const testGlobal = globalThis as typeof globalThis & {
  IS_REACT_ACT_ENVIRONMENT?: boolean;
};

// Standard public BIP-39 test vector — disposable test data, never a real secret.
const TEST_MNEMONIC =
  'abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about';
const TEST_PASSWORD = 'test-password-123';

async function mountScreen() {
  const div = document.createElement('div');
  document.body.appendChild(div);
  const root = createRoot(div);
  const previousActEnvironment = testGlobal.IS_REACT_ACT_ENVIRONMENT;
  testGlobal.IS_REACT_ACT_ENVIRONMENT = true;
  await act(async () => {
    root.render(
      <MemoryRouter initialEntries={['/mnemonic-backup?tab=shares']}>
        <BackupScreen />
      </MemoryRouter>,
    );
  });
  return {
    div,
    cleanup: async () => {
      try {
        await act(async () => {
          root.unmount();
        });
      } finally {
        div.remove();
        if (previousActEnvironment === undefined) {
          delete testGlobal.IS_REACT_ACT_ENVIRONMENT;
        } else {
          testGlobal.IS_REACT_ACT_ENVIRONMENT = previousActEnvironment;
        }
      }
    },
  };
}

describe('BackupScreen (locked vault, shares removed)', () => {
  it('locked: ?tab=shares shows the recovery phrase only, no shares controls', async () => {
    localStorage.clear();
    deleteVault();
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, [
      'chameleonkit-evm-bip44-v1',
    ]);
    vi.mocked(useWallet).mockReturnValue({
      vaultState: 'locked',
    } as unknown as ReturnType<typeof useWallet>);
    const mounted = await mountScreen();
    try {
      const text = mounted.div.textContent ?? '';
      expect(text).toContain('Recovery phrase');
      expect(text).not.toContain('Backup shares');
      expect(text).not.toContain('Create shares');
      expect(text).not.toContain('Check shares');
      expect(mounted.div.querySelector('[role="tablist"]')).toBeNull();
    } finally {
      await mounted.cleanup();
      localStorage.clear();
      deleteVault();
    }
  });
});
