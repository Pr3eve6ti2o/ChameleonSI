// @vitest-environment jsdom

import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { createRoot } from 'react-dom/client';
import { act } from 'react-dom/test-utils';
import { App } from '../app/app';
import { createVault, deleteVault } from '../wallet/vault';
import { setPassphraseUsed } from '../wallet/passphrase';
import {
  ALL_CHAIN_PROFILE_IDS,
  TEST_VAULT_PROFILE_IDS,
} from '../state/test-helpers';

// Recovery phrase screen under /mnemonic-backup. Backup shares
// were removed: no shares tab, and /backup-shares redirects here.
// The reveal is password-only; the vault itself is real, so the
// password and key flows are exercised for real.
// jsdom has no matchMedia; the vendored theme toggle reads it on mount.
if (typeof window.matchMedia !== 'function') {
  window.matchMedia = () =>
    ({
      matches: false,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
    }) as unknown as MediaQueryList;
}

const testGlobal = globalThis as typeof globalThis & {
  IS_REACT_ACT_ENVIRONMENT?: boolean;
};

// Standard public BIP-39 test vector — disposable test data, never a real secret.
const TEST_MNEMONIC =
  'abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about';
const TEST_PASSWORD = 'correct horse battery staple';

// A vault created with only the original four profiles (the
// layout-rebuild fixture): the screen must still list all seven
// profiles the wallet uses, marking the three missing ones as not
// stored with this vault.
const TEST_PROFILES = [
  'chameleonkit-btc-bip84-v1',
  'chameleonkit-evm-bip44-v1',
  'chameleonkit-trx-bip44-v1',
  'chameleonkit-ton-v4r2-v1',
];

// Every distinct derivation profile across all 84 supported chains —
// the same dedup the create and import flows store in the vault.
// 1C-F16: the full profile list lives in the shared helper now
// (registry-derived, so it cannot drift from the chain table) — the
// hand-kept 27-string copy is gone. The four-profile TEST_PROFILES
// fixture above stays: one test's whole point is a vault created
// with only the original four.

async function mountApp(path: string) {
  const previousUrl = window.location.href;
  const previousState = window.history.state;
  const previousActEnvironment = testGlobal.IS_REACT_ACT_ENVIRONMENT;
  const div = document.createElement('div');
  document.body.appendChild(div);
  const root = createRoot(div);
  testGlobal.IS_REACT_ACT_ENVIRONMENT = true;
  window.history.pushState({}, '', path);
  await act(async () => {
    root.render(<App />);
  });
  // The backup screen is lazy-loaded: wait for the Suspense fallback to
  // clear before the tests assert on its content.
  await act(async () => {
    for (let i = 0; i < 40 && div.textContent?.includes('Loading…'); i++) {
      await new Promise((resolve) => setTimeout(resolve, 50));
    }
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
        window.history.replaceState(previousState, '', previousUrl);
        if (previousActEnvironment === undefined) {
          delete testGlobal.IS_REACT_ACT_ENVIRONMENT;
        } else {
          testGlobal.IS_REACT_ACT_ENVIRONMENT = previousActEnvironment;
        }
      }
    },
  };
}

function setInputValue(input: HTMLInputElement, value: string): void {
  const setter = Object.getOwnPropertyDescriptor(
    window.HTMLInputElement.prototype,
    'value',
  )?.set;
  if (!setter) throw new Error('no input value setter');
  setter.call(input, value);
  input.dispatchEvent(new Event('input', { bubbles: true }));
}


function findButton(div: HTMLDivElement, text: string): HTMLButtonElement {
  const button = [...div.querySelectorAll('button')].find(
    (candidate) => candidate.textContent === text,
  );
  if (!button) throw new Error(`button not found: ${text}`);
  return button as HTMLButtonElement;
}

async function waitForText(
  div: HTMLDivElement,
  text: string,
  attempts = 160,
): Promise<void> {
  for (let i = 0; i < attempts; i += 1) {
    if (div.textContent?.includes(text)) return;
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 50));
    });
  }
  throw new Error(`timed out waiting for text: ${text}`);
}

async function openPasswordStage(
  div: HTMLDivElement,
): Promise<HTMLInputElement> {
  await act(async () => {
    findButton(div, 'Reveal phrase').click();
  });
  const password = div.querySelector(
    '#reveal-password',
  ) as HTMLInputElement;
  expect(password).not.toBeNull();
  return password;
}

async function verifyPassword(
  div: HTMLDivElement,
  value: string,
): Promise<void> {
  const password = div.querySelector(
    '#reveal-password',
  ) as HTMLInputElement;
  await act(async () => {
    setInputValue(password, value);
  });
  await act(async () => {
    findButton(div, 'Verify').click();
  });
}


function phrasePanel(div: HTMLDivElement): Element {
  const panel = div.querySelector('#backup-panel');
  expect(panel).not.toBeNull();
  return panel as Element;
}

describe.sequential('BackupScreen (recovery phrase only)', () => {
  beforeEach(() => {
    localStorage.clear();
    deleteVault();
  });

  afterEach(() => {
    localStorage.clear();
    deleteVault();
  });

  it('shows one empty state without a vault, with no tabs', async () => {
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      expect(div.textContent).toContain('Nothing to back up yet.');
      expect(div.textContent).toContain('Create wallet');
      expect(div.querySelector('[role="tablist"]')).toBeNull();
      expect(div.textContent).not.toContain('Recovery profiles');
      expect(div.textContent).not.toContain('Reveal phrase');
    } finally {
      await cleanup();
    }
  });

  it('lists the stored recovery profiles with a vault', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      expect(div.textContent).toContain('Recovery profiles');
      for (const profileId of TEST_VAULT_PROFILE_IDS) {
        expect(div.textContent).toContain(profileId);
      }
      // The per-row note (Lane D row 153 shortened the disclosure
      // intro to one line, so the old intro clause is gone by design).
      expect(div.textContent).toContain(
        'Not stored — different addresses on restore',
      );
      expect(div.textContent).toContain('Back up the profile names with the words.');
      expect(div.textContent).toContain('On paper');
      expect(div.textContent).toContain('Never photographed');
      // UX-major Lane 5: the backup reads as one ordered path, with a
      // testable recovery step (restore in a fresh profile).
      expect(div.textContent).toContain('Write them down, in order, on paper.');
      expect(div.textContent).not.toContain('Reveal the words below.');
      // S3-A: the quiz step is gone.
      expect(div.textContent).not.toContain('Answer three safety questions.');
      expect(div.textContent).toContain('Test recovery in a fresh browser profile');
    } finally {
      await cleanup();
    }
  });

  it('warns that the recovery words alone are not the backup when a BIP-39 passphrase is used', async () => {
    // W-07 (audit fix): the card used to say "Your 24 words are the
    // only backup" even for a wallet created with a BIP-39 passphrase —
    // but the same words without the exact passphrase restore a
    // different wallet. The card must say so.
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    setPassphraseUsed(true);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      expect(div.textContent).toContain(
        'Your words plus passphrase are the backup.',
      );
      expect(div.textContent).toContain(
        'words alone restore a different wallet',
      );
    } finally {
      await cleanup();
    }
  });

  it('keeps the backup guidance as one compact list, not the same facts twice', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const text = div.textContent ?? '';
      expect(text).toContain('On paper');
      expect(text).toContain('Never photographed');
      expect(text).toContain(
        "Reminders, not proof — the app can't verify them.",
      );
      // F3 (polish, I-09): the en-dash markers are gone — they read as
      // unchecked boxes on a list the app cannot verify.
      const guidance = div.querySelector('[aria-label="Backup guidance"]');
      expect(guidance?.textContent).not.toContain('–');
      // The long bulleted list said the same four facts as the compact
      // list; it is deleted, not shortened.
      expect(text).not.toContain(
        'The 24 words you wrote down when the wallet was created',
      );
      expect(text).not.toContain('Guidance. Not verified by this app.');
    } finally {
      await cleanup();
    }
  });

  it('lays the phrase panel in one column on desktop widths, keeping profiles and guidance as single-column stacks (S1)', async () => {
    // S1 (single-column stacked): the phrase tab is one column at every
    // width. The recovery profiles and guidance checklist stay
    // single-column divide-y stacks - gridding them would break their
    // dividers.
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const root = phrasePanel(div);
      expect(root?.className).toContain('space-y-4');
      expect(root?.className).not.toContain('lg:grid');
      expect(root?.className).not.toContain('lg:grid-cols-2');
      expect(root?.className).not.toMatch(/(^|\s)grid-cols-2(\s|$)/);
      const intro = [...root?.querySelectorAll('div[data-slot="card"]') ?? []].find((el) =>
        el.textContent?.includes('only backup'),
      ) as HTMLElement | undefined;
      expect(intro).not.toBeUndefined();
      expect(intro?.className).not.toContain('lg:col-span-2');
      const profiles = div.querySelector('[aria-labelledby="backup-profiles"]');
      const list = profiles?.querySelector('ul');
      expect(list).not.toBeNull();
      expect(list?.className).toContain('divide-y');
      expect(list?.className).not.toContain('lg:grid');
      const guidance = div.querySelector('[aria-label="Backup guidance"]');
      const guideList = [...(guidance?.querySelectorAll('ul') ?? [])].find((el) =>
        el.className.includes('divide-y'),
      );
      expect(guideList).not.toBeUndefined();
      expect(guideList?.className).toContain('divide-y');
      expect(guideList?.className).not.toContain('lg:grid-cols-2');
    } finally {
      await cleanup();
    }
  });

  it('hides the reveal section without a vault', async () => {
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      expect(div.textContent).not.toContain('Reveal phrase');
    } finally {
      await cleanup();
    }
  });

  it('shows every distinct recovery profile, with the EVM chains collapsed to one Ethereum row', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_PROFILES);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const text = div.textContent ?? '';
      // The sixty chains with an EVM chain id share one profile, so Ethereum appears once.
      expect((text.match(/Ethereum/g) ?? []).length).toBe(1);
      // Solana, Litecoin and Dogecoin have their own profiles: they get
      // their own rows. A vault created with only the original four
      // profiles honestly marks them as not stored with this vault.
      expect(text).toContain('Solana');
      expect(text).toContain('Litecoin');
      expect(text).toContain('Dogecoin');
      expect(text).toContain('chameleonkit-sol-bip44-v1');
      expect(text).toContain('chameleonkit-ltc-bip84-v1');
      expect(text).toContain('chameleonkit-doge-bip44-v1');
      const profiles = div.querySelector('[aria-labelledby="backup-profiles"]');
      expect(profiles?.querySelectorAll('li').length).toBe(30);
    } finally {
      await cleanup();
    }
  });

  it('names every recovery profile in plain words, not bare internal IDs', async () => {
    // F3 (polish, I-07): 20 of 30 rows used to show only an internal
    // ID ("chameleonkit-cosmos-bip44-v1") while the screen tells the user to
    // "back up the profile names". Every row now leads with a human
    // name; the ID stays as small secondary text.
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, ALL_CHAIN_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const text = div.textContent ?? '';
      for (const name of [
        'Bitcoin',
        'Ethereum',
        'TRON',
        'TON',
        'Solana',
        'Litecoin',
        'Dogecoin',
        'Cosmos Hub',
        'Osmosis',
        'XRP Ledger',
        'Stellar',
        'Polkadot',
        'NEAR Protocol',
        'Aptos',
        'Tezos',
        'Algorand',
        'Hedera',
        'Injective',
        'Celestia',
        'dYdX',
        'Sei (Cosmos)',
        'Axelar',
        'Noble',
        'Juno',
        'Cardano',
        'Kaspa',
        'Starknet',
      ]) {
        expect(text).toContain(name);
      }
      // The IDs are still in the DOM as secondary text (restore logs
      // show them), but no row is a bare ID any more: each list item
      // carries a human name first.
      const profiles = div.querySelector('[aria-labelledby="backup-profiles"]');
      const items = [...(profiles?.querySelectorAll('li') ?? [])];
      expect(items).toHaveLength(30);
      for (const item of items) {
        const name = item.querySelector('span > span')?.textContent ?? '';
        expect(name).not.toMatch(/^chameleonkit-/);
      }
    } finally {
      await cleanup();
    }
  });

  it('states the stored-profiles note once, above the list', async () => {
    // F3 (polish, I-08): "Stored with this vault." used to repeat on
    // all 30 rows. One line above the list says it; rows only carry a
    // note when they are NOT stored.
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, ALL_CHAIN_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const text = div.textContent ?? '';
      expect(text).toContain('30 of 30 stored.');
      expect((text.match(/Stored with this vault\./g) ?? []).length).toBe(0);
    } finally {
      await cleanup();
    }
  });

  it('marks all thirty profiles stored for a vault created with them', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, ALL_CHAIN_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const text = div.textContent ?? '';
      for (const profileId of ALL_CHAIN_PROFILE_IDS) {
        expect(text).toContain(profileId);
      }
      expect(text).not.toContain('Not stored with this vault');
      const profiles = div.querySelector('[aria-labelledby="backup-profiles"]');
      expect(profiles?.querySelectorAll('li').length).toBe(30);
    } finally {
      await cleanup();
    }
  });

  it('requires the password before the phrase, and has no quiz', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      expect(div.textContent).toContain('Reveal phrase');
      expect(div.querySelector('#reveal-password')).toBeNull();
      await openPasswordStage(div);
      expect(div.querySelector('label[for="reveal-password"]')?.textContent).toBe('Password');
      expect(div.textContent).not.toContain('abandon');
      await verifyPassword(div, 'wrong password');
      await waitForText(div, 'Incorrect password.');
      expect(div.textContent).not.toContain('abandon');
      // The quiz is gone entirely: no question, no Show button gating.
      expect(div.textContent).not.toContain('Answer all three questions');
      expect(div.textContent).not.toContain('Show recovery phrase');
      expect(div.textContent).not.toContain('If someone else learns your 24 words');
    } finally {
      await cleanup();
    }
  });

  // Password verification runs a 600k-iteration PBKDF2 trial decrypt,
  // which can take several seconds while the full suite runs in parallel
  // workers.
  it('reveals on the password alone, marks the wallet backed up, and hides cleanly', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      expect(div.textContent).not.toContain('Backup step done');
      await openPasswordStage(div);
      await verifyPassword(div, TEST_PASSWORD);
      await waitForText(div, 'Hide phrase');
      expect(div.textContent).toContain('abandon');
      expect(div.textContent).toContain('about');
      // Revealing marks the wallet backed up.
      expect(div.textContent).toContain('Backup step done');
      // B38: no copy-mnemonic action; the clipboard-manager warning
      // sits with the revealed phrase instead.
      expect(
        [...div.querySelectorAll('button')].some((b) =>
          (b.getAttribute('aria-label') ?? '').startsWith('Copy all'),
        ),
      ).toBe(false);
      expect(div.textContent).toContain('Clipboard managers');

      // Hiding clears the phrase from the screen.
      await act(async () => {
        findButton(div, 'Hide phrase').click();
      });
      expect(div.textContent).not.toContain('abandon');
      expect(div.textContent).toContain('Reveal phrase');
      // The backed-up state stays: hiding is not un-backing-up.
      expect(div.textContent).toContain('Backup step done');
    } finally {
      await cleanup();
    }
  }, 30000);

  // Password verification runs a 600k-iteration PBKDF2 trial decrypt,
  // which can take several seconds while the full suite runs in parallel
  // workers.
  it('shows the revealed words three across on desktop widths', async () => {
    // P3-A (style B): the revealed 24-word grid is three across at
    // desktop, not four. Four across squeezed 8-letter words to an
    // ellipsis in this half-width column ("indica…", CDP-verified at
    // 1280px) — a recovery word must never be visually cut. Below lg
    // it stays two across, then three at sm.
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      await openPasswordStage(div);
      await verifyPassword(div, TEST_PASSWORD);
      await waitForText(div, 'Hide phrase');
      const words = [...div.querySelectorAll('ol')].find((el) =>
        el.textContent?.includes('abandon'),
      );
      expect(words?.className).not.toContain('lg:grid-cols-4');
      expect(words?.className).toContain('sm:grid-cols-3');
      expect(words?.className).toContain('grid-cols-2');
    } finally {
      await cleanup();
    }
  }, 30000);

  it('gives the phrase links and disclosures 44px touch targets (Lane 4B, mobile shell)', async () => {
    // jsdom does no layout, so the test asserts the classes that set
    // the height: summaries take min-h-11 + py-3.5, inline links take
    // py-3.5 with -my-3.5, the footer link takes min-h-11.
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup');
    try {
      const importLink = div.querySelector('a[href="/import-wallet"]');
      expect(importLink?.textContent).toContain('Import wallet');
      expect(importLink?.className).toContain('py-3.5');
      expect(importLink?.className).toContain('-my-3.5');
      const profiles = [...div.querySelectorAll('summary')].find((s) =>
        s.textContent?.includes('Show profiles'),
      );
      expect(profiles).not.toBeUndefined();
      expect(profiles?.className).toContain('min-h-11');
      expect(profiles?.className).toContain('py-3.5');
      const back = [...div.querySelectorAll('a[href="/"]')].find((a) =>
        a.textContent?.trim() === 'Back',
      );
      expect(back).not.toBeUndefined();
      expect(back?.className).toContain('min-h-11');
    } finally {
      await cleanup();
    }
  });

  it('has no backup shares: ?tab=shares still shows the recovery phrase only', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/mnemonic-backup?tab=shares');
    try {
      expect(div.textContent).toContain('Recovery phrase');
      expect(div.textContent).not.toContain('Backup shares');
      expect(div.textContent).not.toContain('Create shares');
      expect(div.textContent).not.toContain('Check shares');
      expect(div.querySelector('[role="tablist"]')).toBeNull();
    } finally {
      await cleanup();
    }
  });

  it('redirects the old /backup-shares route to the recovery phrase', async () => {
    await createVault(TEST_MNEMONIC, TEST_PASSWORD, TEST_VAULT_PROFILE_IDS);
    const { div, cleanup } = await mountApp('/backup-shares');
    try {
      await waitForText(div, 'Recovery phrase');
      expect(window.location.pathname).toBe('/mnemonic-backup');
      expect(window.location.search).toBe('');
      expect(div.textContent).not.toContain('Create shares');
    } finally {
      await cleanup();
    }
  });
});
