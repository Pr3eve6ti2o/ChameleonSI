// Durable issued-address registry (A002 residual, deep fix).
//
// The fresh-address counter (state/wallet-context.tsx) and the
// discovered-receive record (wallet/receive-discovery.ts) are both
// reset when a vault is created, imported or deleted, and both can
// be lost with the rest of site storage. An address issued for a
// still-unpaid payment link is invisible on-chain, so after such a
// reset the same phrase re-issued it for a different link — the
// on-chain candidate probe cannot tell an unpaid issuance from a
// never-issued address.
//
// This registry is the third, independent record, and the only one
// that survives a vault reset on this device: every address this
// device hands out is recorded here before it can reach a link or
// a payer (rotation candidates, which are shown before their probe
// answers, are recorded before probing), and issuance skips any
// candidate already recorded.
// It is deliberately NOT cleared by resetReceiveRotation — clearing
// it on vault delete/re-import of the same phrase is exactly the
// reuse path it exists to close. The one exception is a corrupt
// registry: its contents are already unusable, issuance fails
// closed while it is present, and an explicit vault reset may clear
// it so the wallet is not bricked forever (see
// clearCorruptIssuedAddressRegistry).
//
// Only hashes are stored, never addresses: an entry is the
// truncated SHA-256 of the normalised address, the chain and index
// it was issued at, and a truncated hash of that chain's main
// (index 0) address identifying the wallet/account it belongs to.
// The group hash lets issuance restore a per-chain floor (highest
// index issued for this wallet) after the counter is reset, without
// a different phrase's entries pushing this wallet's indices — and
// its discovery gap — forward. Address-hash membership needs no
// group and is the guarantee; the floor only avoids skipping
// candidate by candidate. A truncated-hash collision can only make
// issuance skip an index it could have used, never reissue one.
//
// A-H2: issuance also seeds this registry from the saved payment
// records (wallet/payment-pages.ts) — a link issued before this
// registry existed, or before a corrupt registry was cleared on
// vault reset, is still in the merchant's records, and its fresh
// address must never be handed out again. Records carry no index,
// so those entries are membership-only (i = 0).
//
// What this cannot do: another device or browser has its own
// registry, and an unpaid address issued there is still invisible
// here. Only a server or another shared counter closes that; the
// issuance screens state the residual (fresh-address-warning.ts).

import { sha256 } from '@noble/hashes/sha2.js';
import { bytesToHex, utf8ToBytes } from '@noble/hashes/utils.js';
import { isRecord } from './guards';

export const ISSUED_ADDRESS_REGISTRY_KEY = 'chameleonkit-issued-addresses:v1';

/** Hard cap: at the cap, recording fails and issuance fails closed
 * rather than pruning (pruning would reopen reuse of the pruned
 * addresses). 20,000 hashed entries serialise to well under 1 MB. */
export const MAX_ISSUED_ADDRESS_ENTRIES = 20_000;

const MAX_REGISTRY_RAW_LENGTH = 2_000_000;
const MAX_ISSUED_INDEX = 100_000;
const HASH_HEX_LENGTH = 32; // 16 bytes of SHA-256, hex.
const HASH_RE = /^[0-9a-f]{32}$/;

export interface IssuedAddressEntry {
  /** Truncated hash of the normalised issued address. */
  h: string;
  /** Chain the address was issued for (informational; membership is by hash). */
  c: string;
  /**
   * HD receive index the address was issued at, or 0 when the
   * index is unknown — an address seeded from a saved payment
   * record (A-H2: the record carries the address, not its index).
   * Index 0 is membership-only: it never raises the floor, and a
   * later record that knows the real index upgrades the entry.
   */
  i: number;
  /** Truncated hash of the chain's main address, when known. */
  g?: string;
}

export type IssuedAddressRegistryRead =
  | { status: 'ok'; entries: IssuedAddressEntry[] }
  | { status: 'corrupt' };

function truncatedHash(domain: string, value: string): string {
  return bytesToHex(sha256(utf8ToBytes(`${domain}\n${value}`))).slice(
    0,
    HASH_HEX_LENGTH,
  );
}

/** Normalise for membership: case variants of one address (EVM
 * checksum casing, bech32) must match. Lowercasing a case-sensitive
 * encoding (base58) can only merge two different addresses into one
 * entry — issuance then skips an index, the safe direction. */
export function issuedAddressHash(address: string): string {
  return truncatedHash(
    'chameleonkit/issued-address/v1',
    address.trim().toLowerCase(),
  );
}

/** Wallet/account identity for the floor: hash of the chain's main
 * (index 0) address. EVM chains share one main address, so they
 * share a group — matching their shared receive index. Null when
 * the main address is not known (locked / not derived): membership
 * still protects the candidate, only the floor is unavailable. */
export function issuedWalletGroupHash(
  mainAddress: string | undefined,
): string | null {
  if (mainAddress === undefined || mainAddress === '') return null;
  return truncatedHash(
    'chameleonkit/issued-address-group/v1',
    mainAddress.trim().toLowerCase(),
  );
}

function isValidEntry(value: unknown): value is IssuedAddressEntry {
  if (!isRecord(value)) return false;
  return (
    typeof value.h === 'string' &&
    HASH_RE.test(value.h) &&
    typeof value.c === 'string' &&
    value.c.length > 0 &&
    value.c.length <= 32 &&
    typeof value.i === 'number' &&
    Number.isSafeInteger(value.i) &&
    value.i >= 0 &&
    value.i <= MAX_ISSUED_INDEX &&
    (value.g === undefined ||
      (typeof value.g === 'string' && HASH_RE.test(value.g)))
  );
}

/**
 * Read the registry. Missing storage is an empty registry (first
 * run, or site data cleared — the warning covers that residual).
 * Present-but-unreadable storage is 'corrupt', never silently
 * empty: treating damage as "nothing was ever issued" is the reuse
 * path, so callers must fail closed on it. Any malformed entry
 * makes the whole record corrupt for the same reason — dropping
 * the entry would reopen reuse of exactly that address.
 */
export function readIssuedAddressRegistry(): IssuedAddressRegistryRead {
  try {
    if (typeof window === 'undefined') return { status: 'ok', entries: [] };
    const raw = window.localStorage.getItem(ISSUED_ADDRESS_REGISTRY_KEY);
    if (raw === null) return { status: 'ok', entries: [] };
    if (raw.length > MAX_REGISTRY_RAW_LENGTH) return { status: 'corrupt' };
    const parsed: unknown = JSON.parse(raw);
    if (
      !isRecord(parsed) ||
      parsed.version !== 1 ||
      !Array.isArray(parsed.entries) ||
      parsed.entries.length > MAX_ISSUED_ADDRESS_ENTRIES
    ) {
      return { status: 'corrupt' };
    }
    const entries: IssuedAddressEntry[] = [];
    const seen = new Set<string>();
    for (const entry of parsed.entries as unknown[]) {
      if (!isValidEntry(entry)) return { status: 'corrupt' };
      if (seen.has(entry.h)) continue;
      seen.add(entry.h);
      entries.push(
        entry.g === undefined
          ? { h: entry.h, c: entry.c, i: entry.i }
          : { h: entry.h, c: entry.c, i: entry.i, g: entry.g },
      );
    }
    return { status: 'ok', entries };
  } catch {
    return { status: 'corrupt' };
  }
}

export function registryHasAddress(
  entries: readonly IssuedAddressEntry[],
  address: string,
): boolean {
  const hash = issuedAddressHash(address);
  return entries.some((entry) => entry.h === hash);
}

/** Highest index recorded for one wallet group across the given
 * chains (0 when none). Issuance allocates past this floor, so a
 * reset counter cannot walk back through indices this device
 * already issued for the same wallet — including indices issued
 * for links that are still unpaid. */
export function registryFloor(
  entries: readonly IssuedAddressEntry[],
  group: string | null,
  chains: readonly string[],
): number {
  if (group === null) return 0;
  const wanted = new Set(chains);
  let floor = 0;
  for (const entry of entries) {
    if (entry.g === group && wanted.has(entry.c) && entry.i > floor) {
      floor = entry.i;
    }
  }
  return floor;
}

/**
 * Merge entries into the registry durably. Returns false — and the
 * caller must fail issuance closed — when the stored registry is
 * corrupt, the cap would be exceeded, or the write itself fails:
 * handing out an address this device cannot remember is how it
 * gets handed out again. Re-recording a known address is a no-op,
 * except that a group-less entry gains the group when a later
 * record knows it, so the floor can use it.
 */
export function recordIssuedAddresses(
  additions: readonly IssuedAddressEntry[],
): boolean {
  const valid = additions.filter(isValidEntry);
  if (valid.length === 0) return true;
  const read = readIssuedAddressRegistry();
  if (read.status === 'corrupt') return false;
  const byHash = new Map(read.entries.map((entry) => [entry.h, entry]));
  let changed = false;
  for (const addition of valid) {
    const existing = byHash.get(addition.h);
    if (existing === undefined) {
      byHash.set(addition.h, addition);
      changed = true;
      continue;
    }
    // Upgrade, never downgrade: a group-less entry gains the
    // group, and an unknown-index (i = 0, seeded from a saved
    // payment record) entry gains the real index when a later
    // record knows it, so the floor can use it.
    const upgraded: IssuedAddressEntry = { ...existing };
    if (upgraded.g === undefined && addition.g !== undefined) {
      upgraded.g = addition.g;
    }
    if (upgraded.i === 0 && addition.i > 0) {
      upgraded.i = addition.i;
      upgraded.c = addition.c;
    }
    if (upgraded.g !== existing.g || upgraded.i !== existing.i) {
      byHash.set(addition.h, upgraded);
      changed = true;
    }
  }
  if (!changed) return true;
  if (byHash.size > MAX_ISSUED_ADDRESS_ENTRIES) return false;
  try {
    if (typeof window === 'undefined') return false;
    window.localStorage.setItem(
      ISSUED_ADDRESS_REGISTRY_KEY,
      JSON.stringify({ version: 1, entries: [...byHash.values()] }),
    );
    return true;
  } catch {
    return false;
  }
}

/** Build one entry for an address about to be issued (or seeded
 * from the discovered record, or — with index 0, unknown — from a
 * saved payment record). Null for an unusable address/index. */
export function issuedAddressEntry(
  chain: string,
  index: number,
  address: string,
  mainAddress: string | undefined,
): IssuedAddressEntry | null {
  if (address === '' || !Number.isSafeInteger(index) || index < 0) {
    return null;
  }
  const group = issuedWalletGroupHash(mainAddress);
  const entry: IssuedAddressEntry = {
    h: issuedAddressHash(address),
    c: chain,
    i: index,
  };
  if (group !== null) entry.g = group;
  return isValidEntry(entry) ? entry : null;
}

// A-H2: the saved payment records key, owned by
// wallet/payment-pages.ts (PAYMENT_PAGE_RECORDS_KEY). A literal
// here — the vault.ts precedent — so seeding does not pull the
// payment module into the core wallet chunk. The record shape read
// below is deliberately minimal and bounded: summary chain/address
// plus the stored link's address parameters (legacy `chain`+`to`,
// multi `aevm` / `a_<chain>`). Anything malformed is skipped, never
// trusted: a seeded hash can only make issuance skip an address,
// the safe direction.
const PAYMENT_PAGE_RECORDS_KEY = 'chameleonkit-payment-pages:v1';
const MAX_SEED_RECORDS = 100;
const MAX_SEED_ADDRESSES = 2_000;

/** Every fresh address the saved payment records are waiting on. */
export function savedPaymentRecordAddresses(): {
  chain: string;
  address: string;
}[] {
  const out: { chain: string; address: string }[] = [];
  const seen = new Set<string>();
  const add = (chain: unknown, address: unknown): void => {
    if (
      typeof chain !== 'string' ||
      chain.length === 0 ||
      chain.length > 32 ||
      typeof address !== 'string' ||
      address.length === 0 ||
      address.length > 512 ||
      out.length >= MAX_SEED_ADDRESSES
    ) {
      return;
    }
    const key = `${chain}|${address.toLowerCase()}`;
    if (seen.has(key)) return;
    seen.add(key);
    out.push({ chain, address });
  };
  try {
    if (typeof window === 'undefined') return out;
    const raw = window.localStorage.getItem(PAYMENT_PAGE_RECORDS_KEY);
    if (raw === null || raw.length > 2_000_000) return out;
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return out;
    for (const record of parsed.slice(0, MAX_SEED_RECORDS) as unknown[]) {
      if (!isRecord(record)) continue;
      add(record.chain, record.address);
      if (typeof record.link !== 'string' || record.link.length > 70_000) {
        continue;
      }
      let query: URLSearchParams;
      try {
        query = new URL(record.link).searchParams;
      } catch {
        continue;
      }
      add(query.get('chain') ?? undefined, query.get('to') ?? undefined);
      for (const [key, value] of query.entries()) {
        if (key === 'aevm') add('evm', value);
        else if (key.startsWith('a_')) add(key.slice(2), value);
      }
    }
  } catch {
    // Unreadable records seed nothing; issuance still has the
    // registry, the counter and the on-chain probe.
  }
  return out;
}

/**
 * A-H2: seed the registry from the saved payment records, so a
 * fresh address handed out for a link this device still remembers
 * — issued before the registry existed, or before a corrupt
 * registry was cleared on vault reset — is never issued again.
 * Records carry no HD index or wallet group, so the entries are
 * membership-only (index 0); membership is the guarantee. False
 * when the registry could not be saved (corrupt or full) — the
 * caller fails issuance closed, as for any registry write.
 */
export function seedIssuedRegistryFromPaymentRecords(): boolean {
  const entries: IssuedAddressEntry[] = [];
  for (const { chain, address } of savedPaymentRecordAddresses()) {
    const entry = issuedAddressEntry(chain, 0, address, undefined);
    if (entry !== null) entries.push(entry);
  }
  return recordIssuedAddresses(entries);
}

/**
 * Clear the registry only when it is corrupt. Called from the
 * explicit vault-reset path: a valid registry must survive reset
 * (that survival is the fix), but a corrupt one already remembers
 * nothing and would otherwise block issuance forever with no
 * recovery. The residual after such a clear is the cross-device /
 * cleared-storage case the warning already states.
 */
export function clearCorruptIssuedAddressRegistry(): void {
  try {
    if (typeof window === 'undefined') return;
    if (readIssuedAddressRegistry().status === 'corrupt') {
      window.localStorage.removeItem(ISSUED_ADDRESS_REGISTRY_KEY);
    }
  } catch {
    // Best-effort; issuance keeps failing closed on the corrupt record.
  }
}
