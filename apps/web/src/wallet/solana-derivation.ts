/**
 * B12: the persisted Solana derivation selection for account 1.
 *
 * Chameleonkit's legacy account-1 Solana path is m/44'/501'/0'; Phantom's
 * account-1 path is m/44'/501'/0'/0'. No (account, index) pair in
 * Chameleonkit's account model derives the Phantom account-1 address, so a
 * Phantom restore used to be watch-only here — visible, never
 * spendable. When the user chooses the Phantom address at import,
 * this selection is persisted and every account-1/index-0 Solana
 * derivation and signature follows it instead: address derivation
 * (wallet/core.ts), the partial signer default, and Solana sending
 * (wallet/send.ts) all resolve through solanaDerivationPath, so the
 * address shown, the balance read and the key that signs can never
 * drift apart.
 *
 * Scope is deliberately narrow: only account 0 index 0 changes.
 * Account 2+ already derives on the Phantom template
 * (m/44'/501'/<account>'/0'), and receive rotation (index > 0) keeps
 * its existing paths, so no other address moves. The record is a
 * public derivation choice only — never a phrase, passphrase or key.
 * It is wallet-scoped storage: replaceVault/deleteVault clear it
 * (wallet/vault.ts WALLET_SCOPED_STORAGE_KEYS) and createVault
 * resets it, so a new phrase never inherits the previous wallet's
 * Solana address shape. Import sets it after saving, from the
 * candidate the user actually chose.
 */

export const SOLANA_DERIVATION_KEY = 'chameleonkit-solana-derivation:v1';

/** Phantom's account-1 Solana path. */
export const PHANTOM_SOLANA_ACCOUNT0_PATH = "m/44'/501'/0'/0'";

export type SolanaDerivationSelection = 'chameleonkit' | 'phantom';

/**
 * The stored selection. Absence, an unreadable store and any value
 * other than the exact 'phantom' marker all read as the legacy Chameleonkit
 * path — a corrupt record must never silently move the address.
 */
export function getSolanaDerivationSelection(): SolanaDerivationSelection {
  try {
    return globalThis.localStorage?.getItem(SOLANA_DERIVATION_KEY) ===
      'phantom'
      ? 'phantom'
      : 'chameleonkit';
  } catch {
    return 'chameleonkit';
  }
}

/**
 * Persist the selection. 'chameleonkit' is the default and is stored as
 * absence. Throws when storage refuses the write, so the import
 * screen can fall back to watch-only instead of claiming an address
 * is spendable when the choice would not survive a reload.
 */
export function setSolanaDerivationSelection(
  selection: SolanaDerivationSelection,
): void {
  if (selection === 'phantom') {
    globalThis.localStorage.setItem(SOLANA_DERIVATION_KEY, 'phantom');
  } else {
    globalThis.localStorage.removeItem(SOLANA_DERIVATION_KEY);
  }
}

export function clearSolanaDerivationSelection(): void {
  try {
    globalThis.localStorage?.removeItem(SOLANA_DERIVATION_KEY);
  } catch {
    // Best-effort: createVault/deleteVault cleanup must not fail on
    // an unavailable store; the read side defaults to legacy anyway.
  }
}

/**
 * Resolve the Solana derivation path for one (account, index): the
 * Phantom account-1 path when that selection is persisted, the
 * caller's base path (pathFor('sol', account, index)) otherwise.
 */
export function solanaDerivationPath(
  account: number,
  index: number,
  basePath: string,
  selection: SolanaDerivationSelection = getSolanaDerivationSelection(),
): string {
  return selection === 'phantom' && account === 0 && index === 0
    ? PHANTOM_SOLANA_ACCOUNT0_PATH
    : basePath;
}
