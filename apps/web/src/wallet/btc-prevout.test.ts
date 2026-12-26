// B15: prevout verification — txid, vout value and address
// must match the previous transaction before signing.
// Wave 3: the raw previous transaction must hash to the
// claimed txid and carry the claimed output value/script,
// so a source echoing the JSON claim cannot pass alone.
import { describe, expect, it } from 'vitest';
import { sha256 } from '@noble/hashes/sha2.js';
import {
  p2wpkhScriptHex,
  parseRawPrevTx,
  verifyBtcPrevouts,
} from './btc-prevout';

const FROM = 'bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh';
const FROM_SCRIPT = p2wpkhScriptHex(FROM) as string;
const OTHER_SCRIPT = `0014${'11'.repeat(20)}`;

function outputHex(value: bigint, scriptHex: string): string {
  const valueLe = value
    .toString(16)
    .padStart(16, '0')
    .match(/../g)
    ?.reverse()
    .join('');
  const scriptLength = (scriptHex.length / 2).toString(16).padStart(2, '0');
  return `${valueLe}${scriptLength}${scriptHex}`;
}

// One-input, two-output legacy transaction paying FROM at
// vout 1 (50,000 sats) and a stranger at vout 0.
const RAW_TX_HEX =
  '01000000' + // version
  '01' + // one input
  '00'.repeat(32) + // prev txid
  '00000000' + // prev vout
  '00' + // empty scriptSig
  'ffffffff' + // sequence
  '02' + // two outputs
  outputHex(1000n, OTHER_SCRIPT) +
  outputHex(50000n, FROM_SCRIPT) +
  '00000000'; // locktime

function txidOf(rawHex: string): string {
  const bytes = Uint8Array.from(
    (rawHex.match(/../g) ?? []).map((pair) => Number.parseInt(pair, 16)),
  );
  return [...sha256(sha256(bytes))]
    .reverse()
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
}

const TXID = txidOf(RAW_TX_HEX);
const UTXO = { txid: TXID, vout: 1, valueBaseUnits: '50000' };
const PREV_TX = {
  txid: TXID,
  vout: [
    { value: 1000, scriptpubkey_address: 'bc1qother' },
    { value: 50000, scriptpubkey_address: FROM },
  ],
};

function fetchSource(
  body: unknown,
  rawHex: string = RAW_TX_HEX,
): typeof fetch {
  return (async (url: string) =>
    url.endsWith('/hex')
      ? new Response(rawHex, { status: 200 })
      : new Response(JSON.stringify(body), {
          status: 200,
          headers: { 'content-type': 'application/json' },
        })) as unknown as typeof fetch;
}

describe('p2wpkhScriptHex / parseRawPrevTx', () => {
  it('decodes the BIP-173 example address to its program', () => {
    expect(
      p2wpkhScriptHex('bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4'),
    ).toBe('0014751e76e8199196d454941c45d1b3a323f1433bd6');
    expect(p2wpkhScriptHex('bc1qinvalidchecksumxxxxxxxxxxxxxx')).toBeNull();
    expect(p2wpkhScriptHex('1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa')).toBeNull();
  });

  it('recomputes the txid and reads outputs from raw bytes', () => {
    const parsed = parseRawPrevTx(RAW_TX_HEX);
    expect(parsed?.txidHex).toBe(TXID);
    expect(parsed?.outputs[1]?.value).toBe(50000n);
    expect(parsed?.outputs[1]?.scriptHex).toBe(FROM_SCRIPT);
    expect(parseRawPrevTx(`${RAW_TX_HEX}00`)).toBeNull();
    expect(parseRawPrevTx('zzzz')).toBeNull();
  });
});

describe('verifyBtcPrevouts', () => {
  it('accepts a prevout whose value and address match', async () => {
    const result = await verifyBtcPrevouts([UTXO], FROM, {
      fetchFn: fetchSource(PREV_TX),
    });
    expect(result.status).toBe('ok');
  });

  it('refuses an inflated UTXO value', async () => {
    const result = await verifyBtcPrevouts(
      [{ ...UTXO, valueBaseUnits: '90000' }],
      FROM,
      { fetchFn: fetchSource(PREV_TX) },
    );
    expect(result.status).toBe('mismatch');
  });

  it('refuses a prevout paying a different address', async () => {
    const result = await verifyBtcPrevouts(
      [{ ...UTXO, vout: 0, valueBaseUnits: '1000' }],
      FROM,
      { fetchFn: fetchSource(PREV_TX) },
    );
    expect(result.status).toBe('mismatch');
  });

  it('wave 3: refuses when JSON echoes the claim but raw bytes differ', async () => {
    // Lying source: JSON matches the claim exactly, but the
    // raw transaction it serves pays 5,000 sats, not 50,000
    // (and therefore hashes to a different txid).
    const lyingRaw = RAW_TX_HEX.replace(
      outputHex(50000n, FROM_SCRIPT),
      outputHex(5000n, FROM_SCRIPT),
    );
    const result = await verifyBtcPrevouts([UTXO], FROM, {
      fetchFn: fetchSource(PREV_TX, lyingRaw),
    });
    expect(result.status).toBe('mismatch');
  });

  it('is unavailable, never ok, when no source answers', async () => {
    const down = (async () => {
      throw new Error('fetch failed');
    }) as unknown as typeof fetch;
    const result = await verifyBtcPrevouts([UTXO], FROM, {
      fetchFn: down,
    });
    expect(result.status).toBe('unavailable');
  });
});
