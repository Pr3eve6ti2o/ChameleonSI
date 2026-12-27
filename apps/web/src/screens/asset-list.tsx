import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { Button } from '../ui/components/button';
import { Input } from '../ui/components/input';
import { useWallet } from '../state/wallet-context';
import { Card } from '../ui/components/card';
import { AssetRows } from './asset-rows';
import { TokensNftsSwitch, type AssetTab } from './tokens-nfts-switch';
import { NftPanel } from './nft-grid';
import { useLivePrices } from './use-live-prices';
import { useLiveBalances } from './use-live-balances';
import { useHideZero } from './use-hide-zero';
import { useHideSmall } from './use-hide-small';
import { EmptyState } from '../ui/components/patterns';

/**
 * Full asset list — the same real-balance rows as the dashboard, with the
 * same live CoinGecko per-unit prices. No portfolio total exists on this
 * screen, so none is shown or fabricated: a row shows its per-unit price
 * when fresh ("$61,706.00") and says Unavailable — or a quiet dash when the feed errored — otherwise,
 * never a silent empty and never a fabricated number.
 */
export function AssetListScreen() {
  // Live balances (watch-only display programme): the 45 s poll that
  // keeps the rows fresh and auto-retries failed fetches.
  useLiveBalances();
  const [hideZero, setHideZero, hideZeroError] = useHideZero();
  const [hideSmall, setHideSmall, hideSmallError] = useHideSmall();
  // §5.6 (U2a): which asset view is showing — Tokens (the list) or
  // NFTs (Batch 6 + §123: real holdings, or labelled display items).
  const [searchParams] = useSearchParams();
  const [assetTab, setAssetTab] = useState<AssetTab>(
    searchParams.get('tab') === 'nfts' ? 'nfts' : 'tokens',
  );
  // Lane 2: the filter bar's search — 22 grouped rows are not scannable by
  // scrolling alone. Client-side only, matches name, symbol or chain.
  const [query, setQuery] = useState('');
  const { vaultState, addresses } = useWallet();
  // While locked the search bar is read-only.
  const isLocked = vaultState === 'locked';
  // (3) A watch-only-only wallet has no vault, but it DOES have
  // balances — refreshBalances reads the watched addresses — so the
  // no-wallet empty state must not hide the list from it. The list
  // below renders the watch balances (the rows are the watched
  // addresses' own), with a banner saying so and pointing at
  // /wallets.
  const hasWatchOnly = Object.values(addresses ?? {}).some(
    (list) => (list ?? []).length > 0,
  );
  const showNoWalletState = vaultState === 'no-vault' && !hasWatchOnly;
  const { pricesState, pricesLoading, pricesSettled, refreshPrices, tokenPricesState, tokenPricesLoading, tokenPricesSettled, refreshTokenPrices } =
    useLivePrices();
  // Deep Audit 5 (Lane F1, E-N7): the "Show all N chains" button sat
  // 6 px above the sticky nav when clean (745-769 @390) and under it
  // when balances failed (retry line + loading line push it ~80 px
  // down, live 825-849). The screen compacts below desktop only:
  // tighter section gaps, a slimmer banner + filter bar, and the
  // allocation shows its top 3 chains on phones (see asset-rows).
  // Desktop is untouched. Measured shift ~120 px; the button lands
  // at ~649 clean, ~721 in the worst observed failure state.
  return (
    <div className="space-y-6 max-desktop:space-y-3">
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-2xl font-bold leading-8 text-panel-text">Assets</h1>
      </div>

      {/*
        P0-A (no-wallet zeros): with no wallet the list is hidden
        entirely — 22 grouped rows of $0.00 presented as the user's money are
        gone, not bannered over. The empty state (Aceternity Empty
        States structure, RESEARCH.md §11: illustration + one plain
        line + actions) says why and offers the two ways in: Create
        and Import. Live prices stay one tap away: the Bitcoin asset
        page shows the live market price with no wallet ("See live
        prices"). Locked and unlocked vaults never see this state —
        they get the filter bar and the rows below.
      */}
      {/* P3-B (style B): the no-wallet state is a flat card — no hard
          offset shadow, no wobble. The shadow was the most cartoon
          element on this screen after the radius. */}
      {showNoWalletState ? (
        <EmptyState
          title="No wallet yet."
          action={
            <span className="flex flex-wrap items-center justify-center gap-2">
              <Button type="button" size="lg" asChild>
                <Link to="/create-wallet">Create a wallet</Link>
              </Button>
              <Button type="button" variant="secondary" size="md" asChild>
                <Link to="/import-wallet">Import a wallet</Link>
              </Button>
              <Button type="button" variant="ghost" asChild>
                <Link to="/assets/btc">See live prices</Link>
              </Button>
            </span>
          }
        />
      ) : (
        <>
      {/* Search bar (owner 2026-12-27: Watch-only section and the
          Add token / Hide zero / Hide small buttons removed). */}
      <div
        className="flex flex-wrap items-center gap-2 rounded-flat-lg border border-ink/15 bg-paper p-2"
        role="search"
        aria-label="Filter assets"
      >
        {/* Launch-loop-again iter8: Search is always shown, on
            Tokens as on NFTs (iter7). Hiding it while Hide zero
            filtered every row out made search unreachable in the
            default empty-wallet state; a typed query reveals
            matching zero rows. */}
                <div className="min-w-64 flex-1">
          <Input
            type="search"
            enterKeyHint="search"
            aria-label={
              assetTab === 'nfts' ? 'Search NFTs' : 'Search your assets'
            }
            
            placeholder="Search"
            disabled={isLocked}
            value={query}
            onChange={(event) => setQuery(event.target.value)}
          />
        </div>
        {/* Lane 4 (UX-major, data): while searching, name what the
            search matches — name, symbol, chain or the whole contract
            address — so an empty result reads as "not here", not as a
            broken search. §5.3 (U2a): no Verified mark on any token
            row — the mark lives only in the Add Token flow. */}
      </div>


      {/* §5.6 (U2a): Tokens and NFTs, same row, same level — tapping
          one switches the view. The NFT panel mounts only on its
          tab, so the lookup never runs on page load. */}
      {(hideZeroError !== '' || hideSmallError !== '') && (
        <p role="alert" className="text-base text-destructive">
          {hideZeroError !== '' ? hideZeroError : hideSmallError}
        </p>
      )}
      <TokensNftsSwitch value={assetTab} onChange={setAssetTab} disabled={isLocked} />

      {assetTab === 'tokens' ? (
        <Card>
          <AssetRows variant="table" hideZero={hideZero} hideSmall={hideSmall} onShowAll={() => { setHideZero(false); setHideSmall(false); }} prices={pricesState.entries} pricesNowMs={Date.now()} pricesLoading={pricesLoading} pricesSettled={pricesSettled} tokenPrices={tokenPricesState.entries} tokenPricesNowMs={Date.now()} tokenPricesLoading={tokenPricesLoading} tokenPricesSettled={tokenPricesSettled} query={query} onClearQuery={() => setQuery('')} onRefreshPrices={() => { refreshPrices(); refreshTokenPrices(); }} />
        </Card>
      ) : (
        <NftPanel query={query} />
      )}
        </>
      )}
    </div>
  );
}
