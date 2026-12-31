# WalletCore binary provenance

Trust Wallet Core does not publish its Android AAR to Maven Central.
Upstream publishes it to GitHub Packages
(`com.trustwallet:wallet-core` and `com.trustwallet:wallet-core-proto`
in the `trustwallet/wallet-core` package registry, which needs a
GitHub token to download). The binaries in this folder are the
upstream-published 4.11.2 artefacts, downloaded 31 Dec 2026 —
aligned with the web wallet's `@trustwallet/wallet-core` 4.11.2
(W-05; the previous 4.8.4 pair was built from source, see
`apps/android/TWC-AAR.md` for that historical record).

SHA-256 (verify before release builds; B12 gate; CI verifies on
every run):
- `wallet-core-4.11.2.aar` — 13830ba664d5c7bf412de2979203b543f804165ac107a088e2fa11bdf7c1f7f1
- `wallet-core-proto-4.11.2.jar` — 68757a33472d9726af70a53090a3e2515462fc02589eb2e30d837cf8028cea73

Contents verified 31 Dec 2026: JNI classes and native libraries
for arm64-v8a, armeabi-v7a, x86, x86_64 in the AAR; 1,990 entries
in the proto JAR.

Known limitation: this trusts upstream's published build. The
engine's *behaviour* is pinned by differential tests (bip-utils +
ethers.js vectors, B03), which a tampered binary would be very
likely to fail on-device (KeyEngineInstrumentedTest). Building the
AAR from Trust Wallet source ourselves remains a B12 hardening
option.
