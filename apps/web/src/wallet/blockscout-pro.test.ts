import { describe, expect, it } from 'vitest';
import {
  blockscoutProEtherscanBase,
  blockscoutProV2Base,
  isBlockscoutInstanceUrl,
  normalizeBlockscoutApiKey,
  withBlockscoutApiKey,
} from './blockscout-pro';
import { blockscoutNftsUrl } from './nfts/blockscout-nfts';

// Fixture key only — never a real provider key.
const KEY = 'proapi_fixture1234';

describe('blockscout pro migration (A-CL11)', () => {
  it('accepts only proapi_ keys', () => {
    expect(normalizeBlockscoutApiKey(KEY)).toBe(KEY);
    expect(normalizeBlockscoutApiKey(`  ${KEY}  `)).toBe(KEY);
    expect(normalizeBlockscoutApiKey('')).toBeNull();
    expect(normalizeBlockscoutApiKey(undefined)).toBeNull();
    // A legacy per-instance UUID key no longer works; never send it.
    expect(
      normalizeBlockscoutApiKey('cd6bd6d9-1234-1234-1234-123456789abc'),
    ).toBeNull();
    expect(normalizeBlockscoutApiKey('proapi_')).toBeNull();
  });

  it('builds Pro bases only with a key and a usable chain id', () => {
    expect(blockscoutProV2Base(1, KEY)).toBe(
      'https://api.blockscout.com/1/api/v2',
    );
    expect(blockscoutProV2Base(42220, KEY)).toBe(
      'https://api.blockscout.com/42220/api/v2',
    );
    expect(blockscoutProV2Base(1, null)).toBeNull();
    expect(blockscoutProV2Base(0, KEY)).toBeNull();
    expect(blockscoutProEtherscanBase(10, KEY)).toBe(
      'https://api.blockscout.com/v2/api?chain_id=10',
    );
    expect(blockscoutProEtherscanBase(10, null)).toBeNull();
  });

  it('attaches the key only to api.blockscout.com URLs', () => {
    expect(
      withBlockscoutApiKey(
        'https://api.blockscout.com/1/api/v2/addresses/0xabc/transactions?items_count=20',
        KEY,
      ),
    ).toContain(`apikey=${KEY}`);
    // Fallback hosts never receive the key.
    expect(
      withBlockscoutApiKey(
        'https://eth.blockscout.com/api/v2/addresses/0xabc/transactions',
        KEY,
      ),
    ).toBe(
      'https://eth.blockscout.com/api/v2/addresses/0xabc/transactions',
    );
    expect(
      withBlockscoutApiKey('https://example.invalid/api', KEY),
    ).toBe('https://example.invalid/api');
    expect(
      withBlockscoutApiKey('https://api.blockscout.com/1/api/v2/stats', null),
    ).toBe('https://api.blockscout.com/1/api/v2/stats');
  });

  it('recognises Blockscout-hosted instance URLs', () => {
    expect(isBlockscoutInstanceUrl('https://eth.blockscout.com/api')).toBe(
      true,
    );
    expect(isBlockscoutInstanceUrl('https://celo.blockscout.com')).toBe(true);
    expect(isBlockscoutInstanceUrl('https://api.routescan.io')).toBe(false);
    expect(
      isBlockscoutInstanceUrl('https://eth.blockscout.com.evil.example/api'),
    ).toBe(false);
    expect(isBlockscoutInstanceUrl('not a url')).toBe(false);
  });

  it('builds NFT URLs on both per-instance and Pro bases', () => {
    expect(
      blockscoutNftsUrl('https://celo.blockscout.com', '0xabc'),
    ).toContain('https://celo.blockscout.com/api/v2/addresses/0xabc/nft?');
    expect(
      blockscoutNftsUrl('https://api.blockscout.com/42220/api/v2', '0xabc'),
    ).toContain(
      'https://api.blockscout.com/42220/api/v2/addresses/0xabc/nft?',
    );
  });
});
