/**
 * B12: scan the Solana import candidates (Chameleonkit legacy path plus the
 * Phantom m/44'/501'/i'/0' template) for funds/activity so the import
 * screen can show which address actually matches the restored
 * phrase's history, instead of leaving the user to compare addresses
 * by eye.
 *
 * The scan runs only when the user asks for it on the import screen:
 * it sends the candidate addresses (public data, never the phrase)
 * to the Solana RPC endpoints. A candidate is a match when it holds
 * SOL or has any transaction history (a token-only wallet can hold
 * 0 SOL, so balance alone would miss it). Partial answers stay
 * 'unknown' — a failed check is never reported as empty.
 */
import { createSolanaAdapter } from './adapters/sol';
import type { SolanaImportCandidate } from './core';

export interface SolanaCandidateProbe {
  /** Lamport balance as a decimal string, or null when unchecked. */
  lamports: string | null;
  /** True/false when history was read, null when unchecked. */
  hasHistory: boolean | null;
}

export type SolanaCandidateScanStatus = 'match' | 'empty' | 'unknown';

export interface SolanaCandidateScan {
  candidate: SolanaImportCandidate;
  status: SolanaCandidateScanStatus;
  lamports: string | null;
  hasHistory: boolean | null;
}

export type SolanaCandidateProbeFn = (
  address: string,
) => Promise<SolanaCandidateProbe>;

function classify(probe: SolanaCandidateProbe): SolanaCandidateScanStatus {
  let lamports: bigint | null = null;
  if (probe.lamports !== null && /^\d+$/.test(probe.lamports)) {
    lamports = BigInt(probe.lamports);
  }
  if ((lamports !== null && lamports > 0n) || probe.hasHistory === true) {
    return 'match';
  }
  if (lamports === 0n && probe.hasHistory === false) {
    return 'empty';
  }
  return 'unknown';
}

/**
 * Probe every candidate (in parallel) and classify each one. A probe
 * that throws classifies its candidate 'unknown'; the rest still
 * report. Order matches the input order.
 */
export async function scanSolanaImportCandidates(
  candidates: readonly SolanaImportCandidate[],
  probe: SolanaCandidateProbeFn = defaultSolanaCandidateProbe,
): Promise<SolanaCandidateScan[]> {
  return Promise.all(
    candidates.map(async (candidate) => {
      let result: SolanaCandidateProbe;
      try {
        result = await probe(candidate.address);
      } catch {
        result = { lamports: null, hasHistory: null };
      }
      return {
        candidate,
        status: classify(result),
        lamports: result.lamports,
        hasHistory: result.hasHistory,
      };
    }),
  );
}

/** The candidates the scan proved hold funds or activity. */
export function solanaScanMatches(
  scans: readonly SolanaCandidateScan[],
): SolanaCandidateScan[] {
  return scans.filter((scan) => scan.status === 'match');
}

/** Lamports as a trimmed SOL decimal, e.g. "1500000000" -> "1.5". */
export function formatSolLamports(lamports: string): string {
  if (!/^\d+$/.test(lamports)) return 'unknown';
  const value = BigInt(lamports);
  const whole = value / 1_000_000_000n;
  const fraction = (value % 1_000_000_000n)
    .toString()
    .padStart(9, '0')
    .replace(/0+$/, '');
  return fraction === '' ? whole.toString() : `${whole}.${fraction}`;
}

/**
 * Live probe over the Solana adapter: native balance plus a
 * one-entry history read. Either leg failing leaves that field null
 * so the candidate classifies 'unknown' rather than 'empty', unless
 * the other leg already proves a match.
 */
export async function defaultSolanaCandidateProbe(
  address: string,
): Promise<SolanaCandidateProbe> {
  const adapter = createSolanaAdapter();
  const [balance, history] = await Promise.all([
    adapter.getBalance(address),
    adapter.getHistory(address, 1),
  ]);
  return {
    lamports:
      balance.status === 'ok' ? balance.data.valueBaseUnits : null,
    hasHistory: history.status === 'ok' ? history.data.length > 0 : null,
  };
}
