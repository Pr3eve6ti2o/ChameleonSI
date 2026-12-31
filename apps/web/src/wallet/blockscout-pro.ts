// apps/web/src/wallet/blockscout-pro.ts
/**
 * A-CL11: Blockscout Pro API migration, ready before it is needed.
 *
 * Blockscout retired the per-instance APIs on 2026-07-01: every
 * call is meant to carry a Pro key (`proapi_` prefix, free tier
 * 100k credits/day at 5 RPS, from dev.blockscout.com) against the
 * unified host — `https://api.blockscout.com/<chain_id>/api/v2/...`
 * for REST, `https://api.blockscout.com/v2/api?chain_id=<id>&...`
 * for the Etherscan-compatible surface. Per-instance hosts still
 * answer keyless today (borrowed time), so this module is the
 * migration path, not a switch that breaks the keyless build:
 *
 * - No key configured (the shipped default): every helper returns
 *   null and callers use the per-instance routes exactly as
 *   before. Nothing changes for a keyless build.
 * - `VITE_BLOCKSCOUT_API_KEY` set at build time to a `proapi_`
 *   key: callers try the Pro route first and fall back to the
 *   per-instance route when Pro does not answer (unknown chain
 *   coverage, free-tier chain exclusions such as Base, quota, or
 *   a CORS refusal — the Pro host's browser CORS is not
 *   documented as permissive, so the fallback is load-bearing).
 *
 * The key is a build-time Vite variable, inlined into the public
 * bundle like the other provider keys: treat it as public, use a
 * dedicated free-tier key, and never commit a value. The key is
 * only ever attached to api.blockscout.com URLs — never sent to
 * a per-instance or third-party host.
 */

export const BLOCKSCOUT_API_KEY_ENV = 'VITE_BLOCKSCOUT_API_KEY';
export const BLOCKSCOUT_PRO_ORIGIN = 'https://api.blockscout.com';

/** A well-formed Pro key, or null (unset, blank, or not proapi_). */
export function normalizeBlockscoutApiKey(
  value: unknown,
): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  // Keys are issued with the proapi_ prefix; anything else is a
  // misconfiguration (a legacy per-instance UUID key no longer
  // works) and must not be sent — fall back to keyless routes.
  if (!/^proapi_[A-Za-z0-9_-]{8,}$/.test(trimmed)) return null;
  return trimmed;
}

/** The build-time Pro key, or null when not configured. */
export function readBlockscoutApiKey(): string | null {
  const value = (import.meta.env as Record<string, unknown>)[
    BLOCKSCOUT_API_KEY_ENV
  ];
  return normalizeBlockscoutApiKey(value);
}

/**
 * Pro REST v2 base for a chain, e.g.
 * https://api.blockscout.com/1/api/v2 — or null without a key
 * or a usable chain id.
 */
export function blockscoutProV2Base(
  evmChainId: number,
  apiKey: string | null,
): string | null {
  if (apiKey === null) return null;
  if (!Number.isSafeInteger(evmChainId) || evmChainId <= 0) return null;
  return `${BLOCKSCOUT_PRO_ORIGIN}/${evmChainId}/api/v2`;
}

/**
 * Pro Etherscan-compatible base for a chain:
 * https://api.blockscout.com/v2/api?chain_id=<id> — callers
 * append &module=... exactly as for a per-instance base that
 * already carries a query string. Null without a key.
 */
export function blockscoutProEtherscanBase(
  evmChainId: number,
  apiKey: string | null,
): string | null {
  if (apiKey === null) return null;
  if (!Number.isSafeInteger(evmChainId) || evmChainId <= 0) return null;
  return `${BLOCKSCOUT_PRO_ORIGIN}/v2/api?chain_id=${evmChainId}`;
}

/** True for a Blockscout-hosted per-instance API/explorer URL. */
export function isBlockscoutInstanceUrl(url: string): boolean {
  try {
    const host = new URL(url).hostname;
    return host === 'blockscout.com' || host.endsWith('.blockscout.com');
  } catch {
    return false;
  }
}

/**
 * Attach the key as the documented `apikey` query parameter.
 * Only api.blockscout.com URLs receive it; any other URL is
 * returned unchanged so the key can never leak to a per-instance
 * or third-party host through a fallback path.
 */
export function withBlockscoutApiKey(
  url: string,
  apiKey: string | null,
): string {
  if (apiKey === null) return url;
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return url;
  }
  if (parsed.origin !== BLOCKSCOUT_PRO_ORIGIN) return url;
  parsed.searchParams.set('apikey', apiKey);
  return parsed.toString();
}
