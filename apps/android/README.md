# ChameleonSI — Android

Native Android wallet for ChameleonSI (the Chameleonkit product):
Kotlin + Jetpack Compose, self-custodial,
no backend, no embedded API keys; public endpoints only, with two named exceptions: OpenSea reads use a per-device minted instant key (minted on the device, not embedded), and one Alchemy public endpoint (World Chain) is used keylessly, no developer analytics (Google ML Kit scanner diagnostics are disclosed in Settings → Privacy). Package
`com.chameleonsi.wallet`, app name **ChameleonSI**, version 0.10.88 (code 110).

This app replaced the earlier watch-only Android starter on 2026-12-24
(owner programme) and was updated to the supplied 0.10.88 codebase
on 2026-12-29, replacing the 0.11.0 (code 66) tree; the guide
(`CODEBASE-GUIDE.md`, through 0.10.88) and the
perfect-android-wallet skill were updated with it and the older
files they replace were removed. The APK saved at
`ChameleonSI-0.10.88.apk` in this folder predates the ChameleonSI
rebrand: the file was renamed with the source, but its internal
package and app label are still the pre-rebrand ones, version
0.10.88 (code 110). **Test-only:** this APK is a debug build signed
with a public debug key, not a release; no APK was built
or shipped as part of the rebrand, and the owner-held release
signing plan is in
[`docs/ANDROID-RELEASE-SIGNING.md`](../../docs/ANDROID-RELEASE-SIGNING.md).
The next APK built from this source carries package
`com.chameleonsi.wallet` and label **ChameleonSI**, and is saved as
`ChameleonSI-<version>.apk`.
It is a full custody wallet: create/import on device,
vault, send, swap, history, prices, NFTs, approvals, watch-only, and
mini features. The web wallet (`apps/web`, 95 chains) is a separate app;
Android chain counts below are this app's own and must not be conflated
with the web registry counts.

## Honest state

- 29 EVM built-in chains plus custom networks; non-EVM from one mnemonic:
  BTC, SOL, UTXO family, Cosmos, TON, Tron, Sui, Aptos, XRP, NEAR,
  Stellar, Algorand, Polkadot, Cardano.
- Stated limits carried from the source tree: ZEC receive-only;
  Tempo receive-only; BTC broadcast unproven; some swap/history legs depend on keyless public
  endpoints that can rate-limit or disappear.
- No funded mainnet proof is claimed for this merge. Unit/lint/build
  gates are the evidence for the merge; device and funded checks remain
  separate gates.
- New `applicationId` (`com.chameleonsi.wallet`) means a new install identity:
  Android treats it as a different app from the pre-rebrand package,
  so there is no in-place upgrade and no data carry-over — the old
  app and its data stay untouched beside the new install, and the
  signing certificate does not change that.
  Migration is by recovery phrase or encrypted-backup import; the
  legacy backup/export magic and vault AAD values are still
  accepted on import/open for exactly that path, and legacy
  Keystore aliases / database filename are looked up if app data
  ever arrives with them. There is no Play/release identity to
  preserve: the only shipped build is the test-only debug APK.

## Stack

Kotlin 2.0.21, AGP 8.9.3, Gradle wrapper 8.11.1, Compose BOM 2024.12.01 with Material3, compile/target SDK 36, minSdk 26, Java/Kotlin target 17.
Room 2.6.1 (schema v11 exported), WorkManager, OkHttp 4.12,
kotlinx-serialization/coroutines, Coil, CameraX + ML Kit barcode
(the one non-OSS runtime dependency, on-device SDK terms), ZXing +
qrcode-kotlin, Bouncy Castle 1.85, protobuf-javalite, Biometric.
Trust Wallet Core 4.11.2 AAR + proto JAR in `app/libs/` (SHA-256 pinned
in `app/libs/PROVENANCE.md`; build record in `TWC-AAR.md`). Versions are
centralised in `gradle/libs.versions.toml`; dependency locking is on
(`app/gradle.lockfile`); lint runs with a checked-in baseline and
`abortOnError`. English-only resources (`resConfigs("en")`, 1,701
strings). Spotless/ktlint is configured only and is not in the gate.

## Layout

Single module `:app`, root project `chameleonsi-android`. 1,490 files
(including the saved 0.10.88 APK): 385 main Kotlin, 520 unit-test
Kotlin (4,217 `@Test`), 402 androidTest Kotlin (1,376 `@Test`),
50 files in `ui/screens/`. Packages under
`app/src/main/java/com/chameleonsi/wallet/`: `ui` (screens, HouseKit/Theme),
`send`, `swap`, `history`, `market`, `prices`, `positions`, `approvals`,
`discover`, `accounting`, `nft`, `dapp`, `chains`, `nonevm`,
`engine` (WalletCore bridge), `vault`, `data` (Room), `net`, `qr`,
`tokens`, `fx`. `ui/WalletViewModel.kt` and `ui/screens/Portfolio.kt` are large
monoliths — change them by scripted, compile-checked edits, not by hand
rewrites. Architecture detail: `ARCHITECTURE.md`. Full map:
`CODEBASE-GUIDE.md`. Design rules: `DESIGN.md`. Licence audit:
`DEPENDENCY-LICENCES.md` and the repo-root `THIRD-PARTY-NOTICES`.

## Build and verify

Needs JDK 17 and Android SDK platform 36 + build-tools 36.0.0, with
`ANDROID_HOME` set (or `sdk.dir` in `local.properties`, never committed).

```bash
cd apps/android
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:lintDebug           # lint (baseline, abortOnError)
./gradlew :app:assembleDebug       # arm64 split + universal APK
bash scripts/verify.sh             # full gate: guards, secret scan,
                                   # unit, lint, assemble, cert attestation
```

Debug builds sign with the build machine's standard local AGP debug
key, outside this tree: there is no in-tree keystore and no pinned
debug identity (`scripts/verify.sh` records the debug certificate
and fails if the retired former in-tree debug certificate
reappears). Debug APKs are test-only and not update-compatible
across machines. Release builds are minified/shrunk and unsigned:
the release keystore is owner-held and never part of this tree, and
no APK is shipped from this repo.

`compose_compiler_config.conf` (repo of this app root) is the Compose
compiler stability configuration (AssetRow + FiatDisplay stable types).

## Security shape

Vault: Argon2id KDF, Keystore AES-GCM envelope, StrongBox when
available, biometric CryptoObject unlock, auto-lock. Seed never leaves
the device; no backend; no embedded API keys; public endpoints only, with two named exceptions: OpenSea reads use a per-device minted instant key (minted on the device, not embedded), and one Alchemy public endpoint (World Chain) is used keylessly (RPCs, swap
aggregators, explorers/indexers, price legs). The in-app browser is
https-only: Discover catalogue DApp links and NFT marketplace buy pages get a token-bound EIP-1193 provider bridge, and the provider follows https navigation within that visit. A repeat connect to an origin with a persisted per-origin permission is silent; sign/transaction approval is required every time. Arbitrary typed addresses, Learn and explorer pages are view-only with no bridge. WalletConnect is absent and refused. Permissions: INTERNET,
VIBRATE, CAMERA, POST_NOTIFICATIONS, DETECT_SCREEN_CAPTURE.
`allowBackup=false`, cleartext off, network security config;
certificate pins are enforced for two hosts
(`mainnet.base.org`, `arb1.arbitrum.io`; leaf + intermediate pins in
`CertPins.PINS`, review by 25 Mar 2027, fail-open after; every other
host is unpinned — `net/CertPins.kt`, `net/CERT-PINNING.md`).

## Skill and guide

The canonical Android build skill is
`.agents/skills/perfect-android-wallet/SKILL.md` at the repo root —
read it before building or changing an Android wallet here. The ordered
prompt sequence is `docs/BUILD-WITH-PROMPTS.md`; the builder entry point
is `WALLET_BUILDER.md`.

Licence: MIT (repo-root `LICENSE`, attribution to ChameleonSI). Third-party
notices, including the MIT attribution for imported upstream chain
data, are in `THIRD-PARTY-NOTICES` and the in-app Licences screen.
Completeness caveat: `DEPENDENCY-LICENCES.md` maps the 40 declared
dependencies only — not the transitive closure or every bundled
asset. Font/icon provenance records are partly stale:
`app/libs/FONT-PROVENANCE.md` lists JetBrains Mono medium/semibold
files that are not bundled (only regular ships), and
`app/libs/ICON-PROVENANCE.md` covers the original 20-icon set, not
the larger current `AppIcons` set.
