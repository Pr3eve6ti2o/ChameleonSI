# Reproducible builds (IMPORTEDB8 A9)

The deliverable APK is expected to be byte-identical across
clean rebuilds of the same tree. This was first observed in
DEEP-LEVEL Job 1/5; `apps/android/scripts/reproduce-compare.sh` makes it
a check instead of a memory.

## The check

```bash
scripts/reproduce-compare.sh
```

Builds `:app:assembleDebug` from clean twice and compares
the arm64 deliverable's SHA-256 and size. Exit 0 means both
builds are byte-identical; exit 1 prints both hashes —
investigate before delivering.

## What makes it reproducible here

- The same local debug key across both builds on one machine
  (standard AGP debug key outside the tree; there is no in-tree
  keystore). `apps/android/scripts/verify.sh` records the debug
  certificate and rejects the retired former in-tree debug
  certificate. Byte-identity across *different* machines is not
  expected, because their debug keys differ.
- AGP ABI splits produce the deliverable; the hand-slim
  recipe that recompressed `resources.arsc` was retired in
  DEEP-LEVEL Job 1 (it broke installs and reproducibility
  alike).
- No build-time timestamps, random seeds or machine paths
  are embedded by the app's own code or resources; the
  version catalogue pins every dependency version.
- The WalletCore AAR is built from source and SHA-256
  pinned (B01–B12 record), so the native library does not
  drift between machines.

## Limits, stated plainly

- Reproducibility is proven for the debug deliverable on
  the same toolchain (Gradle 8.9 / JDK 17 / the pinned SDK).
  A different AGP or JDK may legitimately produce different
  bytes; the compare script catches drift, it does not
  promise cross-toolchain identity.
- The release build is ChameleonSI's to sign (he holds the
  release keystore); this check covers the debug
  deliverable this programme ships.
