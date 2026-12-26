// B12: Solana import candidates — both derivation schemes derived,
// scanned and classified. Expected addresses come from the Lane A
// bip_utils oracle on the published ripple fixture (public test
// data, never for funds); Phantom i >= 1 is cross-checked against
// the live Bawa account derivation it must equal.
import { describe, expect, it } from 'vitest';
import {
  deriveAddressesAt,
  deriveSolanaImportCandidates,
  type SolanaImportCandidate,
} from './core';
import {
  formatSolLamports,
  scanSolanaImportCandidates,
  solanaScanMatches,
  type SolanaCandidateProbe,
} from './solana-import-scan';

const RIPPLE_MNEMONIC =
  'ripple scissors kick mammal hire column oak again sun offer wealth tomorrow wagon turn fatal';

describe('B12: deriveSolanaImportCandidates', () => {
  it('offers the Bawa path and the Phantom template i = 0..3', async () => {
    const candidates = await deriveSolanaImportCandidates(RIPPLE_MNEMONIC, '');
    expect(candidates.map((c) => c.path)).toEqual([
      "m/44'/501'/0'",
      "m/44'/501'/0'/0'",
      "m/44'/501'/1'/0'",
      "m/44'/501'/2'/0'",
      "m/44'/501'/3'/0'",
    ]);
    expect(candidates.map((c) => c.scheme)).toEqual([
      'bawa',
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

  it('Bawa candidate is account 1 exactly; Phantom i >= 1 is Bawa account i', async () => {
    const candidates = await deriveSolanaImportCandidates(RIPPLE_MNEMONIC, '');
    const [bawa, phantom0, phantom1, phantom2, phantom3] = candidates;
    // Lane A oracle values for the ripple fixture.
    expect(bawa?.address).toBe('DrKpwo8t8SihRstTGNeeEHu1PAcu6QThyvegqDMXiroF');
    expect(bawa?.usedByBawa).toBe(true);
    expect(bawa?.bawaAccount).toBe(0);
    expect(phantom1?.address).toBe(
      'BZbH77EFbwUfzYhz89qvnQdrx8y1tXxofJNbj7YsjqUj',
    );
    for (const phantom of [phantom1, phantom2, phantom3]) {
      expect(phantom?.bawaAccount).toBe(phantom?.accountIndex);
      const account = await deriveAddressesAt(
        RIPPLE_MNEMONIC,
        '',
        phantom?.accountIndex ?? -1,
        0,
      );
      expect(phantom?.address).toBe(account.sol);
    }
    // Phantom account 1 is the orphan: no Bawa account derives it.
    expect(phantom0?.bawaAccount).toBeNull();
    expect(phantom0?.usedByBawa).toBe(false);
    expect(phantom0?.address).not.toBe(bawa?.address);
  });
});

function candidate(address: string): SolanaImportCandidate {
  return {
    path: `m/44'/501'/${address}'/0'`,
    label: address,
    address,
    usedByBawa: false,
    scheme: 'phantom',
    accountIndex: 0,
    bawaAccount: null,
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
