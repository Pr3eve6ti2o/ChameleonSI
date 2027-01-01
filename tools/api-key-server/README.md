# Optional API-key verification server (A-L4)

ChameleonSI needs no server. The default deployment is a static wallet and
self-contained payer links; the per-phrase `chk_` API key is verified
locally in the browser (`apps/web/src/wallet/api-key.ts`), and no
hosting is required or recommended for that path.

This directory is a reference for the one case where a server-side
check is useful: a merchant who has chosen to run their own
watch-only server (for example to register watch addresses or receive
payment webhooks) and wants that server to authenticate the `chk_`
credential before accepting a request. It is optional, self-hostable,
zero-dependency Node 22, and holds no seed phrase, xpub or private
key.

## Options

| Option | Hosting | What verifies the key | When it fits |
| --- | --- | --- | --- |
| No server (default) | None | The browser, locally | The normal ChameleonSI deployment; nothing to operate |
| This reference server | Merchant's own host | A stored one-way hash of the key | Merchant already runs a watch-only server and wants authenticated requests to it |
| Hosted third party | Someone else's | That party | Not provided by ChameleonSI; handing a `chk_` key to a third party gives them the credential, so this needs an owner decision, not a default |

## How verification works without the seed

The server never sees the seed phrase and cannot derive the key. The
merchant enrols a one-way hash of the key; the server hashes each
presented key the same way and compares in constant time:

- Enrolment hash: SHA-256 of `chameleonkit/api-key-server/v1` + the key (the
  domain string keeps its pre-rebrand value so existing enrolments
  stay valid; legacy `bwk_` keys verify against enrolments made
  under either prefix), or HMAC-SHA256 under an optional
  server-only pepper. The key is 32
  HKDF bytes, so the hash cannot be reversed into the key, and
  neither reveals anything about the seed.
- A leaked hash list alone does not authenticate anyone; with a
  pepper kept apart from the list, it does not even allow offline
  guessing against candidate keys.
- A verified key proves possession of the `chk_` credential for one
  phrase. It does not prove control of funds, cannot derive
  addresses, and must never authorise signing, sweeping or spending.

## Run it

1. Hash the key locally. The key is read from stdin, never from the
   command line, and only the hash is printed:

   ```sh
   cd tools/api-key-server
   npm run hash-key   # paste the chk_ key, then Ctrl-D
   ```

2. Start the server with the hash (and the same pepper, if used) in
   the environment. It refuses to start with no enrolled hashes:

   ```sh
   CHAMELEONKIT_API_KEY_HASHES='<sha256-hex-from-step-1>' npm start
   # or named/revocable records:
   CHAMELEONKIT_API_KEY_HASHES='[{"id":"shop-1","hash":"<sha256-hex>"}]' npm start
   ```

3. Call it with the key as a bearer credential, never in a URL:

   ```sh
   curl -X POST http://127.0.0.1:8787/v1/verify \
     -H 'Authorization: Bearer <chk_-key>'
   # {"verified":true,"keyId":"key-1"}
   ```

`GET /healthz` reports only that auth is configured. The example
protected route, `POST /v1/watch-addresses` with
`{"chain": "...", "address": "..."}`, keeps an in-memory address
list and refuses secret-shaped values (a `chk_` key, an extended
key, or a phrase-shaped string in any field). It is a shape to copy,
not a payment watcher: persistence, chain polling and webhooks are
the merchant server's own work, and the webhook signing rules live in
`apps/web/src/wallet/payment-webhook.ts`.

## Operating rules

- Bind stays `127.0.0.1` by default. Before exposing the server
  beyond the host, put a TLS reverse proxy in front: a `chk_` key
  sent over plain HTTP is a leaked key.
- Rotation: regenerate the key in the wallet, enrol the new hash,
  then remove the old hash (or mark its record `"revoked": true`).
  The old key stops verifying as soon as its hash is gone.
- Revocation is removing the hash; there is no account system and no
  expiry to configure, matching the key itself.
- Malformed, unknown and revoked keys all get the same generic
  `401`; the key and the hashes are never logged; requests are
  rate-limited per client address.
- Never enrol, send or store a seed phrase, xpub/xprv or private key
  here. The enrolment helper refuses anything that is not a
  well-formed `chk_` key, and the watch route refuses secret-shaped
  fields, but the rule is the operator's to keep.

## Tests

```sh
npm test
```

Covers key format, hash determinism and pepper separation, refusal
of non-key material, revocation, fail-closed configuration, and the
HTTP verify/watch routes on an ephemeral port. Test keys are
constructed fixtures, never printed.
