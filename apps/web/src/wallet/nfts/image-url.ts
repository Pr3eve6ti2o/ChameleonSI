// NFT image URL safety (Batch 6, DECISIONS §104; artwork-host
// opening 2026-12-27, owner order). NFT artwork lives on arbitrary
// collection/CDN hosts, so pinning img-src to a handful of origins
// left most real artwork on the placeholder tile. Artwork may now
// load from any https host (CSP img-src 'self' data: https: in
// app/security-headers.ts), with these guards kept:
// - https only (http:, javascript:, blob:, data: never render);
// - no credentials in the URL and no non-default port;
// - no loopback/private/link-local or single-label intranet host,
//   so metadata cannot point the wallet at a local service;
// - ipfs:// and ar:// rewrite onto public gateways, and an IPFS
//   gateway failure retries the same CID on the fallback gateways.
// SVG is rendered through <img> only (script-inert in that
// context), never inline or as a document, always with
// referrerPolicy="no-referrer" at the render site. A
// tokenURI/metadata URL is fetched only by the bounded Celo
// fallback (celo-metadata.ts), and only when it is ipfs:// or
// inline data: JSON — never an arbitrary https host.

/** Known provider-thumbnail and gateway hosts. Not an allowlist:
    any public https artwork host renders (see header). */
export const NFT_IMAGE_GATEWAY_HOSTS: readonly string[] = [
  'cache.tonapi.io',
  'cache.tonkeeper.com',
  'ipfs.io',
  'dweb.link',
  'nftstorage.link',
  'ipfs.filebase.io',
  'gateway.pinata.cloud',
  'arweave.net',
  'raw.githubusercontent.com',
  'assets.coingecko.com',
  'coin-images.coingecko.com',
  'tokens.1inch.io',
  'tokens.pancakeswap.finance',
];

// Live-verified 2026-12-28: ipfs.io and dweb.link answer 403 with
// Cross-Origin-Resource-Policy blocking <img> use, and
// nftstorage.link 302-redirects to ipfs.io, so artwork starting
// there mostly exhausted fallbacks on the placeholder tile.
// ipfs.filebase.io and gateway.pinata.cloud served the same CIDs
// 200 in Chromium. Primary is filebase; pinata is the fallback.
const IPFS_GATEWAY = 'https://ipfs.filebase.io/ipfs/';
// Ordered fallback gateways for an ipfs.io URL that fails to load.
const IPFS_FALLBACK_GATEWAYS: readonly string[] = [
  'https://gateway.pinata.cloud/ipfs/',
  'https://ipfs.filebase.io/ipfs/',
];

/**
 * Fallback URLs for a renderable NFT image, in try order. Only
 * IPFS-gateway URLs get fallbacks (the same CID path on another
 * gateway); anything else returns []. Pure and total.
 */
export function nftImageFallbackUrls(url: string | null): string[] {
  if (url === null) return [];
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return [];
  }
  const host = parsed.hostname.toLowerCase();
  const isIpfsGateway =
    host === 'ipfs.io' ||
    host === 'dweb.link' ||
    host === 'nftstorage.link' ||
    host === 'ipfs.filebase.io' ||
    host === 'gateway.pinata.cloud';
  if (!isIpfsGateway || !parsed.pathname.startsWith('/ipfs/')) return [];
  const rest = parsed.pathname.slice('/ipfs/'.length) + parsed.search;
  if (rest === '' || /[\s"'<>\\]/.test(rest)) return [];
  return IPFS_FALLBACK_GATEWAYS.map((gateway) => gateway + rest).filter(
    (candidate) => candidate !== url,
  );
}
const ARWEAVE_GATEWAY = 'https://arweave.net/';
const MAX_IMAGE_URL_LENGTH = 2048;

// CIDv0 (Qm + 44 base58) or CIDv1 (baf… base32). Content-addressed,
// so the gateway host that named it does not matter: the same CID
// on the working primary gateway is the same artwork.
const IPFS_CID_PATTERN =
  /^(?:Qm[1-9A-HJ-NP-Za-km-z]{44}|baf[a-z2-7]{20,120})$/;

/**
 * If `value` is an http(s) IPFS-gateway URL (/ipfs/<CID>/… on any
 * public host), return the same CID path on the primary gateway.
 * Live Celo Blockscout rows (2026-12-28) name artwork as
 * http://ipfs*.node.blockscout.com/ipfs/<CID> — 52 of 61 rows for
 * the watch address — which the https-only rule dropped to the
 * placeholder tile. Rewriting the CID, never fetching the http
 * host, keeps the https-only guarantee. Null for anything else.
 */
export function ipfsGatewayRewrite(value: string): string | null {
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    return null;
  }
  if (url.protocol !== 'https:' && url.protocol !== 'http:') return null;
  if (url.username !== '' || url.password !== '') return null;
  if (!url.pathname.startsWith('/ipfs/')) return null;
  const rest = url.pathname.slice('/ipfs/'.length);
  const cid = rest.split('/')[0] ?? '';
  if (!IPFS_CID_PATTERN.test(cid)) return null;
  if (/[\s"'<>\\]/.test(rest)) return null;
  return IPFS_GATEWAY + rest + url.search;
}

/** Loopback, private, link-local and intranet hosts never render:
    collection metadata must not aim the wallet at a local service. */
function isPrivateArtworkHost(hostname: string): boolean {
  const host = hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (
    host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal') ||
    host.endsWith('.home') ||
    host.endsWith('.lan')
  ) {
    return true;
  }
  // IPv6 literals: loopback, unspecified, link-local, unique-local.
  if (host.includes(':')) {
    return (
      host === '::1' ||
      host === '::' ||
      host.startsWith('fe8') ||
      host.startsWith('fe9') ||
      host.startsWith('fea') ||
      host.startsWith('feb') ||
      host.startsWith('fc') ||
      host.startsWith('fd')
    );
  }
  const ipv4 = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(host);
  if (ipv4 !== null) {
    const [a, b] = [Number(ipv4[1]), Number(ipv4[2])];
    return (
      a === 0 ||
      a === 10 ||
      a === 127 ||
      (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) ||
      (a === 100 && b >= 64 && b <= 127) ||
      a >= 240
    );
  }
  // A single-label host is an intranet name, never public artwork.
  return !host.includes('.');
}

/**
 * Process an untrusted image URL into a renderable one, or null for
 * the placeholder tile. Pure and total: never throws.
 */
export function safeNftImageUrl(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  const value = raw.trim();
  if (value === '') return null;

  // data: URLs are refused outright (2026-12-13): metadata-supplied
  // data:image/svg+xml is a known stored-XSS vector class.
  if (/^data:/i.test(value)) return null;

  if (value.length > MAX_IMAGE_URL_LENGTH) return null;

  // ipfs://CID/path and ipfs://ipfs/CID/path → public gateway.
  if (/^ipfs:\/\//i.test(value)) {
    const rest = value.slice('ipfs://'.length).replace(/^ipfs\//i, '');
    if (rest === '' || /[\s"'<>\\]/.test(rest)) return null;
    return IPFS_GATEWAY + rest;
  }
  // ar://txid → public gateway.
  if (/^ar:\/\//i.test(value)) {
    const rest = value.slice('ar://'.length);
    if (rest === '' || /[\s"'<>\\]/.test(rest)) return null;
    return ARWEAVE_GATEWAY + rest;
  }

  let url: URL;
  try {
    url = new URL(value);
  } catch {
    return null;
  }
  if (url.username !== '' || url.password !== '') return null;
  if (url.hostname === '' || isPrivateArtworkHost(url.hostname)) return null;
  // IPFS-gateway URLs (http or https, any public host): same CID
  // path on the working primary gateway instead of a doomed first
  // load — blocked gateways (see IPFS_GATEWAY note) and Celo
  // Blockscout's http://ipfs*.node.blockscout.com rows alike.
  const rewritten = ipfsGatewayRewrite(value);
  if (rewritten !== null) return rewritten;
  if (url.protocol !== 'https:') return null;
  if (url.port !== '' && url.port !== '443') return null;
  const host = url.hostname.toLowerCase();
  if (
    (host === 'ipfs.io' || host === 'dweb.link' || host === 'nftstorage.link') &&
    url.pathname.startsWith('/ipfs/')
  ) {
    return IPFS_GATEWAY + url.pathname.slice('/ipfs/'.length) + url.search;
  }
  return url.toString();
}

/**
 * First renderable candidate as the artwork, the next distinct
 * renderable candidate as its one fallback. Providers name the
 * same art under thumbnail/preview/image fields; trying them in
 * the caller's order (thumbnail first where one exists) is what
 * gets real artwork on the tile instead of the placeholder.
 */
export function safeNftImagePair(candidates: readonly unknown[]): {
  imageUrl: string | null;
  imageFallbackUrl: string | null;
} {
  const safe: string[] = [];
  for (const candidate of candidates) {
    const url = safeNftImageUrl(candidate);
    if (url !== null && !safe.includes(url)) safe.push(url);
    if (safe.length === 2) break;
  }
  return {
    imageUrl: safe[0] ?? null,
    imageFallbackUrl: safe[1] ?? null,
  };
}
