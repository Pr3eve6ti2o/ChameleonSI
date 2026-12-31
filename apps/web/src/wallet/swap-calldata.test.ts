// Lane B: swap calldata guard — selector shape, forbidden ERC-20
// selectors, and amount/recipient word binding.
import { describe, expect, it } from 'vitest';
import {
  decodeLifiBridgeData,
  isBoundSwapCalldata,
  swapCalldataWords,
} from './swap-calldata';

const word = (value: bigint | string): string =>
  typeof value === 'bigint'
    ? value.toString(16).padStart(64, '0')
    : value.replace(/^0x/, '').toLowerCase().padStart(64, '0');

const RECIPIENT = '0x742d35Cc6634C0532925a3b844Bc454e4438f44e';
const FROM_AMOUNT = '100000000000000000';
const TO_MIN = '166163059';
// A facet-shaped payload: selector + receiver word + amount word.
const GOOD = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}`;

describe('isBoundSwapCalldata', () => {
  it('A-T1: shape alone never accepts — no reviewed fact, no pass', () => {
    expect(isBoundSwapCalldata(`${GOOD}${word(BigInt(TO_MIN))}`)).toBe(false);
    expect(isBoundSwapCalldata(`${GOOD}${word(BigInt(TO_MIN))}`, {})).toBe(false);
  });

  it('N-WB1: fresh calldata carrying a higher minimum binds to the fresh minimum, not the reviewed one', () => {
    const reviewedMin = '166163059';
    const freshMin = '170000000';
    const data = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}${word(BigInt(freshMin))}`;
    // BR-23: the binding word must be at or above the reviewed
    // minimum (capped at the quote / twice the minimum), so a
    // fresh price improvement binds against the reviewed floor
    // too — it is not refused for carrying a better minimum.
    expect(
      isBoundSwapCalldata(data, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: reviewedMin,
        recipient: RECIPIENT,
      }),
    ).toBe(true);
    // The screen now passes the fresh minimum; the reviewed
    // minimum remains a floor checked before signing.
    expect(
      isBoundSwapCalldata(data, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: freshMin,
        recipient: RECIPIENT,
      }),
    ).toBe(true);
    expect(BigInt(freshMin) >= BigInt(reviewedMin)).toBe(true);
  });

  it('accepts a selector plus argument words bound to amount and recipient', () => {
    expect(
      isBoundSwapCalldata(`${GOOD}${word(BigInt(TO_MIN))}`, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(true);
    expect(swapCalldataWords(GOOD)).toHaveLength(2);
  });

  it('A031: refuses when only one of source/minimum words is present', () => {
    const minOnly = `0x736eac0b${word(RECIPIENT)}${word(BigInt(TO_MIN))}`;
    expect(
      isBoundSwapCalldata(minOnly, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
    const fromOnly = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}`;
    expect(
      isBoundSwapCalldata(fromOnly, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
    const both = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}${word(BigInt(TO_MIN))}`;
    expect(
      isBoundSwapCalldata(both, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(true);
  });

  it('A031: refuses setApprovalForAll / safeTransferFrom / Permit2 selectors, nested too', () => {
    for (const selector of ['a22cb465', '42842e0e', 'b88d4fde', '87517c45']) {
      const data = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}${selector}${word(RECIPIENT)}`;
      expect(
        isBoundSwapCalldata(data, {
          fromAmountBaseUnits: FROM_AMOUNT,
          recipient: RECIPIENT,
        }),
        selector,
      ).toBe(false);
    }
  });

  it('A031 wave 2: refuses burn / batch-transfer / multicall selectors, nested too', () => {
    for (const selector of [
      '42966c68',
      '79cc6790',
      '2eb2a2d6',
      'ac9650d8',
      '5ae401dc',
    ]) {
      const data = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}${selector}${word(RECIPIENT)}`;
      expect(
        isBoundSwapCalldata(data, {
          fromAmountBaseUnits: FROM_AMOUNT,
          recipient: RECIPIENT,
        }),
        selector,
      ).toBe(false);
    }
  });

  it('A031 wave 3: refuses allowance/authorisation/Permit2-grant selectors, nested too', () => {
    for (const selector of [
      'a457c2d7', // decreaseAllowance
      'e3ee160e', // transferWithAuthorization
      'ef55bec6', // receiveWithAuthorization
      '2b67b570', // Permit2 permit (single)
      '2a2d80d1', // Permit2 permit (batch)
      '30f28b7a', // Permit2 permitTransferFrom
      'edd9444b', // Permit2 permitTransferFrom (batch)
      '137c29fe', // Permit2 permitWitnessTransferFrom
    ]) {
      const data = `0x736eac0b${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}${selector}${word(RECIPIENT)}`;
      expect(
        isBoundSwapCalldata(data, {
          fromAmountBaseUnits: FROM_AMOUNT,
          recipient: RECIPIENT,
        }),
        selector,
      ).toBe(false);
    }
  });

  it('refuses empty and selector-only payloads', () => {
    expect(isBoundSwapCalldata('0x')).toBe(false);
    expect(isBoundSwapCalldata('0xdeadbeef')).toBe(false);
    expect(isBoundSwapCalldata('0xdeadbeef00')).toBe(false);
    expect(isBoundSwapCalldata('not-hex')).toBe(false);
    expect(isBoundSwapCalldata(undefined)).toBe(false);
  });

  it('refuses ERC-20 approve/transfer selectors aimed at the router', () => {
    for (const selector of ['095ea7b3', 'a9059cbb', '23b872dd', '39509351']) {
      const data = `0x${selector}${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}`;
      expect(
        isBoundSwapCalldata(data, {
          fromAmountBaseUnits: FROM_AMOUNT,
          recipient: RECIPIENT,
        }),
      ).toBe(false);
    }
  });

  it('refuses a payload built for a different amount', () => {
    expect(
      isBoundSwapCalldata(GOOD, {
        fromAmountBaseUnits: '200000000000000000',
        toAmountMinBaseUnits: '1',
        recipient: RECIPIENT,
      }),
    ).toBe(false);
  });

  it('refuses a payload paying a stranger', () => {
    expect(
      isBoundSwapCalldata(GOOD, {
        fromAmountBaseUnits: FROM_AMOUNT,
        recipient: '0x1111111111111111111111111111111111111111',
      }),
    ).toBe(false);
  });

  it('A031: a Solana-shaped recipient must appear as raw bytes', () => {
    // 32 x '1' is the all-zero public key; its 32 raw bytes
    // are one zero word.
    const withRecipient = `${GOOD}${word(0n)}`;
    expect(
      isBoundSwapCalldata(withRecipient, {
        fromAmountBaseUnits: FROM_AMOUNT,
        recipient: '11111111111111111111111111111111',
      }),
    ).toBe(true);
    expect(
      isBoundSwapCalldata(GOOD, {
        fromAmountBaseUnits: FROM_AMOUNT,
        recipient: '11111111111111111111111111111111',
      }),
    ).toBe(false);
  });

  it('H2: refuses a nested ERC-20 drain hiding behind decoy words', () => {
    // Reviewed recipient + amount present as decoys, then a nested
    // transferFrom(stranger) in a callData-style tail — word-aligned
    // and byte-shifted variants both refuse.
    const nested =
      '23b872dd' + word(RECIPIENT) + word('1111111111111111111111111111111111111111') + word(BigInt(FROM_AMOUNT));
    expect(
      isBoundSwapCalldata(GOOD + nested, {
        fromAmountBaseUnits: FROM_AMOUNT,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
    expect(
      isBoundSwapCalldata(GOOD + 'ab' + nested, {
        fromAmountBaseUnits: FROM_AMOUNT,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
    for (const selector of ['095ea7b3', 'a9059cbb', '39509351', 'd505accf']) {
      expect(
        isBoundSwapCalldata(GOOD + selector + word(RECIPIENT), {
          fromAmountBaseUnits: FROM_AMOUNT,
          recipient: RECIPIENT,
        }),
        selector,
      ).toBe(false);
    }
  });

  it('H2: amount/recipient only in the dynamic tail do not count', () => {
    const filler = word(0n).repeat(64);
    const tailDecoy = `0x736eac0b${filler}${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}`;
    expect(
      isBoundSwapCalldata(tailDecoy, {
        fromAmountBaseUnits: FROM_AMOUNT,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
  });

  it('H2: one word cannot satisfy both amount and recipient', () => {
    const recipientAsAmount = BigInt(RECIPIENT).toString();
    const data = `0x736eac0b${word(RECIPIENT)}`;
    expect(
      isBoundSwapCalldata(data, {
        fromAmountBaseUnits: recipientAsAmount,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
  });
});

describe('BR-23 minimum binding', () => {
  it('refuses a known-method payload whose decoded minimum is zero with a decoy minimum later', () => {
    // LI.FI selector layout: receiver word 3, minAmount word 4.
    const words = [
      word(1n), word(192n), word(224n), word(RECIPIENT),
      word(0n), // enforced minimum: zero
      word(BigInt(FROM_AMOUNT)),
      word(BigInt(TO_MIN)), // decoy
    ];
    expect(
      isBoundSwapCalldata(`0x736eac0b${words.join('')}`, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
  });

  it('refuses a known-method payload paying a different receiver with a decoy recipient word', () => {
    const words = [
      word(1n), word(192n), word(224n),
      word('0x1111111111111111111111111111111111111111'),
      word(BigInt(TO_MIN)),
      word(BigInt(FROM_AMOUNT)),
      word(RECIPIENT), // decoy
    ];
    expect(
      isBoundSwapCalldata(`0x736eac0b${words.join('')}`, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
  });

  it('accepts a known-method payload whose decoded minimum improved', () => {
    const improved = (BigInt(TO_MIN) + 1000n).toString();
    const words = [
      word(1n), word(192n), word(224n), word(RECIPIENT),
      word(BigInt(improved)),
      word(BigInt(FROM_AMOUNT)),
    ];
    expect(
      isBoundSwapCalldata(`0x736eac0b${words.join('')}`, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(true);
  });

  it('refuses an unknown-selector payload whose only minimum word is a trailing decoy', () => {
    const filler = Array.from({ length: 20 }, () => word(7n)).join('');
    const data = `0x12345678${word(RECIPIENT)}${word(BigInt(FROM_AMOUNT))}${filler}${word(BigInt(TO_MIN))}`;
    expect(
      isBoundSwapCalldata(data, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: TO_MIN,
        recipient: RECIPIENT,
      }),
    ).toBe(false);
  });
});

describe('captured provider payloads (2026-12-24, live APIs, test address)', () => {
  it('accepts a captured LI.FI ETH->USDC quote payload', () => {
    // li.quest/v1/quote, 0.1 ETH -> USDC, recipient = RECIPIENT;
    // toAmountMin 156318131 at capture. Selector 0x736eac0b.
    const data = '0x736eac0bc97bd093eff788f7968cdbba37f3fcc83df8b8742c8eabf2fe14aa21e627798800000000000000000000000000000000000000000000000000000000000000c000000000000000000000000000000000000000000000000000000000000000e0000000000000000000000000742d35cc6634c0532925a3b844bc454e4438f44e00000000000000000000000000000000000000000000000000000000095139b300000000000000000000000000000000000000000000000000000000000001200000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000230780000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000002000000000000000000000000000000000000000000000000000000000000004000000000000000000000000000000000000000000000000000000000000001e0000000000000000000000000de2b920506ee931a6a2abdf566526220214fbbae000000000000000000000000de2b920506ee931a6a2abdf566526220214fbbae00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000016345785d8a000000000000000000000000000000000000000000000000000000000000000000e0000000000000000000000000000000000000000000000000000000000000000100000000000000000000000000000000000000000000000000000000000000840e8ae67f00000000000000000000000000000000000000000000000000000000000000200000000000000000000000000000000000000000000000000000000000000001000000000000000000000000c06ebbefd94032b85424d51906e2a335efae264b0000000000000000000000000000000000000000000000000000e35fa931a00000000000000000000000000000000000000000000000000000000000000000000000000000000000a929c559e5e6537359680f39cb4e3708e1a14dd1000000000000000000000000a929c559e5e6537359680f39cb4e3708e1a14dd10000000000000000000000000000000000000000000000000000000000000000000000000000000000000000a0b86991c6218b36c1d19d4a2e9eb0ce3606eb4800000000000000000000000000000000000000000000000001626218b458600000000000000000000000000000000000000000000000000000000000000000e0000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000ad3f0bde25c8c0939e398d2c31b0757d009222de99c6e461d3de15000000000000000001626218b4586000000000000000000000000000095139b404939e398d2c31b0757d009222de99c6e461d3de151231deb6f5749ef6ce6943a275a1d3e7486f4eaeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeea0b86991c6218b36c1d19d4a2e9eb0ce3606eb480604fc1710f75f88ba00110204f7fc09042d16bd130103fd011400050205f7fc01ff00000000000000000000000000000000000000';
    expect(
      isBoundSwapCalldata(data, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountMinBaseUnits: '156318131',
        recipient: RECIPIENT,
      }),
    ).toBe(true);
  });

  it('accepts a captured Velora ETH->USDC build payload', () => {
    // api.velora.xyz prices + transactions/1, 0.1 ETH -> USDC,
    // receiver = RECIPIENT; destAmount 158177699 at capture.
    // Selector 0x876a02f6 (AugustusSwapper).
    const data = '0x876a02f6000000000000000000000000000000000000000000000000000000000000006045a6e007c874ffc6321d6fb90eac272dd6864bfa10000000000000000000000100000000000000000000000000000000000000000000000000000000000001e0000000000000000000000000eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee000000000000000000000000a0b86991c6218b36c1d19d4a2e9eb0ce3606eb48000000000000000000000000000000000000000000000000016345785d8a0000000000000000000000000000000000000000000000000000000000000961883a00000000000000000000000000000000000000000000000000000000096d99a30cd49d10e1c64627acb22a4e9f00e9bc00000000000000000000000001976d34000000000000000000000000742d35cc6634c0532925a3b844bc454e4438f44e00000000000000000000000000000000000000000000000000000000000001000000000000000000000000000000000000000000000000000000000000000060000000000000000000000000a0b86991c6218b36c1d19d4a2e9eb0ce3606eb48000000000000000000000000c02aaa39b223fe8d0a0e5c4f27ead9083c756cc200000000000000000000000000000000000000000000000000000000000001f40000000000000000000000000000000000000000000000000000000000000000';
    expect(
      isBoundSwapCalldata(data, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountBaseUnits: '158177699',
        recipient: RECIPIENT,
        // A-T2: src token is the native sentinel, dest is USDC.
        fromToken: '0xEeeeeEeeeEeEeeEeEeEeeEEEeeeeEeeeeeeeEEeE',
        toToken: '0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48',
      }),
    ).toBe(true);
    // A substituted destination token field is refused even
    // though the reviewed USDC word still appears later in the
    // payload (word 12) as a decoy.
    const stranger = data.replace(
      '000000000000000000000000a0b86991c6218b36c1d19d4a2e9eb0ce3606eb48',
      '0000000000000000000000001111111111111111111111111111111111111111',
    );
    expect(
      isBoundSwapCalldata(stranger, {
        fromAmountBaseUnits: FROM_AMOUNT,
        toAmountBaseUnits: '158177699',
        recipient: RECIPIENT,
        fromToken: '0xEeeeeEeeeEeEeeEeEeEeeEEEeeeeEeeeeeeeEEeE',
        toToken: '0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48',
      }),
    ).toBe(false);
  });
});

describe('N-WB2 BridgeData cross-chain binding', () => {
  // BridgeData tuple at offset 0x40 (SwapData array follows):
  // txId, bridge/integrator string offsets, referrer,
  // sendingAssetId (native zero), receiver, minAmount,
  // destinationChainId 137, hasSourceSwaps, hasDestinationCall,
  // then the two strings and a fromAmount word (SwapData).
  const stringWord = (text: string): string =>
    word(BigInt(text.length)) +
    [...text]
      .map((char) => char.charCodeAt(0).toString(16).padStart(2, '0'))
      .join('')
      .padEnd(64, '0');
  const bridgePayload = (overrides: {
    receiver?: string;
    minAmount?: bigint;
    destinationChainId?: bigint;
  } = {}): string =>
    '0x12345678' +
    [
      word(64n),
      word(64n + 320n + 128n),
      word(1n),
      word(320n),
      word(384n),
      word('0x0000000000000000000000000000000000000000'),
      word('0x0000000000000000000000000000000000000000'),
      word(overrides.receiver ?? RECIPIENT),
      word(overrides.minAmount ?? 99000000000000000n),
      word(overrides.destinationChainId ?? 137n),
      word(0n),
      word(0n),
    ].join('') +
    stringWord('across') +
    stringWord('chameleonkit') +
    word(BigInt(FROM_AMOUNT));
  const expectation = {
    fromAmountBaseUnits: FROM_AMOUNT,
    toAmountMinBaseUnits: TO_MIN,
    toAmountBaseUnits: '167627101',
    recipient: RECIPIENT,
    fromToken: '0x0000000000000000000000000000000000000000',
    sourceChainId: 1,
    destinationChainId: 137,
  };

  it('decodes the tuple fields', () => {
    const decoded = decodeLifiBridgeData(bridgePayload());
    expect(decoded?.receiver).toBe(RECIPIENT.toLowerCase());
    expect(decoded?.destinationChainId).toBe(137);
    expect(decoded?.minAmountBaseUnits).toBe('99000000000000000');
  });

  it('accepts a cross-chain payload with no destination-minimum word', () => {
    expect(isBoundSwapCalldata(bridgePayload(), expectation)).toBe(true);
  });

  it('refuses a tuple naming another receiver, chain, or a dust minimum', () => {
    expect(
      isBoundSwapCalldata(
        bridgePayload({
          receiver: '0x1111111111111111111111111111111111111111',
        }),
        expectation,
      ),
    ).toBe(false);
    expect(
      isBoundSwapCalldata(
        bridgePayload({ destinationChainId: 8453n }),
        expectation,
      ),
    ).toBe(false);
    expect(
      isBoundSwapCalldata(
        bridgePayload({ minAmount: 1n }),
        expectation,
      ),
    ).toBe(false);
  });

  it('same-chain calls keep the destination-minimum binding', () => {
    expect(
      isBoundSwapCalldata(bridgePayload(), {
        ...expectation,
        destinationChainId: 1,
      }),
    ).toBe(false);
  });
});
