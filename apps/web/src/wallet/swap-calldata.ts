// Swap calldata guard — Lane B, 2026-12-24.
//
// Router pinning (P2/P2.5) proves WHERE a swap transaction calls,
// not WHAT it asks that contract to do. Before this guard the
// calldata was provider-trusted whole: an empty `0x` payload (a
// plain native transfer to the router), a bare 4-byte selector, or
// an ERC-20 approve/transfer selector aimed at the router all
// passed the quote parsers and the execution normaliser.
//
// This guard checks the parts of ABI calldata that are common to
// every legitimate LI.FI facet and Velora Augustus method without
// pretending to decode facet internals:
//   - a 4-byte selector plus at least one 32-byte argument word;
//   - never an ERC-20 approve/transfer/transferFrom/
//     increaseAllowance/permit selector — at the top level OR
//     nested anywhere in the payload (H2 fix, 2026-12-24
//     reverify: LI.FI SwapData carries a nested callTo/callData,
//     and a nested approve/transfer is how a decoy payload would
//     drain; a legitimate nested DEX call is none of those, and
//     approvals are built separately, exact-amount, in
//     swap-execution.ts). The scan is a raw substring search, so
//     a coincidental 4-byte sequence inside an address/amount
//     word also refuses — fail-closed, probability negligible;
//   - the reviewed source amount or the reviewed minimum-out
//     appears as an argument word in the head region (first
//     HEAD_WORDS words; BridgeData/Augustus parameters live
//     there, dynamic tails do not count), so a payload built for
//     a different amount — or carrying the amount only as a
//     trailing decoy — is refused;
//   - when the recipient is an EVM address, it likewise appears
//     as a head argument word, in a different word than the
//     amount. Cross-chain routes to a non-EVM recipient cannot
//     carry it as an EVM word and skip only this one check.
// BR-23: for the two router methods captured from the live
// providers, the guard now decodes the actual fields — the
// receiver/beneficiary word and the minimum-received word sit at
// fixed ABI positions for a given selector, and both must match
// the review (minimum at or above the reviewed minimum). A decoy
// minimum elsewhere in the payload no longer binds those calls.
// For other facet selectors the check stays a presence check,
// tightened so the binding received word must sit in the first
// RECEIVED_HEAD_WORDS words and carry a value between the
// reviewed minimum and the quoted amount — a trailing decoy, or
// a word far above the quote, does not count.
// Honest limit (H2): for unknown selectors this still does not
// prove the amount/recipient words are the fields the facet
// will act on, and nested callTo targets with non-ERC-20
// selectors remain provider-trusted. Facet semantics (which
// pool, which bridge, fee splits) stay provider-trusted and
// disclosed; the guard refuses payloads that cannot be the
// reviewed swap, it does not certify the ones it passes.

/** True when calldata carries a forbidden selector at any offset. */
export function hasForbiddenSwapSelector(data: string): boolean {
  if (!isHexData(data)) return true;
  const body = data.slice(2).toLowerCase();
  for (const selector of FORBIDDEN_SELECTORS) {
    if (body.includes(selector)) return true;
  }
  return false;
}

/** ERC-20 / permit selectors a swap-router call must never carry. */
const FORBIDDEN_SELECTORS: ReadonlySet<string> = new Set([
  '095ea7b3', // approve(address,uint256)
  'a9059cbb', // transfer(address,uint256)
  '23b872dd', // transferFrom(address,address,uint256)
  '39509351', // increaseAllowance(address,uint256)
  'd505accf', // permit(address,address,uint256,uint256,uint8,bytes32,bytes32)
  '261a9f42', // permit(address,address,uint256,uint256,bytes) (DAI-style variants share the name; selector differs per token, this is the common one)
  // A031 (2026-12-26): approval-for-all and NFT transfer
  // selectors are the same drain shape as ERC-20 transferFrom
  // for collectibles, and Permit2 approve grants a standing
  // allowance through a different contract — none of them is
  // a swap facet call, at any nesting level.
  'a22cb465', // setApprovalForAll(address,bool)
  '42842e0e', // safeTransferFrom(address,address,uint256)
  'b88d4fde', // safeTransferFrom(address,address,uint256,bytes)
  '87517c45', // Permit2 approve(address,address,uint160,uint48)
  // A031 wave 2: burn and batch/multicall shapes are the
  // same drain class — a swap facet never burns the source
  // token, batch-transfers collectibles, or multicalls into
  // nested calls this guard cannot see.
  '42966c68', // burn(uint256)
  '79cc6790', // burnFrom(address,uint256)
  '2eb2a2d6', // safeBatchTransferFrom(address,address,uint256[],uint256[],bytes)
  'ac9650d8', // multicall(bytes[])
  '5ae401dc', // multicall(uint256,bytes[])
  // A031 wave 3: allowance-shaping and signed-authorisation
  // selectors are the same drain class — decreaseAllowance
  // re-shapes a standing allowance, EIP-3009 authorisations
  // move tokens on a signature, and Permit2 permit /
  // permitTransferFrom grants move tokens through Permit2.
  // None is a swap facet call, at any nesting level.
  // (Selectors computed with viem toFunctionSelector.)
  'a457c2d7', // decreaseAllowance(address,uint256)
  'e3ee160e', // transferWithAuthorization(address,address,uint256,uint256,uint256,bytes32,uint8,bytes32,bytes32)
  'ef55bec6', // receiveWithAuthorization(address,address,uint256,uint256,uint256,bytes32,uint8,bytes32,bytes32)
  '2b67b570', // Permit2 permit(address,((address,uint160,uint48,uint48),address,uint256),bytes)
  '2a2d80d1', // Permit2 permit(address,((address,uint160,uint48,uint48)[],address,uint256),bytes)
  '30f28b7a', // Permit2 permitTransferFrom(((address,uint256),uint256,uint256),(address,uint256),address,bytes)
  'edd9444b', // Permit2 permitTransferFrom(((address,uint256)[],uint256,uint256),(address,uint256)[],address,bytes)
  '137c29fe', // Permit2 permitWitnessTransferFrom(((address,uint256),uint256,uint256),(address,uint256),address,bytes32,string,bytes)
]);

export interface SwapCalldataExpectation {
  /** Reviewed source amount, base units (decimal string). */
  fromAmountBaseUnits?: string;
  /** Reviewed minimum received, base units (decimal string). */
  toAmountMinBaseUnits?: string;
  /** Quoted amount received, base units — some bridge facets carry this instead of the minimum. */
  toAmountBaseUnits?: string;
  /** Reviewed recipient; checked only when it is an EVM address. */
  recipient?: string;
  /** A-T2: reviewed source token contract (native sentinel allowed). */
  fromToken?: string;
  /** A-T2: reviewed destination token contract (native sentinel allowed). */
  toToken?: string;
  /**
   * N-WB2: reviewed source/destination EVM chain ids. When both
   * are named and differ, a LI.FI BridgeData tuple in the payload
   * is decoded field by field (sending asset, receiver, minimum
   * bridged amount, destination chain) — cross-chain facets carry
   * that source-side minimum, not a destination-token minimum, so
   * requiring a destination-minimum word made those routes
   * display-only. Same-chain calls keep the destination-minimum
   * binding exactly as before.
   */
  sourceChainId?: number;
  destinationChainId?: number;
}

function isHexData(value: unknown): value is string {
  return (
    typeof value === 'string' &&
    value.length <= 200_002 &&
    /^0x([0-9a-fA-F]{2})*$/.test(value)
  );
}

/** 32-byte argument words of ABI calldata, lowercase hex, selector excluded. */
export function swapCalldataWords(data: string): string[] {
  if (!isHexData(data)) return [];
  const body = data.slice(2).toLowerCase();
  const words: string[] = [];
  for (let offset = 8; offset + 64 <= body.length; offset += 64) {
    words.push(body.slice(offset, offset + 64));
  }
  return words;
}

function amountWord(amountBaseUnits: string): string | null {
  if (!/^\d+$/.test(amountBaseUnits) || amountBaseUnits.length > 78) {
    return null;
  }
  try {
    const value = BigInt(amountBaseUnits);
    if (value <= 0n || value >= 2n ** 256n) return null;
    return value.toString(16).padStart(64, '0');
  } catch {
    return null;
  }
}

/**
 * Argument words searched for the reviewed amount/recipient.
 * LI.FI BridgeData (receiver, minAmount) and Augustus method
 * parameters sit in the first ~16 words; 64 leaves generous room
 * for SwapData arrays while excluding dynamic tails, where a
 * decoy word would hide.
 */
export const SWAP_CALLDATA_HEAD_WORDS = 64;

/** Head window in which a received-amount word may bind (BR-23). */
export const SWAP_CALLDATA_RECEIVED_HEAD_WORDS = 16;

/**
 * Router methods whose receiver and minimum-received fields are
 * decoded at fixed word positions (BR-23). Positions are from
 * payloads captured from the live providers (see the
 * captured-payload tests): LI.FI selector 0x736eac0b carries the
 * receiver at word 3 and minAmount at word 4; Velora
 * AugustusSwapper selector 0x876a02f6 carries minDestAmount at
 * word 6 and the beneficiary at word 9. A selector fixes the
 * ABI, so these positions do not move between routes.
 */
const KNOWN_METHOD_FIELDS: Readonly<
  Record<
    string,
    {
      recipientWord: number;
      minReceivedWord: number;
      fromTokenWord?: number;
      toTokenWord?: number;
      fromAmountWord?: number;
    }
  >
> = {
  '736eac0b': { recipientWord: 3, minReceivedWord: 4 },
  // Captured Augustus payload: word 3 srcToken, word 4
  // destToken, word 5 fromAmount, word 6 minDestAmount,
  // word 9 beneficiary (A-T2 field decode).
  '876a02f6': {
    recipientWord: 9,
    minReceivedWord: 6,
    fromTokenWord: 3,
    toTokenWord: 4,
    fromAmountWord: 5,
  },
};

/**
 * N-WB2: decode a LI.FI BridgeData tuple at its ABI position.
 * Facet calls take BridgeData as the first argument — a dynamic
 * tuple (it carries two strings), so word 0 is the offset to it
 * (0x20 for a sole argument, 0x40 when a SwapData array follows).
 * Tuple head: transactionId, bridge offset, integrator offset,
 * referrer, sendingAssetId, receiver, minAmount,
 * destinationChainId, hasSourceSwaps, hasDestinationCall.
 * Returns the bound fields only when the whole shape validates:
 * string offsets land inside the payload on printable strings,
 * address fields are clean ABI words, the booleans are 0/1.
 * Anything else is null — the caller keeps the presence checks.
 */
export function decodeLifiBridgeData(data: string): {
  sendingAssetId: string;
  receiver: string;
  minAmountBaseUnits: string;
  destinationChainId: number;
  minAmountWordIndex: number;
  receiverWordIndex: number;
} | null {
  if (!isHexData(data)) return null;
  const words = swapCalldataWords(data);
  const offsetWord = words[0];
  if (offsetWord === undefined) return null;
  const offset = Number(BigInt(`0x${offsetWord}`));
  if (offset !== 32 && offset !== 64) return null;
  const base = offset / 32;
  const tuple = words.slice(base, base + 10);
  if (tuple.length < 10) return null;
  const cleanAddress = (word: string): string | null =>
    word.startsWith('000000000000000000000000')
      ? `0x${word.slice(24)}`
      : null;
  const referrer = cleanAddress(tuple[3] as string);
  const sendingAssetId = cleanAddress(tuple[4] as string);
  const receiver = cleanAddress(tuple[5] as string);
  if (referrer === null || sendingAssetId === null || receiver === null) {
    return null;
  }
  const boolWord = (word: string): boolean =>
    word === '0'.repeat(64) || word === `${'0'.repeat(63)}1`;
  if (!boolWord(tuple[8] as string) || !boolWord(tuple[9] as string)) {
    return null;
  }
  // Bridge/integrator strings: offsets relative to the tuple
  // start, each landing on a length word + printable bytes.
  const body = data.slice(2).toLowerCase();
  const argsStart = 8; // selector hex chars
  for (const index of [1, 2]) {
    const rel = Number(BigInt(`0x${tuple[index] as string}`));
    if (!Number.isSafeInteger(rel) || rel % 32 !== 0 || rel < 320) {
      return null;
    }
    const at = argsStart + (base * 32 + rel) * 2;
    const lengthHex = body.slice(at, at + 64);
    if (lengthHex.length < 64) return null;
    const length = Number(BigInt(`0x${lengthHex}`));
    if (!Number.isSafeInteger(length) || length === 0 || length > 64) {
      return null;
    }
    const textHex = body.slice(at + 64, at + 64 + length * 2);
    if (textHex.length < length * 2) return null;
    for (let i = 0; i < textHex.length; i += 2) {
      const byte = Number.parseInt(textHex.slice(i, i + 2), 16);
      if (byte < 0x20 || byte > 0x7e) return null;
    }
  }
  const destinationChainId = Number(BigInt(`0x${tuple[7] as string}`));
  if (!Number.isSafeInteger(destinationChainId) || destinationChainId <= 0) {
    return null;
  }
  return {
    sendingAssetId,
    receiver,
    minAmountBaseUnits: BigInt(`0x${tuple[6] as string}`).toString(),
    destinationChainId,
    minAmountWordIndex: base + 6,
    receiverWordIndex: base + 5,
  };
}

/**
 * True when `data` is shaped like a real swap-router call, carries
 * no forbidden ERC-20 selector at any nesting level, and — where
 * expectations are given — carries the reviewed amount and
 * recipient as distinct head argument words. Presence check, not
 * a decode (see module note). Fail-closed: anything unparseable
 * is false.
 */
export function isBoundSwapCalldata(
  data: unknown,
  expected: SwapCalldataExpectation = {},
): boolean {
  // A-T1: shape alone never accepts. At least one reviewed
  // fact (amount, minimum, recipient or token) must be named
  // and bound below; a caller with nothing reviewed gets a
  // refusal, not a pass.
  if (
    expected.fromAmountBaseUnits === undefined &&
    expected.toAmountMinBaseUnits === undefined &&
    expected.toAmountBaseUnits === undefined &&
    expected.recipient === undefined &&
    expected.fromToken === undefined &&
    expected.toToken === undefined
  ) {
    return false;
  }
  if (!isHexData(data)) return false;
  const body = data.slice(2).toLowerCase();
  // Selector + at least one full argument word. Empty and
  // selector-only payloads are transfers/no-ops, never swaps.
  if (body.length < 8 + 64) return false;
  // Forbidden selector at the top level or nested in a
  // callData tail (any byte offset: nested calldata inside a
  // bytes argument is not word-aligned to the outer payload).
  for (const selector of FORBIDDEN_SELECTORS) {
    if (body.includes(selector)) return false;
  }
  const head = swapCalldataWords(data).slice(0, SWAP_CALLDATA_HEAD_WORDS);
  // A031 (2026-12-26): when the review names both the source
  // amount and a minimum/quoted received amount, BOTH must
  // appear, in distinct head words. Either-one presence let a
  // payload carrying only a decoy minimum (built for a
  // different source amount) or only the source amount (with
  // no minimum the facet enforces) pass. Captured LI.FI and
  // Velora payloads carry both words (see the captured-payload
  // tests), so requiring both refuses only payloads that
  // cannot be the reviewed swap.
  const fromWord =
    expected.fromAmountBaseUnits === undefined
      ? null
      : amountWord(expected.fromAmountBaseUnits);
  if (expected.fromAmountBaseUnits !== undefined && fromWord === null) {
    return false;
  }
  const parseAmount = (amount: string | undefined): bigint | null => {
    if (amount === undefined || amountWord(amount) === null) return null;
    return BigInt(amount);
  };
  const minReceived = parseAmount(expected.toAmountMinBaseUnits);
  const quotedReceived = parseAmount(expected.toAmountBaseUnits);
  if (
    (expected.toAmountMinBaseUnits !== undefined && minReceived === null) ||
    (expected.toAmountBaseUnits !== undefined && quotedReceived === null)
  ) {
    return false;
  }
  const usedIndexes = new Set<number>();
  if (fromWord !== null) {
    const index = head.findIndex((word) => word === fromWord);
    if (index === -1) return false;
    usedIndexes.add(index);
  }
  let bridgeReceiverIndex = -1;
  if (minReceived !== null || quotedReceived !== null) {
    // BR-23: the binding word must carry a value at or above the
    // reviewed minimum (a fresh quote may legitimately improve)
    // and no higher than the quoted amount when one is named, so
    // the source amount or another large word cannot stand in
    // for the minimum. With no quote named, twice the minimum
    // caps it — beyond that the payload is not the reviewed swap
    // and the user re-quotes.
    // With only the quoted amount named, the enforced minimum
    // sits below it by the slippage tolerance; allow a tenth.
    const floor =
      minReceived ??
      ((quotedReceived as bigint) - (quotedReceived as bigint) / 10n);
    const cap =
      quotedReceived !== null && quotedReceived >= floor
        ? quotedReceived
        : floor * 2n;
    const knownFields = KNOWN_METHOD_FIELDS[body.slice(0, 8)];
    // Fixed-field decode only when the payload is long enough to
    // carry both fields at their ABI positions; a shorter payload
    // with the same selector cannot be that call shape, so it
    // falls back to the presence check below.
    const known =
      knownFields !== undefined &&
      head.length >
        Math.max(knownFields.recipientWord, knownFields.minReceivedWord)
        ? knownFields
        : undefined;
    // N-WB2: a cross-chain LI.FI facet enforces the BridgeData
    // minAmount (source-side units), not a destination minimum.
    // When the tuple decodes and every field matches the review
    // — receiver, destination chain, and a minimum that is a
    // sane fraction of the reviewed source amount when the
    // bridged asset is the source asset — that decoded minimum
    // is the binding, and no destination-minimum word is
    // required. A tuple that does not match falls through to
    // the destination-minimum checks below, never around them.
    const bridge =
      known === undefined &&
      expected.sourceChainId !== undefined &&
      expected.destinationChainId !== undefined &&
      expected.sourceChainId !== expected.destinationChainId
        ? decodeLifiBridgeData(data)
        : null;
    const bridgeBound =
      bridge !== null &&
      bridge.destinationChainId === expected.destinationChainId &&
      (expected.recipient === undefined ||
        !/^0x[0-9a-fA-F]{40}$/.test(expected.recipient) ||
        bridge.receiver === expected.recipient.toLowerCase()) &&
      BigInt(bridge.minAmountBaseUnits) > 0n &&
      (expected.fromAmountBaseUnits === undefined ||
        expected.fromToken === undefined ||
        !/^0x[0-9a-fA-F]{40}$/.test(expected.fromToken) ||
        (bridge.sendingAssetId !== expected.fromToken.toLowerCase() &&
          bridge.sendingAssetId !==
            '0x0000000000000000000000000000000000000000') ||
        (BigInt(bridge.minAmountBaseUnits) <=
          BigInt(expected.fromAmountBaseUnits) &&
          BigInt(bridge.minAmountBaseUnits) * 2n >=
            BigInt(expected.fromAmountBaseUnits)));
    if (bridgeBound && bridge !== null) {
      usedIndexes.add(bridge.minAmountWordIndex);
      usedIndexes.add(bridge.receiverWordIndex);
      bridgeReceiverIndex = bridge.receiverWordIndex;
    } else if (known !== undefined) {
      const field = head[known.minReceivedWord];
      if (field === undefined) return false;
      const value = BigInt(`0x${field}`);
      if (value < floor || value > cap) return false;
      usedIndexes.add(known.minReceivedWord);
    } else {
      const index = head
        .slice(0, SWAP_CALLDATA_RECEIVED_HEAD_WORDS)
        .findIndex((word, i) => {
          if (usedIndexes.has(i)) return false;
          const value = BigInt(`0x${word}`);
          return value >= floor && value <= cap;
        });
      if (index === -1) return false;
      usedIndexes.add(index);
    }
  }
  const recipient = expected.recipient;
  if (
    recipient !== undefined &&
    /^0x[0-9a-fA-F]{40}$/.test(recipient)
  ) {
    const recipientWord = recipient
      .slice(2)
      .toLowerCase()
      .padStart(64, '0');
    // A different word than the amount: one word cannot be both
    // the reviewed amount and the reviewed recipient.
    const knownFields = KNOWN_METHOD_FIELDS[body.slice(0, 8)];
    const known =
      knownFields !== undefined &&
      head.length >
        Math.max(knownFields.recipientWord, knownFields.minReceivedWord)
        ? knownFields
        : undefined;
    if (known !== undefined) {
      // BR-23: the decoded receiver/beneficiary field itself
      // must be the reviewed recipient, not a decoy word.
      if (head[known.recipientWord] !== recipientWord) return false;
      usedIndexes.add(known.recipientWord);
    } else if (
      bridgeReceiverIndex >= 0 &&
      head[bridgeReceiverIndex] === recipientWord
    ) {
      // N-WB2: the decoded BridgeData receiver field is the
      // recipient binding; it is already a used word.
    } else {
      const recipientIndex = head.findIndex(
        (word, index) => word === recipientWord && !usedIndexes.has(index),
      );
      if (recipientIndex === -1) return false;
      usedIndexes.add(recipientIndex);
    }
  } else if (recipient !== undefined) {
    // A031 (2026-12-26): a Solana-shaped recipient (base58,
    // 32 decoded bytes) is carried by bridge calldata as the
    // raw public key — require those bytes in the payload
    // instead of skipping the recipient check entirely.
    // Other non-EVM forms (BTC/TON) have no single raw-byte
    // encoding in EVM calldata and still skip only this check.
    const recipientBytes = decodeBase58(recipient);
    if (recipientBytes !== null && recipientBytes.length === 32) {
      const recipientHex = [...recipientBytes]
        .map((byte) => byte.toString(16).padStart(2, '0'))
        .join('');
      if (!body.includes(recipientHex)) return false;
    }
  }
  // A-T2: bind the reviewed tokens. For a known method the
  // src/dest token fields themselves must match (and the
  // source-amount field must be the reviewed amount, not a
  // decoy word); for other selectors both token words must
  // appear in the head region.
  const tokenWord = (token: string | undefined): string | null =>
    token !== undefined && /^0x[0-9a-fA-F]{40}$/.test(token)
      ? token.slice(2).toLowerCase().padStart(64, '0')
      : null;
  const knownFields = KNOWN_METHOD_FIELDS[body.slice(0, 8)];
  const known =
    knownFields !== undefined &&
    head.length >
      Math.max(knownFields.recipientWord, knownFields.minReceivedWord)
      ? knownFields
      : undefined;
  for (const [token, wordIndex] of [
    [expected.fromToken, known?.fromTokenWord],
    [expected.toToken, known?.toTokenWord],
  ] as const) {
    if (token === undefined) continue;
    // The zero-address native placeholder carries no identity
    // as a calldata word (any zero word would match); the
    // BridgeData sendingAssetId check above is its binding.
    if (token.toLowerCase() === '0x0000000000000000000000000000000000000000') {
      continue;
    }
    const word = tokenWord(token);
    if (word === null) return false;
    if (wordIndex !== undefined) {
      if (head[wordIndex] !== word) return false;
      usedIndexes.add(wordIndex);
    } else {
      // A-T1: the token word must be its own argument word,
      // not the amount/minimum/recipient word doing double
      // duty, and the two token words must be distinct words
      // unless the reviewed tokens are the same contract.
      const index = head.findIndex(
        (candidate, i) => candidate === word && !usedIndexes.has(i),
      );
      if (index === -1) {
        const sameToken =
          expected.fromToken !== undefined &&
          expected.toToken !== undefined &&
          expected.fromToken.toLowerCase() ===
            expected.toToken.toLowerCase();
        if (!sameToken) return false;
      } else {
        usedIndexes.add(index);
      }
    }
  }
  if (
    known?.fromAmountWord !== undefined &&
    fromWord !== null &&
    head[known.fromAmountWord] !== fromWord
  ) {
    return false;
  }
  return true;
}

const BASE58_ALPHABET =
  '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';

/** Base58 decode, or null on a non-alphabet character. */
function decodeBase58(text: string): Uint8Array | null {
  if (text.length === 0 || text.length > 64) return null;
  const bytes: number[] = [0];
  for (const char of text) {
    const digit = BASE58_ALPHABET.indexOf(char);
    if (digit === -1) return null;
    let carry = digit;
    for (let i = 0; i < bytes.length; i += 1) {
      carry += 58 * (bytes[i] as number);
      bytes[i] = carry & 0xff;
      carry >>= 8;
    }
    while (carry > 0) {
      bytes.push(carry & 0xff);
      carry >>= 8;
    }
  }
  let leadingZeros = 0;
  while (leadingZeros < text.length && text[leadingZeros] === '1') {
    leadingZeros += 1;
  }
  const body =
    bytes.length === 1 && bytes[0] === 0 ? [] : bytes.reverse();
  return new Uint8Array([...new Array(leadingZeros).fill(0), ...body]);
}
