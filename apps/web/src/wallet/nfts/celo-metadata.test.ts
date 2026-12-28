import { describe, expect, it } from 'vitest';
import {
  applyCeloMetadata,
  decodeAbiString,
  enrichCeloNftMetadata,
  metadataSource,
  tokenUriCallData,
} from './celo-metadata';
import { safeNftImageUrl } from './image-url';
import type { NftItem } from './types';
import type { FetchTransport } from '../adapters/types';

const CID = 'QmNSJtpv8W85T3ZSPtmaZvSS3bK8jp7Pus36qT8beEE42e';
const CID1 = 'bafkreia63i7kmdg3h43prb7t4soxsegwmmgjbk7dbym67r3snfnmaygks4';

function abiString(value: string): string {
  const bytes = new TextEncoder().encode(value);
  const hex = [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('');
  const padded = hex.padEnd(Math.ceil(hex.length / 64) * 64, '0');
  return (
    '0x' +
    (32).toString(16).padStart(64, '0') +
    bytes.length.toString(16).padStart(64, '0') +
    padded
  );
}

function celoItem(overrides: Partial<NftItem> = {}): NftItem {
  return {
    id: 'celo:0x20fd62c4c0976e9e39bc3bdb6c4069d71094badc:71094',
    provenance: 'onchain',
    chain: 'celo',
    chainLabel: 'Celo',
    networkId: 'celo',
    standard: 'erc721',
    contractAddress: '0x20fD62c4C0976e9E39Bc3bdb6C4069D71094BadC',
    tokenId: '71094',
    amount: '1',
    name: 'NFT #71094',
    collectionName: '',
    description: '',
    imageUrl: null,
    imageFallbackUrl: null,
    traits: [],
    explorerUrl: null,
    suspectedSpam: true,
    source: 'blockscout',
    fetchedAt: 0,
    ...overrides,
  };
}

describe('http IPFS gateway artwork (Celo Blockscout rows)', () => {
  it('rewrites http gateway CIDs onto the working https gateway', () => {
    expect(
      safeNftImageUrl(`http://ipfs.node.blockscout.com/ipfs/${CID}`),
    ).toBe(`https://ipfs.filebase.io/ipfs/${CID}`);
    expect(
      safeNftImageUrl(`http://ipfs-debug.node.blockscout.com/ipfs/${CID1}`),
    ).toBe(`https://ipfs.filebase.io/ipfs/${CID1}`);
    expect(safeNftImageUrl(`https://example.com/ipfs/${CID}/1.png`)).toBe(
      `https://ipfs.filebase.io/ipfs/${CID}/1.png`,
    );
  });

  it('still refuses http non-IPFS and non-CID paths', () => {
    expect(safeNftImageUrl('http://example.com/art/1.png')).toBeNull();
    expect(safeNftImageUrl('http://ipfs.io/ipfs/x')).toBeNull();
    expect(safeNftImageUrl('http://127.0.0.1/ipfs/' + CID)).toBeNull();
  });
});

describe('celo tokenURI fallback', () => {
  it('builds tokenURI/uri call data and decodes ABI strings', () => {
    expect(tokenUriCallData('erc721', '71094')).toMatch(/^0xc87b56dd0+115b6$/);
    expect(tokenUriCallData('erc1155', '1')).toMatch(/^0x0e89341c0+1$/);
    expect(tokenUriCallData('erc721', 'x')).toBeNull();
    expect(decodeAbiString(abiString('ipfs://abc'))).toBe('ipfs://abc');
    expect(decodeAbiString('0x1234')).toBeNull();
    expect(decodeAbiString(null)).toBeNull();
  });

  it('only ipfs or inline JSON metadata is ever read', () => {
    expect(metadataSource(`ipfs://${CID}/meta.json`, '1')).toEqual({
      kind: 'url',
      url: `https://ipfs.filebase.io/ipfs/${CID}/meta.json`,
    });
    expect(
      metadataSource(`http://ipfs.node.blockscout.com/ipfs/${CID}`, '1'),
    ).toEqual({ kind: 'url', url: `https://ipfs.filebase.io/ipfs/${CID}` });
    expect(metadataSource('https://tracker.example/meta.json', '1')).toBeNull();
    expect(metadataSource('http://169.254.1.1/meta.json', '1')).toBeNull();
    const inline = metadataSource(
      'data:application/json;base64,' +
        btoa(JSON.stringify({ name: 'A', image: `ipfs://${CID}` })),
      '1',
    );
    expect(inline?.kind).toBe('inline');
    // ERC-1155 {id} substitution.
    expect(metadataSource(`ipfs://${CID}/{id}.json`, '255')).toEqual({
      kind: 'url',
      url: `https://ipfs.filebase.io/ipfs/${CID}/${'0'.repeat(62)}ff.json`,
    });
  });

  it('applies sanitised metadata, placeholder on doubt', () => {
    const item = celoItem();
    const next = applyCeloMetadata(item, {
      name: 'Real Name',
      description: 'Desc',
      image: `ipfs://${CID}`,
      attributes: [{ trait_type: 'Level', value: 3 }],
    });
    expect(next.imageUrl).toBe(`https://ipfs.filebase.io/ipfs/${CID}`);
    expect(next.name).toBe('Real Name');
    expect(next.traits).toEqual([{ key: 'Level', value: '3' }]);
    expect(applyCeloMetadata(item, { image: 'http://x.example/a.png' })).toBe(item);
    expect(applyCeloMetadata(item, null)).toBe(item);
  });

  it('enriches only Celo no-image rows, fail-soft', async () => {
    const calls: string[] = [];
    const transport: FetchTransport = {
      request: async (url, init) => {
        calls.push(url);
        if (init?.method === 'POST') {
          return { result: abiString(`ipfs://${CID}/meta.json`) };
        }
        return { name: 'Fetched', image: `ipfs://${CID}` };
      },
    };
    const withImage = celoItem({
      id: 'celo:x:1',
      imageUrl: 'https://cdn.example/a.png',
    });
    const otherChain = celoItem({ id: 'aurora:x:1', chain: 'aurora' });
    const out = await enrichCeloNftMetadata(
      [celoItem(), withImage, otherChain],
      transport,
    );
    expect(out[0]?.imageUrl).toBe(`https://ipfs.filebase.io/ipfs/${CID}`);
    expect(out[0]?.name).toBe('Fetched');
    expect(out[1]).toBe(withImage);
    expect(out[2]).toBe(otherChain);
    expect(calls).toHaveLength(2);
    expect(calls[0]).toContain('celo-rpc.publicnode.com');
    expect(calls[1]).toContain('ipfs.filebase.io');

    const failing: FetchTransport = {
      request: async () => {
        throw new Error('down');
      },
    };
    const item = celoItem();
    expect(await enrichCeloNftMetadata([item], failing)).toEqual([item]);
  });
});
