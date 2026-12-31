// Chameleonkit app-shell service worker (Lane 3D, Rank 4). Hand-rolled, no
// Workbox: the precache manifest is injected at build time by the
// `chameleonkit-sw` plugin in vite.config.ts, which replaces the two placeholder
// lines below (SW_VERSION, PRECACHE_URLS) and fails the build if the
// replacement does not happen. This file is never executed by Node — it
// is served as dist/sw.js, a separate static file, never bundled into
// dist/assets/*.js.
//
// Strategies (per-resource, no RPC/API data is ever cached — balances
// are money; the app-level localStorage caches already own TTL and
// stale UI):
// - Navigations: stale-while-revalidate for index.html, but the fresh
//   shell wins when it changed (audit W-18, 2026-11-30): the cached
//   shell serves at once unless the network fetch proves the shell body
//   differs, in which case the fresh response serves at once — a user
//   never runs the previous shell once after a security fix while
//   online. The wait for that proof is bounded
//   (NAVIGATION_FRESH_WAIT_MS); past it, or offline, the cached shell
//   serves and the background refresh lands in the cache for the next
//   navigation. A failed navigation with no cached shell serves the
//   precached offline page.
// - Hashed dist/assets/* (entry JS, CSS, fonts, logos, lazy route
//   chunks once fetched): CACHE-FIRST — Vite content-hashes the
//   filenames, so a hash change is a new URL and the cache can never
//   serve a stale bundle.
// - wallet-core.wasm: RUNTIME-CACHE after its first on-demand use
//   only — the 10.4 MB file is NEVER precached, and the app never
//   fetches it on boot (Lane J), so the first derivation still pays
//   the download and the second is compile-only.
// - Everything else (RPC/API/provider fetches, sw.js itself): pass
//   through untouched.
// Caches are versioned (chameleonkit-shell-<version> per deploy,
// chameleonkit-wasm-<wasm hash> per wallet-core build); activate deletes
// older chameleonkit-* caches but keeps the most recent previous shell
// cache, so a page still running the old shell can fetch its
// lazy chunks after a deploy (iter66). The CSP (script-src
// 'self') allows this same-origin worker script; the frame-buster in
// index.html is unaffected.

const SW_VERSION = "chameleonkit-sw-8d62bd0bac4f";
const WASM_VERSION = "5478f9b35019";
const PRECACHE_URLS = ["/ChameleonSI/assets/index-BouN57NU.js","/ChameleonSI/assets/vault-Cch5uGuj.js","/ChameleonSI/assets/api-key-store-D9XYPHMx.js","/ChameleonSI/assets/display-text-al87XOkI.js","/ChameleonSI/assets/core-y0XRwFj8.js","/ChameleonSI/assets/preload-helper-CnXstAR7.js","/ChameleonSI/assets/watch-only-families-fd14UvJY.js","/ChameleonSI/assets/isAddress-mbKV2-S7.js","/ChameleonSI/assets/utils-Bpv4vmSW.js","/ChameleonSI/assets/passphrase-DN5F-tCC.js","/ChameleonSI/assets/address-codecs-B-Eb5VM3.js","/ChameleonSI/assets/chains-zuhDwZmn.js","/ChameleonSI/assets/secp256k1-DnN0JGIS.js","/ChameleonSI/assets/rolldown-runtime-BCiCTKAo.js","/ChameleonSI/assets/withTimeout-DscP1Ru1.js","/ChameleonSI/assets/coin-type-keys-CUQtJJuv.js","/ChameleonSI/assets/sha2-Ul1O_3mP.js","/ChameleonSI/assets/starknet-derive-DlvM5mn-.js","/ChameleonSI/assets/chain-amount-format-BfioMV0x.js","/ChameleonSI/assets/tracker-CQH4743m.js","/ChameleonSI/assets/kaspa-address-ySD5fECe.js","/ChameleonSI/assets/tokens-BZ8rKQuR.js","/ChameleonSI/assets/identity-2cfVFnFV.js","/ChameleonSI/assets/provenance-address-TZBgPUjN.js","/ChameleonSI/assets/adapters-CV4lEcIi.js","/ChameleonSI/assets/prices-BUpFuKvk.js","/ChameleonSI/assets/price-feed-types-MceO8nZW.js","/ChameleonSI/assets/react-Cva3sfk7.js","/ChameleonSI/assets/lib-FRfkqeyu.js","/ChameleonSI/assets/wallet-context-CpdUjnmH.js","/ChameleonSI/assets/jsx-runtime-BB9-612F.js","/ChameleonSI/assets/button-DDWF48fU.js","/ChameleonSI/assets/input-DlkNW2YR.js","/ChameleonSI/assets/abstract-DAoL8swj.webp","/ChameleonSI/assets/algorand-D7KS34lB.webp","/ChameleonSI/assets/apechain-u0qunfPK.webp","/ChameleonSI/assets/aptos-BcahY9cO.webp","/ChameleonSI/assets/arbitrum-BHBoRy_F.webp","/ChameleonSI/assets/arbnova-CuJ-xEIk.webp","/ChameleonSI/assets/arc-BUEVwUYf.webp","/ChameleonSI/assets/astar-Cd74-L1w.webp","/ChameleonSI/assets/aurora-lwEC4zyw.webp","/ChameleonSI/assets/avalanchec-VlaalAbR.webp","/ChameleonSI/assets/axelar-EGQR0POE.webp","/ChameleonSI/assets/baloo-2-devanagari-wght-normal-B4j4n2PV.woff2","/ChameleonSI/assets/baloo-2-latin-ext-wght-normal-Dz43yst_.woff2","/ChameleonSI/assets/baloo-2-latin-wght-normal-B_TVFhwJ.woff2","/ChameleonSI/assets/baloo-2-vietnamese-wght-normal-C4ZonJY6.woff2","/ChameleonSI/assets/base-DEsjdp7Q.webp","/ChameleonSI/assets/berachain-B3mpv6De.webp","/ChameleonSI/assets/bitcoin-B-w4JoX7.webp","/ChameleonSI/assets/bob-D5vSb1uQ.webp","/ChameleonSI/assets/boba-DIvn2y3R.webp","/ChameleonSI/assets/cardano-Bg-XTMRM.webp","/ChameleonSI/assets/celestia-Baq3dsX1.webp","/ChameleonSI/assets/celo-BLm5MO_H.webp","/ChameleonSI/assets/cfxevm-CNlqvhTf.webp","/ChameleonSI/assets/chiliz-Ect_vbHM.webp","/ChameleonSI/assets/classic-CwmEfYW3.webp","/ChameleonSI/assets/core-Bp3W20Ne.webp","/ChameleonSI/assets/cosmos-PBe37_ND.webp","/ChameleonSI/assets/cronos-1Dsd4pZF.webp","/ChameleonSI/assets/dai-uqwOeux3.webp","/ChameleonSI/assets/doge-CWrAwo4M.webp","/ChameleonSI/assets/dydx-DizR9-Hz.webp","/ChameleonSI/assets/ethereum-B2HoYgx4.webp","/ChameleonSI/assets/fantom-DVspTAEv.webp","/ChameleonSI/assets/filecoin-D8-aFICQ.webp","/ChameleonSI/assets/flare-BIiXizFy.webp","/ChameleonSI/assets/flowevm-CUR2SvZH.webp","/ChameleonSI/assets/fraxtal-BPXoD0RQ.webp","/ChameleonSI/assets/fuse-BW459X1v.webp","/ChameleonSI/assets/gnosis-C5UEi8ud.webp","/ChameleonSI/assets/hedera-D0d1NnAx.webp","/ChameleonSI/assets/hemi-CQ_1fj7c.webp","/ChameleonSI/assets/hyperevm-CSIJmSdw.webp","/ChameleonSI/assets/hyperliquid-QksCJ1Jt.webp","/ChameleonSI/assets/immutable-C444XsQQ.webp","/ChameleonSI/assets/index-FBHy7gLE.css","/ChameleonSI/assets/ink-CMBMZMTb.webp","/ChameleonSI/assets/inter-latin-400-normal-C38fXH4l.woff2","/ChameleonSI/assets/inter-latin-500-normal-Cerq10X2.woff2","/ChameleonSI/assets/inter-latin-600-normal-LgqL8muc.woff2","/ChameleonSI/assets/inter-latin-700-normal-Yt3aPRUw.woff2","/ChameleonSI/assets/iotexevm-BTSKEWx_.webp","/ChameleonSI/assets/jetbrains-mono-latin-400-normal-V6pRDFza.woff2","/ChameleonSI/assets/juno-6o3P5jSO.webp","/ChameleonSI/assets/kaspa-BECJMXFz.webp","/ChameleonSI/assets/kavaevm-CBmGfWfY.webp","/ChameleonSI/assets/linea-BJIBehnh.webp","/ChameleonSI/assets/link-B328iydu.webp","/ChameleonSI/assets/litecoin-BBLEgHdl.webp","/ChameleonSI/assets/manta-d1q_dw_h.webp","/ChameleonSI/assets/mantle-BDvYdKAU.webp","/ChameleonSI/assets/metis-w1YaU7fW.webp","/ChameleonSI/assets/mode-twdXh9pu.webp","/ChameleonSI/assets/monad-CdSbBgNK.webp","/ChameleonSI/assets/nativeinjective-DKSjK7cg.webp","/ChameleonSI/assets/near-D2jdTK1j.webp","/ChameleonSI/assets/noble-AoUSD4y0.webp","/ChameleonSI/assets/noto-sans-sc-latin-400-normal-C8q2FS1w.woff2","/ChameleonSI/assets/noto-sans-sc-latin-600-normal-D5ts6k_I.woff2","/ChameleonSI/assets/noto-sans-sc-latin-700-normal-BzR54Sjf.woff2","/ChameleonSI/assets/opbnb-yFNeWoO-.webp","/ChameleonSI/assets/optimism-BmYzymVl.webp","/ChameleonSI/assets/osmosis-CCLrNNay.webp","/ChameleonSI/assets/pharos-BoNU8FjO.webp","/ChameleonSI/assets/plasma-D72fU9YQ.webp","/ChameleonSI/assets/polkadot-DoXvEUXx.webp","/ChameleonSI/assets/polygon-DAuhjDH1.webp","/ChameleonSI/assets/provenance-D4I9orLj.webp","/ChameleonSI/assets/pulsechain-N1Y1TOuK.webp","/ChameleonSI/assets/ripple-CGmpHwi_.webp","/ChameleonSI/assets/robinhood-WzWgTbuk.webp","/ChameleonSI/assets/ronin-0mOM9JYl.webp","/ChameleonSI/assets/rootstock-DfAOcT2i.webp","/ChameleonSI/assets/scroll-CQVj-9VA.webp","/ChameleonSI/assets/sei-CoNTShKk.webp","/ChameleonSI/assets/seievm-By-qrm1v.webp","/ChameleonSI/assets/smartchain-B4vr2D77.webp","/ChameleonSI/assets/solana-TrMGMQro.webp","/ChameleonSI/assets/soneium-CSgPmmL_.webp","/ChameleonSI/assets/songbird-D-IS9XHh.webp","/ChameleonSI/assets/sonic-C2ekR51W.webp","/ChameleonSI/assets/stable-CMAP8MoC.webp","/ChameleonSI/assets/starknet-pV6phNnQ.webp","/ChameleonSI/assets/stellar--ZjP618m.webp","/ChameleonSI/assets/sui-DKxOx4ZI.webp","/ChameleonSI/assets/syscoin-B6z6nX0i.webp","/ChameleonSI/assets/taiko-DwJDhvec.webp","/ChameleonSI/assets/telos-DrE3_MGW.webp","/ChameleonSI/assets/tezos-CuZBpbpv.webp","/ChameleonSI/assets/theta-D4twUiND.webp","/ChameleonSI/assets/ton-Dxf7UDCK.webp","/ChameleonSI/assets/tron-DIIqeLRO.webp","/ChameleonSI/assets/uni-BNQmGUXU.webp","/ChameleonSI/assets/unichain-DHgqj8Px.webp","/ChameleonSI/assets/usdc-D522Feaf.webp","/ChameleonSI/assets/usdt-DajLtUv3.webp","/ChameleonSI/assets/usdt0-C9KAjkNk.webp","/ChameleonSI/assets/velas-DYWfm3zE.webp","/ChameleonSI/assets/wbtc-DldBP5gU.webp","/ChameleonSI/assets/weth-s47iw14z.webp","/ChameleonSI/assets/worldchain-C0GbhZ9i.webp","/ChameleonSI/assets/xdc-BT74HNT3.webp","/ChameleonSI/assets/xlayer-CSu3yhL6.webp","/ChameleonSI/assets/zetaevm-Dtb11Wgc.webp","/ChameleonSI/assets/zksync-CrYItC32.webp","/ChameleonSI/assets/zora-D4jteYjM.webp","/ChameleonSI/favicon.svg","/ChameleonSI/index.html","/ChameleonSI/offline.html","/ChameleonSI/offline.js","/ChameleonSI/manifest.webmanifest","/ChameleonSI/icon-192.png","/ChameleonSI/icon-512.png","/ChameleonSI/icon-maskable-512.png"];

const SHELL_CACHE = `chameleonkit-shell-${SW_VERSION}`;
// Iter66: the WASM cache is keyed by the wasm bytes, not the
// shell version. Keyed by shell version, every deploy deleted
// it and the next derivation re-downloaded 10.36 MB of pinned,
// unchanged wasm.
const WASM_CACHE = `chameleonkit-wasm-${WASM_VERSION}`;
// The manifest always carries <base>index.html and <base>offline.html
// (the plugin guarantees both). The base is derived from the index
// URL so the same worker works under /ChameleonSI/ and under / (e2e build).
const INDEX_URL = PRECACHE_URLS.find((url) => url.endsWith('/index.html'));
const OFFLINE_URL = PRECACHE_URLS.find((url) => url.endsWith('/offline.html'));
const BASE_PATH =
  INDEX_URL === undefined ? '/' : INDEX_URL.slice(0, -'index.html'.length);
const PRECACHE_SET = new Set(PRECACHE_URLS);

const scope = globalThis;

// W-07 kill switch: a page (or a future emergency build) can post
// { type: 'CHAMELEONKIT_SW_KILL' } to unregister this worker and drop every
// chameleonkit-* cache, so a bad shell cannot persist. No UI sends it today.
scope.addEventListener('message', (event) => {
  // BAWA_SW_KILL is the pre-rebrand spelling; accept both.
  if (event.data?.type !== 'CHAMELEONKIT_SW_KILL' && event.data?.type !== 'BAWA_SW_KILL') return;
  event.waitUntil(
    scope.caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter((key) => key.startsWith('chameleonkit-') || key.startsWith('bawa-'))
            .map((key) => scope.caches.delete(key)),
        ),
      )
      .then(() => scope.registration.unregister()),
  );
});

scope.addEventListener('install', (event) => {
  event.waitUntil(
    scope.caches
      .open(SHELL_CACHE)
      .then((cache) => cache.addAll(PRECACHE_URLS))
      .then(() => scope.skipWaiting()),
  );
});

scope.addEventListener('activate', (event) => {
  event.waitUntil(
    scope.caches
      .keys()
      .then((keys) => {
        // Iter66: keep the most recent previous shell cache
        // (CacheStorage keys are in creation order). The page
        // that triggered this update still runs the old shell;
        // deleting its cache at once left its not-yet-fetched
        // lazy chunks 404ing on the replaced server tree.
        const previousShell = keys
          .filter((key) => key.startsWith('chameleonkit-shell-') && key !== SHELL_CACHE)
          .pop();
        return Promise.all(
          keys
            .filter(
              (key) =>
                (key.startsWith('chameleonkit-') || key.startsWith('bawa-')) &&
                key !== SHELL_CACHE &&
                key !== WASM_CACHE &&
                key !== previousShell,
            )
            .map((key) => scope.caches.delete(key)),
        );
      })
      .then(() => scope.clients.claim()),
  );
});

async function cacheFirst(request, cacheName, fallbackToAnyCache = false) {
  const cache = await scope.caches.open(cacheName);
  // Match by URL string, NOT by the fetch event's Request object,
  // and ignore Vary: observed 2026-11-29 in Chromium — vite preview
  // answers every asset with `Vary: Origin`, and Cache.match then
  // compares the query's Origin header against the header of the
  // request that stored the entry. The precache fetch (from the
  // worker) sends no Origin, while a document subresource fetch
  // sends `Origin: <page origin>` — so cache.match(event.request)
  // MISSES entries that cache.match(url-string) hits, and the
  // cached shell could not boot offline. Matching by URL with
  // ignoreVary makes the cache key the URL alone (the responses
  // are same-origin and never vary by Origin in practice).
  const cached = await cache.match(request.url, {
    ignoreSearch: true,
    ignoreVary: true,
  });
  if (cached !== undefined) return cached;
  // Iter66: an asset the current shell cache lacks may still be
  // in the kept previous shell cache (the open page predates
  // this deploy). Serve it when the network cannot: offline, or
  // a 404 from the replaced server tree.
  const fromKeptCache = async () => {
    if (!fallbackToAnyCache) return undefined;
    return scope.caches.match(request.url, {
      ignoreSearch: true,
      ignoreVary: true,
    });
  };
  let response;
  try {
    response = await scope.fetch(request);
  } catch (error) {
    const kept = await fromKeptCache();
    if (kept !== undefined) return kept;
    throw error;
  }
  if (!response.ok) {
    const kept = await fromKeptCache();
    if (kept !== undefined) return kept;
    return response;
  }
  // Iter66: caching is best-effort. A quota rejection, or a 206
  // range response (which Cache.put rejects), must not fail a
  // fetch that already succeeded.
  if (response.status !== 206) {
    await cache.put(request, response.clone()).catch(() => undefined);
  }
  return response;
}

// How long a navigation waits for the network before serving the cached
// shell (audit W-18, 2026-11-30): the shell is small, so a fast network
// answers well inside this; past it, the cached shell serves and the
// background refresh still lands in the cache for the next navigation.
const NAVIGATION_FRESH_WAIT_MS = 2000;

async function handleNavigation() {
  if (INDEX_URL === undefined) return scope.fetch(scope.location.href);
  const cache = await scope.caches.open(SHELL_CACHE);
  const cached = await cache.match(INDEX_URL, {
    ignoreSearch: true,
    ignoreVary: true,
  });
  const network = scope
    .fetch(INDEX_URL)
    .then(async (response) => {
      if (!response.ok) return undefined;
      // A shell change (e.g. a security fix) shows only in the body: the
      // URL is the same every build, so compare the fresh body with the
      // cached one and serve the fresh shell at once when they differ.
      // The clones are consumed by the put and the read; the original is
      // returned untouched. An unreadable body is treated as unchanged —
      // the put above already stored the new shell for the next
      // navigation, so the stale serve costs one load at most.
      const freshText = await response
        .clone()
        .text()
        .catch(() => undefined);
      // Iter66: a put rejection (quota) must not discard a
      // fresh shell that fetched fine.
      await cache
        .put(INDEX_URL, response.clone())
        .catch(() => undefined);
      if (cached === undefined) return response;
      const cachedText = await cached
        .clone()
        .text()
        .catch(() => undefined);
      if (
        freshText !== undefined &&
        cachedText !== undefined &&
        cachedText !== freshText
      ) {
        return response;
      }
      return undefined;
    })
    .catch(() => undefined);
  if (cached !== undefined) {
    // Serve the cached shell at once when the network is slow, fails, or
    // confirms the shell is unchanged; serve the fresh shell at once
    // when the network proves it changed.
    const fresh = await Promise.race([
      network,
      new Promise((resolve) =>
        setTimeout(() => resolve(undefined), NAVIGATION_FRESH_WAIT_MS),
      ),
    ]);
    if (fresh !== undefined) return fresh;
    void network;
    return cached;
  }
  const fresh = await network;
  if (fresh !== undefined) return fresh;
  if (OFFLINE_URL !== undefined) {
    const offline = await cache.match(OFFLINE_URL, {
      ignoreSearch: true,
      ignoreVary: true,
    });
    if (offline !== undefined) return offline;
  }
  return new Response('Chameleonkit Web Wallet is offline.', { status: 503 });
}

scope.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  // Cross-origin (every RPC/API/provider origin): never intercepted,
  // never cached.
  if (url.origin !== scope.location.origin) return;
  const path = url.pathname;
  // The worker script itself: let the browser manage updates.
  if (path === `${BASE_PATH}sw.js`) return;
  if (request.mode === 'navigate') {
    event.respondWith(handleNavigation());
    return;
  }
  // wallet-core.wasm: runtime-cached after first on-demand use only.
  if (path === `${BASE_PATH}wallet-core.wasm`) {
    event.respondWith(cacheFirst(request, WASM_CACHE));
    return;
  }
  // Precached shell files + hashed assets (including lazy route chunks
  // once fetched): cache-first.
  if (PRECACHE_SET.has(path) || path.startsWith(`${BASE_PATH}assets/`)) {
    event.respondWith(cacheFirst(request, SHELL_CACHE, true));
  }
});
