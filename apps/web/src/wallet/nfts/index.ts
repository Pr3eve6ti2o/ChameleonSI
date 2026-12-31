// NFT lookup orchestrator (Batch 6, DECISIONS §104; coverage
// expanded 2026-12-14). Runs the wired sources in parallel — Ankr
// for 15 EVM chains (existing build-time key), keyless Blockscout
// instances for 19 more EVM chains, TonAPI keyless for TON,
// keyless TzKT/Hedera mirror/XRPL/Aptos indexer/FastNear+NEAR RPC
// for Tezos, Hedera, XRP Ledger, Aptos and NEAR, and the Solana
// DAS shell
// (solana-nfts.ts, wired 2026-12-13 enable-all Batch 2) — and
// reports coverage honestly: which chains were actually checked,
// which have no NFT source, and which sources failed or are not
// configured. "None held" may only ever be claimed for
// checkedChains. Sui is deliberately not wired: its public GraphQL
// object list cannot distinguish collectibles from coins/other
// objects cleanly, so Sui stays named as unchecked rather than
// guessed at. Solana is wired but key-gated: without a DAS key it
// reports the labelled not-configured reason and stays in the
// unchecked list — no keyless DAS route verified working on
// 2026-12-13 (see solana-nfts.ts header for the probe record).
import type { FetchTransport } from '../adapters/types';
import { httpFetchTransport } from '../adapters/types';
import { ankrApiKey } from '../adapters/ankr';
import { ANKR_NFT_CHAIN_LABELS, fetchAnkrNfts } from './ankr-nfts';
import { fetchTonNfts } from './ton-nfts';
import { fetchSolanaNfts } from './solana-nfts';
import { fetchBlockscoutNfts } from './blockscout-nfts';
import {
  fetchAptosNfts,
  fetchHederaNfts,
  fetchNearNfts,
  fetchTezosNfts,
  fetchXrpNfts,
  type ExtraNftFetchResult,
} from './extra-nfts';
import type { NftItem, NftLookupResult } from './types';

export type { NftItem, NftLookupResult, NftProvenance } from './types';
export {
  DEFAULT_DISPLAY_WATCH,
  parseDisplayWatch,
  readDisplayPrefs,
  shortWatchAddress,
  sortDisplayItems,
  toDisplayItems,
  writeDisplayPrefs,
  type DisplayWatch,
  type NftDisplayPrefs,
} from './display-items';
import {
  sortDisplayItems,
  toDisplayItems,
  type DisplayWatch,
} from './display-items';

/** Every Chameleonkit chain with no NFT source wired, named for the
    coverage line (95 supported − 15 Ankr EVM − 19 Blockscout EVM
    − TON − Tezos/Hedera/XRP/Aptos/NEAR = 55). */
export const NFT_UNCHECKED_CHAINS: readonly string[] = [
  'Bitcoin', 'TRON', 'Solana', 'Litecoin', 'Dogecoin', 'Mantle',
  'opBNB', 'Metis', 'ZKsync Era', 'Kava', 'Zora', 'Mode',
  'Fraxtal', 'Berachain', 'Sei', 'World Chain',
  'Manta Pacific', 'Abstract', 'Sonic', 'HyperEVM', 'Monad',
  'Immutable zkEVM', 'Velas', 'Theta', 'IoTeX', 'Boba Network',
  'Conflux eSpace', 'Core', 'PulseChain', 'XDC Network', 'Chiliz', 'BOB', 'Cosmos Hub', 'Osmosis', 'Stellar', 'Polkadot',
  'Algorand', 'Injective', 'Celestia', 'dYdX', 'Sei (Cosmos)',
  'Axelar', 'Noble', 'Juno', 'Cardano', 'Kaspa', 'Starknet',
  'Robinhood Chain', 'Arc', 'Plasma', 'Stable', 'Pharos', 'Sui',
  'Provenance', 'Hyperliquid',
];

export interface NftLookupAddresses {
  /** The wallet's EVM address (same across EVM chains), or null. */
  evmAddress: string | null;
  tonAddress: string | null;
  /** The wallet's Solana address, or null. Optional for old callers. */
  solanaAddress?: string | null;
  /** Per-chain addresses for the keyless extra sources. */
  extraAddresses?: {
    tezos?: string | null;
    hedera?: string | null;
    xrp?: string | null;
    aptos?: string | null;
    near?: string | null;
  };
}

/** Overall NFT lookup deadline. Each source is bounded on its own,
 * but sequential pages and retries can stack to minutes, so the
 * panel must settle honestly (partial results, named timeout,
 * Retry) instead of holding Loading. */
export const NFT_LOOKUP_TIMEOUT_MS = 30_000;

export async function lookupNfts(
  addresses: NftLookupAddresses,
  options: {
    transport?: FetchTransport;
    signal?: AbortSignal;
    /** Injectable for tests; defaults to the build-time env key. */
    apiKey?: string | null;
    now?: () => number;
    /** Injectable for tests; defaults to NFT_LOOKUP_TIMEOUT_MS. */
    timeoutMs?: number;
    /**
     * Progressive render: called with a snapshot each time a source
     * (or an Ankr page / Blockscout chain) lands, before the whole
     * lookup settles. Snapshots are copies; the final result is
     * still the returned promise. Coverage in a snapshot is
     * incomplete by definition — callers show items + Loading… and
     * withhold empty/coverage claims until settle.
     */
    onProgress?: (partial: NftLookupResult) => void;
  } = {},
): Promise<NftLookupResult> {
  const transport = options.transport ?? httpFetchTransport;
  const now = options.now ?? Date.now;
  const apiKey = options.apiKey !== undefined ? options.apiKey : ankrApiKey();
  // One controller for every source: the caller's abort and the
  // overall deadline both stop the fetchers that take a signal.
  const controller = new AbortController();
  const onCallerAbort = () => controller.abort();
  if (options.signal?.aborted) controller.abort();
  else options.signal?.addEventListener('abort', onCallerAbort, { once: true });
  const signal = controller.signal;

  const checkedChains: string[] = [];
  const failedSources: string[] = [];
  const unavailableSources: string[] = [];
  const items: NftItem[] = [];
  let truncated = false;
  // Incremental buckets for the two multi-page/multi-chain sources;
  // cleared when their final result lands so nothing double-counts.
  let ankrPartial: NftItem[] = [];
  let blockscoutPartial: NftItem[] = [];
  let blockscoutPartialChains: string[] = [];
  let settled = false;

  const snapshot = (): NftLookupResult => {
    const seenIds = new Set<string>();
    const merged = [...items, ...ankrPartial, ...blockscoutPartial].filter(
      (item) => {
        if (seenIds.has(item.id)) return false;
        seenIds.add(item.id);
        return true;
      },
    );
    const checked = [...new Set([...checkedChains, ...blockscoutPartialChains])];
    return {
      items: merged,
      checkedChains: checked,
      uncheckedChains: NFT_UNCHECKED_CHAINS.filter(
        (chain) => !checked.includes(chain),
      ),
      failedSources: [...failedSources],
      unavailableSources: [...unavailableSources],
      truncated,
      fetchedAt: now(),
    };
  };
  const emitProgress = (): void => {
    if (!settled) options.onProgress?.(snapshot());
  };

  const jobs: Promise<void>[] = [];
  const track = (job: Promise<void>): void => {
    jobs.push(job.then(emitProgress));
  };

  if (addresses.evmAddress !== null && addresses.evmAddress !== '') {
    if (apiKey === null || apiKey === '') {
      unavailableSources.push(
        'EVM NFT lookup is not set up in this build (no Ankr key).',
      );
    } else {
      const evmAddress = addresses.evmAddress;
      track(
        fetchAnkrNfts({
          apiKey,
          address: evmAddress,
          transport,
          signal,
          now,
          onPage: (pageItems) => {
            ankrPartial = pageItems;
            emitProgress();
          },
        }).then((result) => {
          ankrPartial = [];
          if (result.status === 'ok') {
            checkedChains.push(...ANKR_NFT_CHAIN_LABELS);
            items.push(...result.items);
            truncated = truncated || result.truncated;
          } else if (result.reason !== 'aborted') {
            failedSources.push(result.reason);
          }
        }),
      );
    }
  }

  if (addresses.tonAddress !== null && addresses.tonAddress !== '') {
    const tonAddress = addresses.tonAddress;
    track(
      fetchTonNfts({
        address: tonAddress,
        transport,
        signal,
        now,
      }).then((result) => {
        if (result.status === 'ok') {
          checkedChains.push('TON');
          items.push(...result.items);
          truncated = truncated || result.truncated;
        } else if (result.reason !== 'aborted') {
          failedSources.push(result.reason);
        }
      }),
    );
  }

  if (addresses.solanaAddress !== null && addresses.solanaAddress !== undefined && addresses.solanaAddress !== '') {
    const solanaAddress = addresses.solanaAddress;
    track(
      fetchSolanaNfts({
        address: solanaAddress,
        transport,
        signal,
        now,
      }).then((result) => {
        if (result.status === 'ok') {
          checkedChains.push('Solana');
          items.push(...result.items);
          truncated = truncated || result.truncated;
        } else if (result.status === 'unavailable') {
          unavailableSources.push(result.reason);
        } else if (result.reason !== 'aborted') {
          failedSources.push(result.reason);
        }
      }),
    );
  }

  if (addresses.evmAddress !== null && addresses.evmAddress !== '') {
    const evmAddress = addresses.evmAddress;
    track(
      fetchBlockscoutNfts({
        address: evmAddress,
        transport,
        signal,
        now,
        onProgress: (partial) => {
          blockscoutPartial = partial.items;
          blockscoutPartialChains = partial.checkedChains;
          emitProgress();
        },
      }).then((result) => {
        blockscoutPartial = [];
        blockscoutPartialChains = [];
        checkedChains.push(...result.checkedChains);
        items.push(...result.items);
        truncated = truncated || result.truncated;
        for (const chain of result.failedChains) {
          failedSources.push(`${chain} NFT lookup failed.`);
        }
      }),
    );
  }

  const extra = addresses.extraAddresses ?? {};
  const extraJobs: {
    label: string;
    address: string | null | undefined;
    run: (address: string) => Promise<ExtraNftFetchResult>;
  }[] = [
    {
      label: 'Tezos',
      address: extra.tezos,
      run: (address) => fetchTezosNfts({ address, transport, now }),
    },
    {
      label: 'Hedera',
      address: extra.hedera,
      run: (address) => fetchHederaNfts({ address, transport, now }),
    },
    {
      label: 'XRP Ledger',
      address: extra.xrp,
      run: (address) => fetchXrpNfts({ address, transport, now }),
    },
    {
      label: 'Aptos',
      address: extra.aptos,
      run: (address) => fetchAptosNfts({ address, transport, now }),
    },
    {
      label: 'NEAR Protocol',
      address: extra.near,
      run: (address) => fetchNearNfts({ address, transport, now }),
    },
  ];
  for (const job of extraJobs) {
    if (job.address === null || job.address === undefined || job.address === '') {
      continue;
    }
    const address = job.address;
    track(
      job.run(address).then((result) => {
        if (result.status === 'ok') {
          checkedChains.push(job.label);
          items.push(...result.items);
          truncated = truncated || result.truncated;
        } else if (result.status === 'unavailable') {
          unavailableSources.push(result.reason);
        } else {
          failedSources.push(result.reason);
        }
      }),
    );
  }

  const timeoutMs =
    typeof options.timeoutMs === 'number' && options.timeoutMs > 0
      ? options.timeoutMs
      : NFT_LOOKUP_TIMEOUT_MS;
  let timedOut = false;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const deadline = new Promise<void>((resolve) => {
    timer = setTimeout(() => {
      timedOut = true;
      controller.abort();
      resolve();
    }, timeoutMs);
  });
  const callerAborted = new Promise<void>((resolve) => {
    if (options.signal?.aborted) resolve();
    else options.signal?.addEventListener('abort', () => resolve(), { once: true });
  });
  await Promise.race([Promise.all(jobs), deadline, callerAborted]);
  if (timer !== undefined) clearTimeout(timer);
  options.signal?.removeEventListener('abort', onCallerAbort);
  if (timedOut && !options.signal?.aborted) {
    failedSources.push('NFT lookup timed out. Retry.');
  }
  settled = true;

  // Snapshot copies every array: a source that lands after the
  // deadline must not mutate a settled result. On timeout the
  // incremental buckets still hold what landed, so the settled
  // result keeps those items instead of dropping them.
  return snapshot();
}

/**
 * Display lookup for a public watch address (DECISIONS §123):
 * the same sources as the owned lookup, items re-tagged
 * provenance 'display' and ordered for the gallery. The result's
 * coverage fields describe the watch lookup only; the panel never
 * presents these items as holdings.
 */
export async function lookupDisplayNfts(
  watch: DisplayWatch,
  options: {
    transport?: FetchTransport;
    signal?: AbortSignal;
    apiKey?: string | null;
    now?: () => number;
    onProgress?: (partial: NftLookupResult) => void;
  } = {},
): Promise<NftLookupResult> {
  const { onProgress, ...rest } = options;
  const result = await lookupNfts(
    watch.kind === 'evm'
      ? { evmAddress: watch.address, tonAddress: null }
      : { evmAddress: null, tonAddress: watch.address },
    {
      ...rest,
      onProgress:
        onProgress === undefined
          ? undefined
          : (partial) =>
              onProgress({
                ...partial,
                items: sortDisplayItems(toDisplayItems(partial.items)),
              }),
    },
  );
  return { ...result, items: sortDisplayItems(toDisplayItems(result.items)) };
}
