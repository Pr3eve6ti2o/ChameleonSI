// @vitest-environment jsdom
// BR-27: switching wallet while a lookup is in flight, to a wallet
// with a fresh cache, must not leave the refresh indicator on.
import { describe, expect, it, vi } from 'vitest';
import { createRoot } from 'react-dom/client';
import { act } from 'react';
import { nftCacheKeyFor, useNfts, writeNftCache } from './use-nfts';
import type { NftLookupAddresses } from '../wallet/nfts/index';

vi.mock('../wallet/nfts/index', () => ({
  lookupNfts: vi.fn(
    () =>
      new Promise(() => {
        // Never settles: wallet A's lookup stays in flight.
      }),
  ),
  lookupDisplayNfts: vi.fn(async () => []),
}));

const testGlobal = globalThis as typeof globalThis & {
  IS_REACT_ACT_ENVIRONMENT?: boolean;
};

describe('useNfts refresh indicator (BR-27)', () => {
  it('clears refreshing when switching to a fresh-cache wallet', async () => {
    const walletA: NftLookupAddresses = { evmAddress: '0xaaaa', tonAddress: null };
    const walletB: NftLookupAddresses = { evmAddress: '0xbbbb', tonAddress: null };
    writeNftCache(window.localStorage, nftCacheKeyFor(walletB), {
      items: [],
      checkedChains: ['Ethereum'],
      uncheckedChains: [],
      failedSources: [],
      unavailableSources: [],
      truncated: false,
      fetchedAt: Date.now(),
    });

    const seenRef: { current: ReturnType<typeof useNfts> | null } = {
      current: null,
    };
    function Probe({ addresses }: { addresses: NftLookupAddresses }) {
      seenRef.current = useNfts(addresses, true);
      return null;
    }

    const div = document.createElement('div');
    document.body.appendChild(div);
    const root = createRoot(div);
    const previous = testGlobal.IS_REACT_ACT_ENVIRONMENT;
    testGlobal.IS_REACT_ACT_ENVIRONMENT = true;
    try {
      await act(async () => {
        root.render(<Probe addresses={walletA} />);
      });
      expect(seenRef.current?.refreshing).toBe(true);

      await act(async () => {
        root.render(<Probe addresses={walletB} />);
      });
      expect(seenRef.current?.refreshing).toBe(false);
      expect(seenRef.current?.state.kind).toBe('none');
    } finally {
      await act(async () => {
        root.unmount();
      });
      div.remove();
      window.localStorage.clear();
      if (previous === undefined) {
        delete testGlobal.IS_REACT_ACT_ENVIRONMENT;
      } else {
        testGlobal.IS_REACT_ACT_ENVIRONMENT = previous;
      }
    }
  });
});
