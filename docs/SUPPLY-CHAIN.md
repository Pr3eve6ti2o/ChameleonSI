# Supply chain and dependency qualification

How a builder keeps Chameleonkit's dependencies trustworthy: pinned
versions, a release-age cooldown before updates are proposed,
signature checks, a bill of materials, and a qualification
gate for the crypto libraries. The checks named here run in
the manual security-audit workflow
(`.github/workflows/security-audit.yml`); making scans
blocking on every pull request is a separate owner decision
recorded in that file.

## Release-age cooldown (B42)

Dependabot version updates wait before proposing a fresh
release: 7 days by default, 30 for a major, 3 for a patch
(`.github/dependabot.yml`). A compromised or broken release
gets time to be noticed and withdrawn before it reaches a
pull request here. Install scripts stay disabled
(`ignore-scripts=true` in `.npmrc`), and GitHub Actions are
pinned to full commit SHAs.

## Signature checks and SBOM (B42)

- `npm audit signatures` runs for `apps/web` and
  `tools/hdwallet-gen` in the security-audit workflow, after
  an `npm ci --ignore-scripts` install, verifying registry
  signatures for the installed tree.
- `node scripts/generate-sbom.mjs --out sbom.cdx.json` emits
  a CycloneDX bill of materials from the committed lockfiles:
  every package name, version and licence a build contains.
  The generator fails if a component has no recorded licence,
  so a package whose licence never reaches the lockfile (the
  old `licenses` array form, or a licence file with no manifest
  field) is recorded from its licence text in the generator's
  override table instead of silently shipping unlicensed in
  the bill of materials.
- Release provenance for a published build: record the commit
  hash, the lockfile hashes and the SBOM together, and publish
  the SHA-256 of the built bundle beside the release so a
  builder can rebuild from the tagged source and compare.
  `node scripts/build-hashes.mjs --out hashes.json` writes that
  record as a deterministic per-file SHA-256 manifest of
  `apps/web/dist` (sorted paths, sizes, hashes, no timestamps),
  and `--verify hashes.json` re-checks a rebuilt tree against it
  file by file (F134). Build attestations and APK hashes are not
  part of this yet: the manifest is the web-build leg.
- `node scripts/lockfile-digest.mjs --base <ref>` summarises
  lockfile changes against a git ref as added, removed and
  version- or licence-changed packages, so a dependency update
  is reviewed at package level instead of as a raw lockfile diff
  (DEV-38). It is read-only and offline; advisory data stays
  with the security-audit workflow.

## Crypto dependency qualification (B44, B48, B51, B52)

The signing stack moves as one recorded set, never as
drive-by bumps. `scripts/check-version-skew.mjs` holds the
qualified pin set and fails when a pin changes without the
record being updated in the same change.

Current recorded set: Wallet Core web 4.11.2, Android AAR
4.11.2, `@noble/curves` 2.5.2, `@noble/hashes` 2.5.1,
`@scure/bip39` 2.5.0, `viem` 2.58.15, `@ton/core` 0.63.1,
`@ston-fi/omniston-sdk` 0.8.14, `@velora-dex/sdk` 11.0.2,
and the dev-only oracles `@solana/web3.js` 1.99.0,
`@solana/spl-token` 0.4.15 and `bip39` 3.1.2. The skew
check also fails if a dev-only oracle enters
`dependencies` or is imported by a non-test source file:
those packages are safe exactly as long as they stay out
of the shipped bundle, and the `@solana/kit` migration
(B54) remains its own change.

Qualified 2026-12-26 in one batched change: Wallet Core
4.11.1 to 4.11.2, `@scure/bip39` 2.4.0 to 2.5.0, `viem`
2.58.0 to 2.58.15, and the noble 1.x to 2.x migration
(`@noble/curves` 1.9.1 to 2.5.2, `@noble/hashes` 1.8.0 to
2.5.1). Evidence: the full web derivation and signing suite
passes at the same counts as before the bump (249 files,
6052 tests, 5 skipped), including the BIP-39 vector,
Cardano passphrase and offline-signing determinism tests.
Two behaviour changes needed code, not just pins: Wallet
Core 4.11.2 refuses Cardano key derivation on a passphrase
wallet (the Icarus root key comes from the entropy, so the
passphrase never applied; Cardano now derives from a
no-passphrase wallet and the address is unchanged), and
noble-curves 2.x hashes signing input by default, so the
one digest-signing site pins `prehash: false` to keep every
signature byte-identical. The WASM integrity pin moved to
the published 4.11.2 tarball hash, verified against the
registry tarball. `@solana/spl-token` 0.4.15 and `@ton/core`
0.63.1 were already current; `@solana/web3.js` 3.x is a
major migration of its own and stays a separate change.

Qualification for the next batched upgrade means, in one
change:

1. Read the upstream changelog for derivation, signing and
   validation behaviour changes (for Wallet Core 4.11.2 that
   meant the zcash branch id, Cardano passphrase refusal and
   UTXO validation items; only the Cardano item changed
   behaviour for this codebase).
2. Run the derivation and signing test suites on both
   platforms; the same recovery phrase must produce the same
   addresses and signatures before and after.
3. Rebuild the web bundle and compare its size and the WASM
   artefact against the previous build.
4. Update the recorded pin set in
   `scripts/check-version-skew.mjs` and the notices
   (`THIRD-PARTY-NOTICES` plus its published copy) in the
   same change.

A noble major migration (B51) is its own dedicated change,
not part of a batch: the noble/scure importers across the
web source are inventoried first, breaking changes are
worked through file by file, and signing defaults are
re-verified against the oracle tests before the pins move.
The 1.x to 2.x migration followed that shape: import
subpaths moved to the explicit `.js` forms (`sha256` and
`sha512` now come from `sha2.js`, `blake2b` from
`blake2.js`, `ripemd160` from `legacy.js`), and the two
signing-default changes above were pinned back.

## Android AAR alignment (B48, W-05)

The Android app links the upstream-published Wallet Core
4.11.2 AAR (provenance in
`apps/android/app/libs/PROVENANCE.md`; the earlier 4.8.4
source build is recorded in `apps/android/TWC-AAR.md`),
aligned with the web app's npm package at 4.11.2 since
2026-12-31. The builder keeps the pair explicit:

- The recorded set above names both versions; the skew check
  prints them on every run.
- Derivation and signing vectors are shared expectations:
  the same phrase and path must yield the same address on
  Android and web, and a divergence fails qualification.
- Gradle dependency locking is on
  (`apps/android/app/gradle.lockfile`), and verification
  metadata (`apps/android/gradle/verification-metadata.xml`,
  SHA-256, generated 2026-12-26 across the assemble, unit
  test and lint configurations) makes the build fail when a
  resolved artefact does not match its recorded checksum.
  Regenerate it in the same change as any dependency or AAR
  update: `./gradlew --write-verification-metadata sha256`
  with the assemble, test and lint tasks named, or the lint
  configuration resolves artefacts the file does not cover.

Swap SDKs sit on the signing path, so their upgrades follow
this same gate: exact pin, changelog read, diff review of
the calldata-building code, then the signing suites.
