// B12: Solana import candidates — both derivation schemes derived,
// scanned and classified. Expected addresses come from the Lane A
// bip_utils oracle on the published ripple fixture (public test
// data, never for funds); Phantom i >= 1 is cross-checked against
// the live Chameleonkit account derivation it must equal.
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  deriveAddressAt,
  deriveAddressesAt,
  deriveSolanaImportCandidates,
  type SolanaImportCandidate,
} from './core';
import {
  SOLANA_DERIVATION_KEY,
  clearSolanaDerivationSelection,
  getSolanaDerivationSelection,
  setSolanaDerivationSelection,
  solanaDerivationPath,
} from './solana-derivation';
import { signSolOffline } from './send';
import {
  formatSolLamports,
  scanSolanaImportCandidates,
  solanaScanMatches,
  type SolanaCandidateProbe,
} from './solana-import-scan';

const RIPPLE_MNEMONIC =
  'ripple scissors kick mammal hire column oak again sun offer wealth tomorrow wagon turn fatal';

describe('B12: deriveSolanaImportCandidates', () => {
  it('offers the Chameleonkit path and the Phantom template i = 0..3', async () => {
    const candidates = await deriveSolanaImportCandidates(RIPPLE_MNEMONIC, '');
    expect(candidates.map((c) => c.path)).toEqual([
      "m/44'/501'/0'",
      "m/44'/501'/0'/0'",
      "m/44'/501'/1'/0'",
      "m/44'/501'/2'/0'",
      "m/44'/501'/3'/0'",
    ]);
    expect(candidates.map((c) => c.scheme)).toEqual([
      'chameleonkit',
      'phantom',
      'phantom',
      'phantom',
      'phantom',
    ]);
    // Every candidate is a distinct address.
    expect(new Set(candidates.map((c) => c.address)).size).toBe(
      candidates.length,
    );
  });

  it('Chameleonkit candidate is account 1 exactly; Phantom i >= 1 is Chameleonkit account i', async () => {
    const candidates = await deriveSolanaImportCandidates(RIPPLE_MNEMONIC, '');
    const [chameleonkit, phantom0, phantom1, phantom2, phantom3] = candidates;
    // Lane A oracle values for the ripple fixture.
    expect(chameleonkit?.address).toBe('DrKpwo8t8SihRstTGNeeEHu1PAcu6QThyvegqDMXiroF');
    expect(chameleonkit?.usedByChameleonkit).toBe(true);
    expect(chameleonkit?.chameleonkitAccount).toBe(0);
    expect(phantom1?.address).toBe(
      'BZbH77EFbwUfzYhz89qvnQdrx8y1tXxofJNbj7YsjqUj',
    );
    for (const phantom of [phantom1, phantom2, phantom3]) {
      expect(phantom?.chameleonkitAccount).toBe(phantom?.accountIndex);
      const account = await deriveAddressesAt(
        RIPPLE_MNEMONIC,
        '',
        phantom?.accountIndex ?? -1,
        0,
      );
      expect(phantom?.address).toBe(account.sol);
    }
    // Phantom account 1 is the orphan: no Chameleonkit account derives it.
    expect(phantom0?.chameleonkitAccount).toBeNull();
    expect(phantom0?.usedByChameleonkit).toBe(false);
    expect(phantom0?.address).not.toBe(chameleonkit?.address);
  });
});

describe('B12: persisted Phantom selection is spendable', () => {
  // Node test environment: stub the one storage the selection uses.
  const store = new Map<string, string>();
  beforeEach(() => {
    store.clear();
    Object.defineProperty(globalThis, 'localStorage', {
      configurable: true,
      value: {
        getItem: (key: string) => store.get(key) ?? null,
        setItem: (key: string, value: string) => {
          store.set(key, value);
        },
        removeItem: (key: string) => {
          store.delete(key);
        },
      },
    });
  });
  afterEach(() => {
    clearSolanaDerivationSelection();
    Reflect.deleteProperty(globalThis, 'localStorage');
  });

  it('defaults to legacy, persists phantom, and only moves account 1 index 0', () => {
    clearSolanaDerivationSelection();
    expect(getSolanaDerivationSelection()).toBe('chameleonkit');
    expect(solanaDerivationPath(0, 0, "m/44'/501'/0'")).toBe(
      "m/44'/501'/0'",
    );
    setSolanaDerivationSelection('phantom');
    expect(localStorage.getItem(SOLANA_DERIVATION_KEY)).toBe('phantom');
    expect(getSolanaDerivationSelection()).toBe('phantom');
    expect(solanaDerivationPath(0, 0, "m/44'/501'/0'")).toBe(
      "m/44'/501'/0'/0'",
    );
    // Account 2+ and rotation keep their existing paths.
    expect(solanaDerivationPath(1, 0, "m/44'/501'/1'/0'")).toBe(
      "m/44'/501'/1'/0'",
    );
    expect(solanaDerivationPath(0, 1, "m/44'/501'/0'/0'/1'")).toBe(
      "m/44'/501'/0'/0'/1'",
    );
    // A corrupt record reads as legacy, never as a moved address.
    localStorage.setItem(SOLANA_DERIVATION_KEY, 'garbage');
    expect(getSolanaDerivationSelection()).toBe('chameleonkit');
    setSolanaDerivationSelection('chameleonkit');
    expect(localStorage.getItem(SOLANA_DERIVATION_KEY)).toBeNull();
  });

  it('account-1 derivation and signing follow the Phantom choice', async () => {
    const candidates = await deriveSolanaImportCandidates(RIPPLE_MNEMONIC, '');
    const [chameleonkit, phantom0, phantom1] = candidates;
    clearSolanaDerivationSelection();
    expect(await deriveAddressAt(RIPPLE_MNEMONIC, '', 'sol', 0, 0)).toBe(
      chameleonkit?.address,
    );
    setSolanaDerivationSelection('phantom');
    try {
      // The shown account-1 address IS the Phantom address now…
      expect(await deriveAddressAt(RIPPLE_MNEMONIC, '', 'sol', 0, 0)).toBe(
        phantom0?.address,
      );
      // …account 2 is unmoved…
      expect(await deriveAddressAt(RIPPLE_MNEMONIC, '', 'sol', 1, 0)).toBe(
        phantom1?.address,
      );
      // …candidates still derive on their explicit paths…
      const again = await deriveSolanaImportCandidates(RIPPLE_MNEMONIC, '');
      expect(again.map((c) => c.address)).toEqual(
        candidates.map((c) => c.address),
      );
      // …and offline Solana signing spends FROM the Phantom
      // address with its own key (the signer refuses any key whose
      // public key does not match the sending address). Disposable
      // fixture phrase, dummy blockhash, never broadcast.
      const signed = await signSolOffline(
        RIPPLE_MNEMONIC,
        '',
        chameleonkit!.address,
        '1000',
        '11111111111111111111111111111111',
      );
      expect(signed.ok).toBe(true);
      if (signed.ok) expect(signed.from).toBe(phantom0?.address);
    } finally {
      clearSolanaDerivationSelection();
    }
    expect(await deriveAddressAt(RIPPLE_MNEMONIC, '', 'sol', 0, 0)).toBe(
      chameleonkit?.address,
    );
  });
});

function candidate(address: string): SolanaImportCandidate {
  return {
    path: `m/44'/501'/${address}'/0'`,
    label: address,
    address,
    usedByChameleonkit: false,
    scheme: 'phantom',
    accountIndex: 0,
    chameleonkitAccount: null,
  };
}

describe('B12: scanSolanaImportCandidates', () => {
  it('classifies match by balance, match by history, empty and unknown', async () => {
    const probes: Record<string, SolanaCandidateProbe> = {
      funded: { lamports: '1500000000', hasHistory: true },
      // Token-only / spent-down wallet: 0 SOL but real activity.
      historyOnly: { lamports: '0', hasHistory: true },
      empty: { lamports: '0', hasHistory: false },
      // Balance read, history failed: never reported as empty.
      partial: { lamports: '0', hasHistory: null },
      unreadable: { lamports: null, hasHistory: null },
    };
    const scans = await scanSolanaImportCandidates(
      Object.keys(probes).map(candidate),
      async (address) => {
        const probe = probes[address];
        if (probe === undefined) throw new Error('no probe');
        return probe;
      },
    );
    expect(scans.map((s) => s.status)).toEqual([
      'match',
      'match',
      'empty',
      'unknown',
      'unknown',
    ]);
    expect(solanaScanMatches(scans).map((s) => s.candidate.address)).toEqual([
      'funded',
      'historyOnly',
    ]);
  });

  it('a throwing probe is unknown and does not hide the other candidates', async () => {
    const scans = await scanSolanaImportCandidates(
      [candidate('boom'), candidate('funded')],
      async (address) => {
        if (address === 'boom') throw new Error('RPC down');
        return { lamports: '1', hasHistory: false };
      },
    );
    expect(scans.map((s) => s.status)).toEqual(['unknown', 'match']);
  });

  it('formats lamports as trimmed SOL', () => {
    expect(formatSolLamports('0')).toBe('0');
    expect(formatSolLamports('1000000000')).toBe('1');
    expect(formatSolLamports('1500000000')).toBe('1.5');
    expect(formatSolLamports('1')).toBe('0.000000001');
    expect(formatSolLamports('1234567890123')).toBe('1234.567890123');
    expect(formatSolLamports('not-a-number')).toBe('unknown');
  });
});
