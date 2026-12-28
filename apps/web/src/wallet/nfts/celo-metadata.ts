// Celo NFT metadata fallback (2026-12-28, owner order, branch
// preview). Most Celo Blockscout rows carry metadata whose image
// is an http IPFS-gateway URL; image-url.ts rewrites that CID onto
// the working gateway, no fetch needed. The rows left with no
// image at all (metadata null — 3 of 61 for the watch address,
// probed live 2026-12-28) get one bounded second chance here:
//
// - tokenURI (ERC-721) / uri (ERC-1155) is read with eth_call from
//   the pinned Celo RPC origins already in connect-src. Read-only:
//   no signing, no broadcast, no wallet address sent.
// - The returned URI is used ONLY when it is ipfs:// (fetched as
//   JSON from the pinned IPFS gateways in connect-src) or inline
//   data:application/json. An arbitrary https metadata host is
//   never fetched: collection metadata must not aim the wallet at
//   a tracker or a local service.
// - Caps: at most CELO_METADATA_MAX_ITEMS rows per lookup, one
//   RPC + one metadata fetch each, short timeouts, URI and JSON
//   length-bounded, text sanitised, artwork through
//   safeNftImagePair like every other source.
// A failure leaves the row exactly as Blockscout gave it
// (placeholder tile); it never fails the chain.
import { isRecord } from '../guards';
import type { FetchTransport } from '../adapters/types';
import { ipfsGatewayRewrite, safeNftImagePair } from './image-url';
import {
  NFT_TEXT_CAPS,
  isSuspectedSpamNft,
  sanitizeNftText,
  sanitizeNftTraits,
  type NftItem,
} from './types';

export const CELO_METADATA_MAX_ITEMS = 12;
export const CELO_METADATA_TIMEOUT_MS = 8_000;
const MAX_TOKEN_URI_LENGTH = 2_048;
const MAX_INLINE_METADATA_LENGTH = 65_536;

// Pinned Celo RPC origins (chains.ts celo rpcEndpoints; both
// already in connect-src). Second is tried only if the first fails.
export const CELO_METADATA_RPC_ORIGINS: readonly string[] = [
  'https://celo-rpc.publicnode.com',
  'https://forno.celo.org',
];

// tokenURI(uint256) / uri(uint256) selectors.
const TOKEN_URI_SELECTOR = '0xc87b56dd';
const URI_SELECTOR = '0x0e89341c';

/** eth_call payload for tokenURI/uri of one token id, or null. */
export function tokenUriCallData(
  standard: NftItem['standard'],
  tokenId: string | null,
): string | null {
  if (tokenId === null || !/^[0-9]+$/.test(tokenId)) return null;
  let id: bigint;
  try {
    id = BigInt(tokenId);
  } catch {
    return null;
  }
  if (id < 0n || id >= 2n ** 256n) return null;
  const selector = standard === 'erc1155' ? URI_SELECTOR : TOKEN_URI_SELECTOR;
  return selector + id.toString(16).padStart(64, '0');
}

/** Decode an ABI-encoded string return (offset, length, utf8). */
export function decodeAbiString(result: unknown): string | null {
  if (typeof result !== 'string' || !/^0x[0-9a-fA-F]+$/.test(result)) {
    return null;
  }
  const hex = result.slice(2);
  if (hex.length < 128 || hex.length % 2 !== 0) return null;
  const word = (index: number): bigint =>
    BigInt(`0x${hex.slice(index * 64, index * 64 + 64)}`);
  let offset: bigint;
  let length: bigint;
  try {
    offset = word(0);
    if (offset !== 32n) return null;
    length = word(1);
  } catch {
    return null;
  }
  if (length === 0n || length > BigInt(MAX_TOKEN_URI_LENGTH)) return null;
  const byteLength = Number(length);
  const dataHex = hex.slice(128, 128 + byteLength * 2);
  if (dataHex.length !== byteLength * 2) return null;
  const bytes = new Uint8Array(byteLength);
  for (let i = 0; i < byteLength; i += 1) {
    bytes[i] = Number.parseInt(dataHex.slice(i * 2, i * 2 + 2), 16);
  }
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch {
    return null;
  }
}

/**
 * Where a tokenURI may be read from: inline JSON, or an ipfs://
 * URI rewritten onto the pinned gateway. ERC-1155 {id} is the
 * lowercase hex id padded to 64 chars. Anything else — arbitrary
 * https, http non-IPFS, credentials — returns null, never fetched.
 */
export function metadataSource(
  tokenUri: string,
  tokenId: string | null,
): { kind: 'inline'; json: string } | { kind: 'url'; url: string } | null {
  let uri = tokenUri.trim();
  if (uri === '' || uri.length > MAX_TOKEN_URI_LENGTH) return null;
  if (uri.includes('{id}')) {
    if (tokenId === null || !/^[0-9]+$/.test(tokenId)) return null;
    let hexId: string;
    try {
      hexId = BigInt(tokenId).toString(16).padStart(64, '0');
    } catch {
      return null;
    }
    uri = uri.split('{id}').join(hexId);
  }
  if (/^data:application\/json/i.test(uri)) {
    const comma = uri.indexOf(',');
    if (comma === -1) return null;
    const header = uri.slice(0, comma).toLowerCase();
    const payload = uri.slice(comma + 1);
    if (payload.length > MAX_INLINE_METADATA_LENGTH) return null;
    try {
      const json = header.includes(';base64')
        ? atob(payload)
        : decodeURIComponent(payload);
      return json.length <= MAX_INLINE_METADATA_LENGTH
        ? { kind: 'inline', json }
        : null;
    } catch {
      return null;
    }
  }
  if (/^ipfs:\/\//i.test(uri)) {
    const rest = uri.slice('ipfs://'.length).replace(/^ipfs\//i, '');
    if (rest === '' || /[\s"'<>\\]/.test(rest)) return null;
    // Reuse the CID-validating gateway rewrite.
    const url = ipfsGatewayRewrite(`https://ipfs.io/ipfs/${rest}`);
    return url === null ? null : { kind: 'url', url };
  }
  // An http(s) IPFS-gateway metadata URL is the same CID; read it
  // from the pinned gateway, never from the named host.
  const rewritten = ipfsGatewayRewrite(uri);
  return rewritten === null ? null : { kind: 'url', url: rewritten };
}

/** Apply fetched metadata JSON to a row; unchanged on any doubt. */
export function applyCeloMetadata(item: NftItem, body: unknown): NftItem {
  if (!isRecord(body)) return item;
  const { imageUrl, imageFallbackUrl } = safeNftImagePair([
    body.image,
    body.image_url,
    body.thumbnail,
  ]);
  if (imageUrl === null) return item;
  const name = sanitizeNftText(body.name, NFT_TEXT_CAPS.name);
  const description = sanitizeNftText(
    body.description,
    NFT_TEXT_CAPS.description,
  );
  const next: NftItem = {
    ...item,
    name: name !== '' ? name : item.name,
    description: description !== '' ? description : item.description,
    imageUrl,
    imageFallbackUrl,
    traits:
      item.traits.length > 0
        ? item.traits
        : sanitizeNftTraits(body.attributes),
  };
  next.suspectedSpam = isSuspectedSpamNft(next);
  return next;
}

async function readTokenUri(
  item: NftItem,
  transport: FetchTransport,
): Promise<string | null> {
  const data = tokenUriCallData(item.standard, item.tokenId);
  if (data === null || item.contractAddress === null) return null;
  for (const origin of CELO_METADATA_RPC_ORIGINS) {
    try {
      const body = await transport.request(
        origin,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            jsonrpc: '2.0',
            id: 1,
            method: 'eth_call',
            params: [{ to: item.contractAddress, data }, 'latest'],
          }),
        },
        CELO_METADATA_TIMEOUT_MS,
      );
      if (isRecord(body)) {
        const uri = decodeAbiString(body.result);
        if (uri !== null) return uri;
      }
    } catch {
      // Try the second pinned origin; a failure is a placeholder.
    }
  }
  return null;
}

/**
 * Enrich Celo rows that have no artwork. Bounded and fail-soft:
 * every other row, and every failure, returns the input unchanged.
 */
export async function enrichCeloNftMetadata(
  items: NftItem[],
  transport: FetchTransport,
  signal?: AbortSignal,
): Promise<NftItem[]> {
  const targets = items
    .filter(
      (item) =>
        item.chain === 'celo' &&
        item.imageUrl === null &&
        item.contractAddress !== null &&
        item.tokenId !== null,
    )
    .slice(0, CELO_METADATA_MAX_ITEMS);
  if (targets.length === 0) return items;
  const enriched = new Map<string, NftItem>();
  await Promise.all(
    targets.map(async (item) => {
      if (signal?.aborted) return;
      try {
        const tokenUri = await readTokenUri(item, transport);
        if (tokenUri === null || signal?.aborted) return;
        const source = metadataSource(tokenUri, item.tokenId);
        if (source === null) return;
        const body: unknown =
          source.kind === 'inline'
            ? (JSON.parse(source.json) as unknown)
            : await transport.request(
                source.url,
                { method: 'GET', headers: { Accept: 'application/json' } },
                CELO_METADATA_TIMEOUT_MS,
              );
        const next = applyCeloMetadata(item, body);
        if (next !== item) enriched.set(item.id, next);
      } catch {
        // Placeholder stands; the chain result is unaffected.
      }
    }),
  );
  if (enriched.size === 0) return items;
  return items.map((item) => enriched.get(item.id) ?? item);
}
