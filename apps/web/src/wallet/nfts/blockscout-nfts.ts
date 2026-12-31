// Blockscout NFT source (2026-12-14, owner NFT coverage order):
// keyless public Blockscout instances, one GET per chain:
// /api/v2/addresses/{address}/nft?type=ERC-721,ERC-1155.
// Every origin below was probed live from build VM A on
// 2026-12-14 with a public holder address: HTTP 200, CORS *,
// items/next_page_params shape. Chains whose explorer answered
// without CORS, with HTML, or 401/403/404 are not listed; they
// stay unchecked rather than guessed at. No key, no account.
// Origins are the FINAL hosts: cronos/ronin/zetachain/flow
// *.blockscout.com aliases 301-redirect cross-origin, which
// browsers refuse under CORS (root-caused live 2026-12-14 in
// Chromium/Firefox/WebKit; the final hosts answer 200 CORS *).
// Hemi and Arbitrum Nova added same day (200, CORS *, items).
// Each chain is fetched on its own so one slow instance fails
// only its own chain, named in the coverage result.
import type { ChainId } from '../../engine/boundary';
import { isRecord } from '../guards';
import type { FetchTransport } from '../adapters/types';
import { safeNftImagePair } from './image-url';
import { enrichCeloNftMetadata } from './celo-metadata';
import {
  blockscoutProV2Base,
  normalizeBlockscoutApiKey,
  readBlockscoutApiKey,
  withBlockscoutApiKey,
} from '../blockscout-pro';
import {
  NFT_TEXT_CAPS,
  isSuspectedSpamNft,
  sanitizeNftText,
  sanitizeNftTraits,
  type NftItem,
} from './types';

export const BLOCKSCOUT_NFT_TIMEOUT_MS = 12_000;
export const BLOCKSCOUT_NFT_MAX_PAGES = 4;

interface BlockscoutNftChain {
  label: string;
  origin: string;
  /** EVM chain id, for the Pro API route (A-CL11). */
  evmChainId?: number;
}

/** Chameleonkit chain to its keyless Blockscout origin (probed 2026-12-14). */
export const BLOCKSCOUT_NFT_CHAINS: Partial<
  Record<ChainId, BlockscoutNftChain>
> = {
  celo: { label: 'Celo', origin: 'https://celo.blockscout.com', evmChainId: 42220  },
  aurora: { label: 'Aurora', origin: 'https://explorer.aurora.dev', evmChainId: 1313161554  },
  cronos: { label: 'Cronos', origin: 'https://blockscout.cronos.com', evmChainId: 25  },
  filecoin: { label: 'Filecoin', origin: 'https://filecoin.blockscout.com', evmChainId: 314  },
  unichain: { label: 'Unichain', origin: 'https://unichain.blockscout.com', evmChainId: 130  },
  ink: { label: 'Ink', origin: 'https://explorer.inkonchain.com', evmChainId: 57073  },
  soneium: { label: 'Soneium', origin: 'https://soneium.blockscout.com', evmChainId: 1868  },
  apechain: { label: 'ApeChain', origin: 'https://apechain.blockscout.com', evmChainId: 33139  },
  ronin: { label: 'Ronin', origin: 'https://explorer.roninchain.com', evmChainId: 2020  },
  fuse: { label: 'Fuse', origin: 'https://explorer.fuse.io', evmChainId: 122  },
  syscoin: { label: 'Syscoin', origin: 'https://explorer.syscoin.org', evmChainId: 57  },
  astar: { label: 'Astar', origin: 'https://astar.blockscout.com', evmChainId: 592  },
  songbird: {
    label: 'Songbird',
    origin: 'https://songbird-explorer.flare.network',
    evmChainId: 19,
  },
  rootstock: {
    label: 'Rootstock',
    origin: 'https://rootstock.blockscout.com',
    evmChainId: 30,
  },
  etc: { label: 'Ethereum Classic', origin: 'https://etc.blockscout.com', evmChainId: 61  },
  zetachain: { label: 'ZetaChain', origin: 'https://zetascan.com', evmChainId: 7000  },
  flowevm: { label: 'Flow EVM', origin: 'https://evm.flow.com', evmChainId: 747  },
  hemi: { label: 'Hemi', origin: 'https://explorer.hemi.xyz', evmChainId: 43111  },
  arbnova: {
    label: 'Arbitrum Nova',
    origin: 'https://arbitrum-nova.blockscout.com',
    evmChainId: 42170,
  },
};

export const BLOCKSCOUT_NFT_CHAIN_LABELS: string[] = Object.values(
  BLOCKSCOUT_NFT_CHAINS,
).map((info) => (info as BlockscoutNftChain).label);

const CONTRACT_PATTERN = /^0x[0-9a-fA-F]{40}$/;

export function blockscoutNftsUrl(
  origin: string,
  address: string,
  pageParams?: Record<string, string>,
): string {
  const query = new URLSearchParams({
    type: 'ERC-721,ERC-1155',
    ...(pageParams ?? {}),
  });
  // A per-instance origin needs /api/v2 appended; a Pro base
  // (api.blockscout.com/<chain_id>/api/v2) already carries it.
  const base = origin.endsWith('/api/v2') ? origin : `${origin}/api/v2`;
  return `${base}/addresses/${encodeURIComponent(address)}/nft?${query.toString()}`;
}

/** Parse one Blockscout page. Malformed rows are skipped; a
    malformed envelope returns null (an error for that chain). */
export function parseBlockscoutNftPage(
  chain: ChainId,
  info: BlockscoutNftChain,
  body: unknown,
  fetchedAt: number,
): { items: NftItem[]; nextPageParams: Record<string, string> | null } | null {
  // Iter47: pages were capped but rows per page were not, so
  // one page could return unbounded items into state/cache.
  if (!isRecord(body) || !Array.isArray(body.items) || body.items.length > 1_000) return null;
  const items: NftItem[] = [];
  for (const row of body.items) {
    if (!isRecord(row) || !isRecord(row.token)) continue;
    const contract =
      typeof row.token.address_hash === 'string' &&
      CONTRACT_PATTERN.test(row.token.address_hash)
        ? row.token.address_hash
        : null;
    const tokenId =
      typeof row.id === 'string' && row.id !== ''
        ? row.id.slice(0, 78)
        : typeof row.id === 'number' &&
            Number.isSafeInteger(row.id) &&
            row.id >= 0
          ? String(row.id)
          : null;
    if (contract === null || tokenId === null) continue;
    const metadata = isRecord(row.metadata) ? row.metadata : {};
    const collectionName = sanitizeNftText(
      row.token.name,
      NFT_TEXT_CAPS.collection,
    );
    const rawName = sanitizeNftText(metadata.name, NFT_TEXT_CAPS.name);
    const name =
      rawName !== ''
        ? rawName
        : collectionName !== ''
          ? `${collectionName} #${tokenId}`
          : `NFT #${tokenId}`;
    const description = sanitizeNftText(
      metadata.description,
      NFT_TEXT_CAPS.description,
    );
    const thumbnails = isRecord(row.thumbnails) ? row.thumbnails : {};
    const { imageUrl, imageFallbackUrl } = safeNftImagePair([
      row.thumbnail_url,
      thumbnails.small,
      thumbnails.original,
      metadata.thumbnail,
      row.image_url,
      metadata.image,
      metadata.image_url,
      // Celo rows carry the artwork again as media_url, often
      // ipfs:// where image_url is an http gateway URL.
      row.media_url,
    ]);
    const tokenType =
      typeof row.token_type === 'string' ? row.token_type : '';
    const value =
      typeof row.value === 'string' &&
      row.value.length <= 78 &&
      /^[0-9]+$/.test(row.value)
        ? row.value
        : '1';
    items.push({
      id: `${chain}:${contract.toLowerCase()}:${tokenId}`,
      provenance: 'onchain',
      chain,
      chainLabel: info.label,
      networkId: chain,
      standard: tokenType.includes('1155') ? 'erc1155' : 'erc721',
      contractAddress: contract,
      tokenId,
      amount: value,
      name,
      collectionName,
      description,
      imageUrl,
      imageFallbackUrl,
      traits: sanitizeNftTraits(metadata.attributes),
      explorerUrl: `${info.origin}/token/${encodeURIComponent(contract)}/instance/${encodeURIComponent(tokenId)}`,
      suspectedSpam: isSuspectedSpamNft({
        name,
        collectionName,
        description,
        imageUrl,
      }),
      source: 'blockscout',
      fetchedAt,
    });
  }
  let nextPageParams: Record<string, string> | null = null;
  if (isRecord(body.next_page_params)) {
    // Iter47: pagination keys/values were unbounded and are
    // sent back as request parameters on the next page.
    const params: Record<string, string> = {};
    for (const [key, value] of Object.entries(body.next_page_params).slice(0, 16)) {
      if (key.length > 64) continue;
      if (typeof value === 'string' && value.length <= 512) {
        params[key] = value;
      } else if (
        typeof value === 'number' &&
        Number.isSafeInteger(value) &&
        value >= 0
      ) {
        params[key] = String(value);
      }
    }
    if (Object.keys(params).length > 0) nextPageParams = params;
  }
  return { items, nextPageParams };
}

export interface BlockscoutNftResult {
  items: NftItem[];
  checkedChains: string[];
  failedChains: string[];
  truncated: boolean;
}

/** Fetch every Blockscout chain in parallel for one EVM address.
    A chain counts as checked only when its instance answered. */
export async function fetchBlockscoutNfts(options: {
  address: string;
  transport: FetchTransport;
  signal?: AbortSignal;
  now?: () => number;
  /** Settled-so-far aggregate, after each chain (progressive render). */
  onProgress?: (partial: BlockscoutNftResult) => void;
  /** Blockscout Pro key (A-CL11); defaults to the build-time env. */
  apiKey?: string;
}): Promise<BlockscoutNftResult> {
  const now = options.now ?? Date.now;
  const apiKey =
    options.apiKey !== undefined
      ? normalizeBlockscoutApiKey(options.apiKey)
      : readBlockscoutApiKey();
  const entries = Object.entries(BLOCKSCOUT_NFT_CHAINS) as [
    ChainId,
    BlockscoutNftChain,
  ][];
  type ChainResult = {
    info: BlockscoutNftChain;
    items: NftItem[];
    ok: boolean;
    truncated: boolean;
    aborted: boolean;
  };
  const aggregate = (settled: ChainResult[]): BlockscoutNftResult => ({
    items: settled.flatMap((entry) => entry.items),
    checkedChains: settled
      .filter((entry) => entry.ok)
      .map((entry) => entry.info.label),
    failedChains: settled
      .filter((entry) => !entry.ok && !entry.aborted)
      .map((entry) => entry.info.label),
    truncated: settled.some((entry) => entry.truncated),
  });
  const settledChains: ChainResult[] = [];
  const perChain = await Promise.all(
    entries.map(async ([chain, info]): Promise<ChainResult> => {
      const items: NftItem[] = [];
      const seenIds = new Set<string>();
      const seenPageParams = new Set<string>();
      let pageParams: Record<string, string> | undefined;
      for (let page = 0; page < BLOCKSCOUT_NFT_MAX_PAGES; page += 1) {
        if (options.signal?.aborted) {
          return { info, items, ok: false, truncated: false, aborted: true };
        }
        let body: unknown;
        // A-CL11: with a Pro key configured, the unified Pro
        // route is tried first and the per-instance origin is
        // the fallback (with its one bounded retry, as before:
        // instances under parallel load drop first attempts).
        // Without a key this is the per-instance read exactly
        // as before. The key rides only on the Pro URL.
        const proBase = blockscoutProV2Base(info.evmChainId ?? 0, apiKey);
        const attemptUrls: string[] = [
          ...(proBase !== null
            ? [
                withBlockscoutApiKey(
                  blockscoutNftsUrl(proBase, options.address, pageParams),
                  apiKey,
                ),
              ]
            : []),
          blockscoutNftsUrl(info.origin, options.address, pageParams),
          blockscoutNftsUrl(info.origin, options.address, pageParams),
        ];
        let lastError: unknown = null;
        let answered = false;
        for (const url of attemptUrls) {
          try {
            body = await options.transport.request(
              url,
              { method: 'GET', headers: { Accept: 'application/json' } },
              BLOCKSCOUT_NFT_TIMEOUT_MS,
            );
            answered = true;
            break;
          } catch (error) {
            lastError = error;
          }
        }
        if (!answered) {
          // Some instances (Hemi probed 2026-12-14) answer
          // 404 {"message":"Not found"} for an address the
          // indexer has never seen. That is none held on
          // that chain, not a failed source: a holder would
          // be indexed. Only the first page can mean this.
          const message =
            lastError instanceof Error ? lastError.message : '';
          if (page === 0 && /HTTP 404/.test(message)) {
            return { info, items, ok: true, truncated: false, aborted: false };
          }
          return { info, items, ok: false, truncated: false, aborted: false };
        }
        const parsed = parseBlockscoutNftPage(chain, info, body, now());
        if (parsed === null) {
          return { info, items, ok: false, truncated: false, aborted: false };
        }
        for (const item of parsed.items) {
          if (seenIds.has(item.id)) continue;
          seenIds.add(item.id);
          items.push(item);
        }
        if (parsed.nextPageParams === null) {
          return { info, items, ok: true, truncated: false, aborted: false };
        }
        // Iteration 38: repeated page params (including an
        // A-B-A loop) stop the walk for this chain instead
        // of pushing duplicate pages until the cap;
        // truncated stays true.
        const pageKey = JSON.stringify(
          Object.entries(parsed.nextPageParams).sort(([a], [b]) =>
            a < b ? -1 : a > b ? 1 : 0,
          ),
        );
        if (seenPageParams.has(pageKey)) {
          return { info, items, ok: true, truncated: true, aborted: false };
        }
        seenPageParams.add(pageKey);
        pageParams = parsed.nextPageParams;
      }
      return { info, items, ok: true, truncated: true, aborted: false };
    }).map((job) =>
      job.then((entry) => {
        settledChains.push(entry);
        options.onProgress?.(aggregate(settledChains));
        return entry;
      }),
    ),
  );
  const result = aggregate(perChain);
  // Celo rows Blockscout gave no image/metadata get the bounded
  // tokenURI fallback (celo-metadata.ts); fail-soft, capped.
  return {
    ...result,
    items: await enrichCeloNftMetadata(
      result.items,
      options.transport,
      options.signal,
    ),
  };
}
