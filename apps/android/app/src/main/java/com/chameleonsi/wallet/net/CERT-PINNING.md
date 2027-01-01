# CORE-174 — certificate pinning: capture + rotation plan

State: wiring live (`CertPins` + `HouseHttp`), one host pinned
(`mainnet.base.org`, two matching captures; review by
10 Feb 2027, before its leaf expires 17 Feb 2027).
No pin is ever written from memory or copied from a blog post:
a wrong pin is a hard TLS failure for every install until an
app update ships.

## Capturing a host's pins (on the VM, per host)

```sh
echo | openssl s_client -connect HOST:443 -servername HOST 2>/dev/null \
  | openssl x509 -pubkey -noout \
  | openssl pkey -pubin -outform der \
  | openssl dgst -sha256 -binary | base64
# -> the live pin is "sha256/<that base64>"
```

Repeat against the chain (`-showcerts`) to also pin the
issuing intermediate as the backup pin — the backup must be a
*different key* than the leaf, or leaf rotation bricks the app.
Verify each capture twice, on different days/networks, before
adding it to `CertPins.PINS` with `reviewByMillis` = capture
date + 90 days.

## Candidate hosts (stable, first-party-critical)

Capture first, in this order, only if the leaf/intermediate
identity is stable across both captures:

1. The default EVM RPC hosts in `chains/Chain.kt` that are not
   user-overridden (a user override host is never pinned).
2. Blockscout instance hosts used by `HistoryService`.

## Excluded (recorded in `CertPins.EXCLUDED`)

CDN-fronted or rotation-prone hosts (LI.FI, DexScreener,
GeckoTerminal, GitHub raw, Binance, GoPlus, FX), broadcast
paths where a pin failure would strand a signed transaction
(mempool.space), and every user-configured endpoint.

## Rotation

- `reviewByMillis` expiry drops the entry automatically
  (fail-open to normal TLS validation — never a brick).
- Before expiry: re-capture; if the leaf changed but the
  pinned intermediate still verifies, update the leaf pin and
  extend review. Ship the new pin set in a normal release
  *before* the old review date.
- If a host rotates to an unpinned intermediate, pinning for
  it lapses at review; re-capture from scratch (two captures)
  before re-adding. Never hot-fix a pin from a single capture.

## Capture evidence

### Capture 1 — 11 Dec 2026 (single network, via CONNECT proxy)

Method: `openssl s_client -proxy <egress> -connect HOST:443
-servername HOST -showcerts`; SPKI pin per certificate =
`sha256/base64(sha256(DER SubjectPublicKeyInfo))`. The
chains presented real public issuers (Google Trust
Services, Let's Encrypt), i.e. the proxy tunnelled TLS
rather than re-signing it.

`mainnet.base.org` (Base default RPC):
- leaf `CN=base.org`, issuer GTS WE1,
  19 Nov 2026 – 17 Feb 2027:
  `sha256/eFCs5Q7Jfln2toplYY0hRtvtCCZuSMHMYUQxUrjAOp0=`
- intermediate GTS WE1, issuer GTS Root R4,
  13 Dec 2023 – 20 Feb 2029:
  `sha256/kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=`

`arb1.arbitrum.io` (Arbitrum default RPC):
- leaf `CN=arbitrum.io`, issuer Let's Encrypt YE1,
  29 Oct 2026 – 27 Jan 2027:
  `sha256/drE8NTpYza4X8HpGmaWrl6Hr520fpHorI1demI557cQ=`
- intermediate Let's Encrypt YE1, issuer ISRG Root YE,
  3 Sep 2025 – 2 Sep 2028:
  `sha256/brzvtCELCIZUo4sD/qPX0ccRtPsd3DY6RfmxpOU9oB4=`

Blockscout hosts (`eth.blockscout.com`,
`base.blockscout.com`): capture timed out — no evidence,
no pins.

Status at capture 1: NOT populated into `CertPins.PINS`.
The procedure above requires a second capture on a
different day/network before adding; one capture is
evidence, not a pin.

### Capture 2 — 1 Jan 2027 (fresh live capture, via CONNECT proxy)

Same method as capture 1 (`openssl s_client -proxy …
-showcerts`, SPKI pin per certificate; real public
issuers presented, proxy tunnelled TLS).

`mainnet.base.org`: leaf `CN=base.org`, issuer GTS WE1,
19 Nov 2026 – 17 Feb 2027, pin
`sha256/eFCs5Q7Jfln2toplYY0hRtvtCCZuSMHMYUQxUrjAOp0=`;
intermediate GTS WE1, issuer GTS Root R4,
13 Dec 2023 – 20 Feb 2029, pin
`sha256/kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=`.
Both match capture 1 exactly, so the host is now pinned
in `CertPins.PINS` with `reviewByMillis` = 10 Feb 2027
(a week before leaf expiry, deliberately sooner than
capture + 90 days): re-capture and ship refreshed pins
before then, or pinning lapses fail-open at review.

`arb1.arbitrum.io`: ROTATED since capture 1 — leaf
`CN=arbitrum.io`, issuer Let's Encrypt YE2 (was YE1),
27 Dec 2026 – 27 Mar 2027, pin
`sha256/R54okG2ff32VOOsS+abp31yqHkheFG9GJniS0/riixQ=`;
intermediate YE2 pin
`sha256/s/tdAOmUzd8syaTuqfgGvFcn6DzA5Cmb+Vby1ST+U3Y=`.
Two captures disagree, so it is NOT pinned; it is listed
in `CertPins.EXCLUDED` until two captures agree again.
Pinning it from either single capture would have bricked
Arbitrum RPC on rotation.

Client wiring is complete:
every house client (RpcClient, NonEvmHttp, LifiClient,
KyberClient, GoPlusScreen, NftService, AlertPriceFetcher,
HistoryService, PriceService, MarketService,
TokenSecurityService, FxRateService) builds through
`HouseHttp`, so populating `PINS` is then a data change.
Pinned-RPC failure safety: RpcClient failover moves to
the chain's next (unpinned) endpoint; a pin mismatch can
never strand a broadcast on its own.
