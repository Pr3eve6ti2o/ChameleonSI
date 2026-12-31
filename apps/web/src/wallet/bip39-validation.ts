// apps/web/src/wallet/bip39-validation.ts
/**
 * BIP-39 helpers. Read the roles before reusing an export — this file
 * is NOT one thing (L-46: the old header claimed the whole file was
 * validation / test-vector / docs use only, which was wrong):
 *
 * - PRODUCTION: splitMnemonicAndPassphrase — the import field's
 *   splitter (screens/import-wallet.tsx). It validates candidate
 *   prefixes with validateBip39Mnemonic, so that helper is on the
 *   production path too, through this function only.
 * - HELPERS (validation / test-vector / docs use): validateBip39Mnemonic,
 *   bip39SeedHex, generateBip39Mnemonic. No production screen calls
 *   them directly; production mnemonic handling — seed derivation,
 *   the vault — is Trust Wallet Core WASM (@trustwallet/wallet-core
 *   4.11.1), never this file.
 *
 * Never log a mnemonic or seed.
 */
import {
  entropyToMnemonic,
  generateMnemonic,
  mnemonicToSeedSync,
  validateMnemonic,
} from '@scure/bip39';
import { wordlist } from '@scure/bip39/wordlists/english.js';
import { normalizeMnemonic, normalizePassphrase } from './passphrase';

// BIP-39 compatibility requires 2048 PBKDF2 rounds; this is not a setting.
// @scure/bip39 applies this fixed iteration count internally.
export const BIP39_PBKDF2_ROUNDS = 2048;

export function validateBip39Mnemonic(mnemonic: string): boolean {
  try {
    return validateMnemonic(normalizeMnemonic(mnemonic), wordlist);
  } catch {
    return false;
  }
}

export function bip39SeedHex(mnemonic: string, passphrase = ''): string {
  if (!validateBip39Mnemonic(mnemonic)) {
    throw new Error('Invalid mnemonic.');
  }

  const seed = mnemonicToSeedSync(normalizeMnemonic(mnemonic), normalizePassphrase(passphrase));
  return Array.from(seed, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

export function generateBip39Mnemonic(
  strength: 128 | 256 = 256,
  entropy?: Uint8Array,
): string {
  if (entropy !== undefined) {
    const expectedLength = strength / 8;
    if (entropy.length !== expectedLength) {
      throw new Error(
        `Expected ${expectedLength} bytes of entropy for ${strength}-bit strength.`,
      );
    }
    return entropyToMnemonic(entropy, wordlist);
  }

  return generateMnemonic(wordlist, strength);
}

// Lane C, item 5: one import field takes every recovery-phrase form.
// A 12/15/18/21/24-word phrase is read as-is; anything longer splits at
// the single valid BIP-39 prefix — and the rest is the passphrase, so
// a 25-word paste (24 words + an extra word) works in the same field
// as a 24-word paste, with no second section. When more than one
// prefix validates the input is ambiguous and is refused (Phase 4,
// 3A F11): the old shortest-first rule silently restored the wrong
// wallet in ~11% of 24-word + passphrase pastes.
//
// Splitting rule, chosen so a mistyped phrase can never silently restore
// a DIFFERENT wallet: when the total word count is itself a valid
// BIP-39 count (12/15/18/21/24), the whole input must validate as that
// mnemonic — shorter prefixes are never tried. Only a total that is not
// a valid count splits at the longest valid prefix (a 12-word prefix
// passes its 4-bit checksum one time in sixteen, so trying it inside an
// exact-count input could restore the wrong wallet).
interface SplitMnemonic {
  mnemonic: string;
  passphrase: string;
}

const MNEMONIC_WORD_COUNTS = [24, 21, 18, 15, 12] as const;

// GU-11: BIP-39 words are unique in their first four letters, so a
// paste written in that shorthand — some wallets and steel backups
// record only four letters per word — expands deterministically.
// A token that is already a whole word stays itself (year, wave);
// a four-letter token that is no word expands to the one word it
// prefixes; anything else is left alone for validation to refuse.
// Only mnemonic words expand, never a passphrase tail.
const WORDLIST_SET = new Set(wordlist);
const FOUR_LETTER_PREFIX = new Map<string, string>();
for (const word of wordlist) {
  if (word.length > 4) FOUR_LETTER_PREFIX.set(word.slice(0, 4), word);
}

function expandMnemonicWords(words: readonly string[]): string[] {
  return words.map((raw) => {
    const word = raw.toLowerCase();
    if (WORDLIST_SET.has(word) || word.length !== 4) return word;
    return FOUR_LETTER_PREFIX.get(word) ?? word;
  });
}

export const IMPORT_PHRASE_HINT =
  'Enter a 12-, 15-, 18-, 21- or 24-word recovery phrase, with an extra word if your wallet uses one.';

export function splitMnemonicAndPassphrase(input: string): SplitMnemonic {
  const words = input.trim().split(/\s+/u).filter((word) => word.length > 0);

  if (words.length < 12) {
    throw new Error(
      'Enter a 12-, 15-, 18-, 21- or 24-word recovery phrase.',
    );
  }

  // An exact-count input is a plain mnemonic: it must validate whole.
  // Mnemonic words are case-normalised: mobile keyboards
  // autocapitalise the first word, and a capitalised or ALL-CAPS
  // paste of a valid phrase must restore, not refuse. Only the
  // mnemonic is normalised — a passphrase (below) stays case-exact.
  if (
    (MNEMONIC_WORD_COUNTS as readonly number[]).includes(words.length)
  ) {
    const candidate = normalizeMnemonic(
      expandMnemonicWords(words).join(' '),
    );
    if (validateBip39Mnemonic(candidate)) {
      return { mnemonic: candidate, passphrase: '' };
    }
    const detection = detectImportSchemes(input);
    const hint = detection.candidates.length > 0
      ? ' This could be: ' + detection.candidates.join(', ') +
        '. If it uses a passphrase, put the passphrase in its own field below and enter the exact phrase here.'
      : '';
    throw new Error(
      'That is not a valid recovery phrase (BIP-39). Check every word and try again.' + hint,
    );
  }

  // A longer input is a mnemonic plus a passphrase. Every plausible
  // prefix is checked and the split is accepted only when exactly one
  // prefix validates: when two validate the input is ambiguous (a
  // 24-word mnemonic whose first 12 words also pass their checksum,
  // or a 12-word mnemonic whose 24-word prefix passes) and either
  // order would silently restore the wrong wallet for one shape, so
  // the input is refused instead of guessed.
  const counts =
    words.length > 24
      ? ([12, 15, 18, 21, 24] as const)
      : MNEMONIC_WORD_COUNTS;
  const valid: { count: number; mnemonic: string }[] = [];
  for (const count of counts) {
    if (words.length < count) continue;
    const candidate = normalizeMnemonic(
      expandMnemonicWords(words.slice(0, count)).join(' '),
    );
    if (validateBip39Mnemonic(candidate)) {
      valid.push({ count, mnemonic: candidate });
    }
  }
  if (valid.length === 1) {
    const only = valid[0]!;
    return {
      mnemonic: only.mnemonic,
      passphrase: words.slice(only.count).join(' '),
    };
  }
  if (valid.length > 1) {
    throw new Error(
      'This phrase could be split more than one way into a recovery phrase and extra words. Enter the exact 12-, 15-, 18-, 21- or 24-word recovery phrase on its own.',
    );
  }

  // B11: a non-exact count with no valid BIP-39 prefix is exactly
  // where a Monero (25) or Electrum/Monero-legacy (13) phrase lands.
  // Name those candidates instead of a bare failure, and say plainly
  // that Chameleonkit cannot restore them as those schemes.
  const detection = detectImportSchemes(input);
  const hint = detection.candidates.length > 0
    ? ' This could be: ' + detection.candidates.join(', ') +
      '. Chameleonkit restores BIP-39 phrases only, so it cannot restore ' +
      'another scheme as that scheme.'
    : '';
  throw new Error(
    'That is not a valid recovery phrase. Check every word and try again.' + hint,
  );
}

/**
 * B11: which recovery schemes a paste could belong to. Several schemes
 * share word counts and wordlists, so a paste is never silently
 * assigned to one: the import screen shows these candidates and the
 * user confirms BIP-39 before anything is derived or saved.
 */
export interface ImportSchemeDetection {
  wordCount: number;
  bip39Valid: boolean;
  candidates: string[];
  /**
   * True when a BIP-39 reading actually exists AND another scheme
   * could own the same words, so restoring without asking would
   * silently choose BIP-39 (a valid-checksum 12-word Electrum seed,
   * a 24-word TON phrase that also passes the BIP-39 checksum, a
   * 25-word Monero phrase whose first 24 words validate, …). The
   * import screen must get an explicit BIP-39 confirmation then.
   * False when no BIP-39 reading exists: those pastes are refused
   * with the candidates named, never confirmed into a guess.
   *
   * Gate consistency (B11 residual): EVERY restorable reading is
   * gated, at every length. 12/15/24 have named rivals; 18/21 have
   * no common rival scheme, but the same wordlist can carry other
   * schemes and the tick is the only thing that makes the choice
   * the user's — exempting 18/21 (and the phrase-plus-passphrase
   * splits at 14/16/19/22/26+ words, which were never gated at
   * all) silently chose BIP-39 for exactly those pastes.
   */
  ambiguous: boolean;
}

/**
 * Rival schemes that share a mnemonic length and wordlist. 18/21
 * name no specific scheme — none is common — only the honest
 * possibility that the words belong to a different scheme.
 */
function rivalCandidates(mnemonicWordCount: number): string[] {
  switch (mnemonicWordCount) {
    case 12:
      // Electrum seeds use the same wordlist and a share of them
      // pass the 4-bit BIP-39 checksum; old Cardano (Byron)
      // phrases are 12 words. Listing these only on checksum
      // failure silently restored the wrong wallet for the
      // passing share.
      return ['Electrum (12 words)', 'Cardano (12 words)'];
    case 15:
      return ['Cardano (15 words)'];
    case 24:
      return ['TON native (24 words)', 'Cardano (24 words)'];
    case 18:
    case 21:
      return [
        `A different scheme using the same wordlist (${mnemonicWordCount} words)`,
      ];
    default:
      return [];
  }
}

export function detectImportSchemes(input: string): ImportSchemeDetection {
  // Normalise first so ideographic-space / fullwidth pastes detect
  // the same as the plain form the splitter accepts.
  // GU-11 shorthand expands here too, so a four-letter paste gets
  // the same candidates and the same confirmation gate as the
  // whole-word paste — never a silent BIP-39 choice.
  const words = expandMnemonicWords(
    normalizeMnemonic(input).trim().split(/\s+/u)
      .filter((w) => w.length > 0),
  );
  const allInList = words.length > 0 && words.every((w) => WORDLIST_SET.has(w));
  const exactCount = (MNEMONIC_WORD_COUNTS as readonly number[]).includes(
    words.length,
  );
  const bip39Valid = exactCount && validateBip39Mnemonic(words.join(' '));
  // A BIP-39 reading exists for an exact-count valid phrase, or for
  // a longer paste with exactly the split the importer would take:
  // one valid 12/15/18/21/24-word prefix plus extra words as the
  // passphrase. Zero valid prefixes is a refusal; two or more is
  // the splitter's ambiguous-split refusal — confirmation cannot
  // unblock either, so neither is gated as ambiguous here.
  const validPrefixes = exactCount
    ? []
    : MNEMONIC_WORD_COUNTS.filter(
        (count) =>
          words.length > count &&
          validateBip39Mnemonic(words.slice(0, count).join(' ')),
      );
  const splitPrefix =
    validPrefixes.length === 1 ? validPrefixes[0]! : null;
  const bip39Reading = bip39Valid || splitPrefix !== null;

  const candidates: string[] = [];
  if (words.length === 25) {
    candidates.push('Monero (25 words)', 'BIP-39 phrase plus passphrase');
  } else if (words.length === 13) {
    candidates.push('Electrum (13 words)', 'Monero legacy (13 words)');
  } else if (bip39Valid) {
    candidates.push('BIP-39', ...rivalCandidates(words.length));
  } else if (splitPrefix !== null) {
    candidates.push(
      'BIP-39 phrase plus passphrase',
      ...rivalCandidates(splitPrefix),
    );
  } else if (exactCount && allInList) {
    // Checksum failed: name the rivals the words could belong to,
    // so the refusal explains itself instead of blaming the words.
    candidates.push(...rivalCandidates(words.length));
  }
  const ambiguous = bip39Reading && candidates.length > 1;
  return { wordCount: words.length, bip39Valid, candidates, ambiguous };
}

/**
 * B03: parse the import form. When the separate passphrase field is
 * used, its value is byte-exact — leading, trailing and repeated
 * spaces are kept exactly as typed, matching how the passphrase was
 * set at creation — and the phrase field must hold the exact
 * recovery phrase on its own. With the field empty, the legacy
 * single-field split still accepts a pasted extra word.
 */
export function parseImportPhrase(
  phraseInput: string,
  separatePassphrase: string,
): SplitMnemonic {
  if (separatePassphrase.length === 0) {
    return splitMnemonicAndPassphrase(phraseInput);
  }
  const words = phraseInput.trim().split(/\s+/u).filter((w) => w.length > 0);
  if (!(MNEMONIC_WORD_COUNTS as readonly number[]).includes(words.length)) {
    throw new Error(
      'With a passphrase in its own field, enter the exact 12-, 15-, 18-, 21- or 24-word recovery phrase on its own.',
    );
  }
  const candidate = normalizeMnemonic(
    expandMnemonicWords(words).join(' '),
  );
  if (!validateBip39Mnemonic(candidate)) {
    const detection = detectImportSchemes(phraseInput);
    const hint = detection.candidates.length > 0
      ? ' This could be: ' + detection.candidates.join(', ') + '.'
      : '';
    throw new Error(
      'That is not a valid recovery phrase (BIP-39). Check every word and try again.' + hint,
    );
  }
  return { mnemonic: candidate, passphrase: separatePassphrase };
}
