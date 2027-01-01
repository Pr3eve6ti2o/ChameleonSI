#!/usr/bin/env bash
# JOB5-PRACTICES #49 (DEEP-LEVEL Job 5, 8 Dec 2026): the one-command
# verification gate. No delivery ships without running this and pasting
# its output into the delivery's branch/deep-level record.
#
# Gate order (fail-fast, set -e):
#   0. source guards (IMPORTEDB8 A12: frozen-four hashes, the
#      no-Upstream-endpoint grep, the registry-digest pin — the
#      checks every batch re-verified by hand, now mechanical)
#   1. secret scan (self-test first — the anti-DA-001 discipline: a
#      scanner that has not proven it can catch a planted secret is
#      not trusted with a clean result)
#   2. unit tests            (gradle :app:testDebugUnitTest)
#   3. lint                  (gradle :app:lintDebug — config in
#                             app/build.gradle.kts, practice #45)
#   4. build                 (gradle :app:assembleDebug — AGP ABI
#                             splits produce the arm64 deliverable
#                             and the universal APK; Job 1 recipe)
#   5. attestation printout  (SHA-256 + size of the arm64 APK, and
#                             its signing-certificate SHA-256. There
#                             is no in-tree keystore: debug builds
#                             sign with the local machine's standard
#                             AGP debug key, so the certificate is
#                             recorded, not pinned — but it MUST NOT
#                             equal the retired former in-tree debug
#                             certificate below, whose key was public
#                             in this repo; that match is a STOP)
#
# Build tool: the checked-in wrapper (Gradle 8.11.1, see
# gradle/wrapper/gradle-wrapper.properties) on JDK 17; it is
# preferred automatically below, with a PATH `gradle` only as
# the fallback if the wrapper is ever removed.
set -euo pipefail

cd "$(dirname "$0")/.."

# apksigner (stage 5) execs `java` from PATH; a JDK supplied only
# via JAVA_HOME (the documented setup) must still reach it, or the
# attestation false-FAILs with an empty certificate hash.
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    PATH="$JAVA_HOME/bin:$PATH"
    export PATH
fi

# Retired: certificate of the debug keystore formerly committed in
# this tree (removed; the key must be treated as public/compromised).
RETIRED_DEBUG_CERT_SHA256="6a4801327f4d2a17a2fdf628da9b114621d786d7ec959cd298ad73b39fc70329"
APK="app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
UNIVERSAL_APK="app/build/outputs/apk/debug/app-universal-debug.apk"

if [ -x ./gradlew ]; then
    GRADLE="./gradlew"
else
    GRADLE="gradle"
fi

echo "== [0/5] source guards (IMPORTEDB8 A12) =="
# The frozen four: safety surfaces that must stay
# byte-identical across batches. A change here is a STOP,
# not a warning — it means a batch touched a frozen gate.
# Re-pinned once for the ChameleonSI rebrand: package/brand
# string replacements only, verified transform-only against
# the pre-rename files (no logic, copy or gate change).
check_frozen() {
    local file="$1" expected="$2"
    local actual
    actual="$(sha256sum "$file" | awk '{print $1}')"
    if [ "$actual" != "$expected" ]; then
        echo "FAIL: frozen file $file changed: $actual != $expected. STOP — do not deliver." >&2
        exit 1
    fi
}
SRC="app/src/main/java/com/chameleonsi/wallet"
check_frozen "$SRC/send/TxFinality.kt" \
    "d4c9a937587a56bb5924b7156511c74095857773e2c5110c18341c1a5976da40"
check_frozen "$SRC/ui/screens/Defense.kt" \
    "c27d6e0ef0ed8566d6de768198dbc915736b6d74b789d3bf13ee1b6dc154c91c"
check_frozen "$SRC/ui/DefensePolicy.kt" \
    "d001ed91a10839476d673374050f2c3f87857173ca4a1a9cbdf5736553f18a43"
check_frozen "$SRC/ui/SuccessBeat.kt" \
    "6e52f7b08bc188bb7267acd214f086618cf1f427ea7cd1b61abc7257fd775e2f"
echo "frozen four byte-identical."
# No signing keystore in the tree, debug or release: debug
# uses the local AGP debug key outside the tree, release is
# owner-held (docs/ANDROID-RELEASE-SIGNING.md).
KEYSTORE_FILES="$(find . -path ./app/build -prune -o -path ./.gradle -prune -o \( -name '*.keystore' -o -name '*.jks' -o -name '*.p12' \) -print)"
if [ -n "$KEYSTORE_FILES" ]; then
    echo "FAIL: signing keystore file(s) present in apps/android: $KEYSTORE_FILES. STOP — remove them; no keystore belongs in this tree." >&2
    exit 1
fi
echo "no signing keystore in tree."
# No Upstream endpoint anywhere in the shipped source — the
# wallet is keyless and backend-free; a Upstream host string
# appearing here means a batch wired one in.
if grep -rn "gemnodes\|api\.gemwallet\|gemwallet\.com" app/src/main --include='*.kt' >/dev/null; then
    echo "FAIL: a Upstream endpoint string is present in app/src/main. STOP — do not deliver." >&2
    grep -rn "gemnodes\|api\.gemwallet\|gemwallet\.com" app/src/main --include='*.kt' >&2
    exit 1
fi
echo "no Upstream endpoint in shipped source."
# The token-registry digest pin: the unit suite enforces
# the computed digest; this guard pins the constant itself
# so a silent re-pin cannot ride along with a registry edit.
# Batch 9: pin brought to the batch-6 registry (114 verified
# entries, DigestPins 529a0f70…) — the script still carried
# the pre-batch-6 pin, so stage 0 stopped every delivery.
PINNED_REGISTRY_SHA256="f968520482f379f26c88363732eabe7a02868fd83c135d30eeb6bed69190875f" # fixall B: 116 entries incl. canonical PEPE/SHIB
ACTUAL_REGISTRY_PIN="$(grep -oE 'REGISTRY_SHA256 = "[0-9a-f]{64}"' \
    "$SRC/data/DigestPins.kt" | grep -oE '[0-9a-f]{64}' | head -n 1 || true)"
if [ "$ACTUAL_REGISTRY_PIN" != "$PINNED_REGISTRY_SHA256" ]; then
    echo "FAIL: REGISTRY_SHA256 pin drifted: $ACTUAL_REGISTRY_PIN != $PINNED_REGISTRY_SHA256. STOP." >&2
    exit 1
fi
echo "registry digest pin intact."
# WalletCore 4.11.2 artefacts: same SHA-256 pins CI enforces
# (.github/workflows/ci.yml, "Verify Wallet Core AAR
# checksums"; provenance in app/libs/PROVENANCE.md). The
# local gate must not pass on artefacts CI would reject.
if ! (cd app/libs && printf '%s  %s\n%s  %s\n' \
    "13830ba664d5c7bf412de2979203b543f804165ac107a088e2fa11bdf7c1f7f1" \
    "wallet-core-4.11.2.aar" \
    "68757a33472d9726af70a53090a3e2515462fc02589eb2e30d837cf8028cea73" \
    "wallet-core-proto-4.11.2.jar" | sha256sum -c - >/dev/null); then
    echo "FAIL: WalletCore 4.11.2 AAR/JAR SHA-256 mismatch vs pinned hashes. STOP — do not deliver." >&2
    exit 1
fi
echo "WalletCore 4.11.2 AAR/JAR SHA-256 pins intact."
# SA-01 falling-count gate (continuation batches 3-13):
# Unlock + Onboarding (92 strings + 1 plurals; parity
# 381/381), Settings + Swap (136 strings + 1 plurals;
# parity 518/518), Send + Positions (146 strings + 1
# plurals; parity 665/665) and NonEvm (106 strings;
# parity 771/771) and Portfolio (98 strings + 5 plurals;
# batch7 parity 1008/1008 with the SolanaExtras +
# NonEvmHistory slice) and ScamGate + WatchOnly (B7-05
# safety) + Accounts + Activity + BatchSend (143 strings
# + 4 plurals; batch8 parity 1155/1155) and ResultScreen
# + SwapPickerSheet + Collectibles + Discover +
# GlobalSearch + More + Receive (159 strings + 4 plurals;
# batch9 parity 1318/1318; BatchSend was batch8) and
# LearnLiveUi + AddToken + ReplacementReview + Contacts
# (90 strings; batch10 parity 1408/1408) and AmountKeypad
# + Approvals + AddressBlock + InAppBrowser +
# PoisoningTakeover + SimulationCard (57 strings + 1
# plurals; batch11 parity 1466/1466) and XpubAddresses
# + Scan + StepUpChallenge + Widgets + AllowlistGate +
# ChainDirectoryPicker + HouseKit + About +
# PullToRefresh (43 strings; batch12 parity 1509/1509)
# and the policy-fed SendErrorPresentation/CleanErrors/
# ImpactPolicy lines (27 strings incl. CleanErrors
# subjects; batch13 parity 1536/1536, returned as
# LocalizedLine resources; classification keys stay in
# code) user strings moved to EN/ES resources. Hardcoded
# user-string literals in those forty-one screen files
# plus the three policy files must stay at zero (exceptions: the AnimatedContent
# debug label "onboarding-step", Settings' address-preview
# subtitle template, Send's asset-menu template,
# Portfolio's allocation-segment debug label and its
# verb+symbol history template, ResultScreen's
# step-label/status template, SwapPickerSheet's
# name/symbol template, Collectibles' trait template,
# Discover's dapp-icon debug label, GlobalSearch's
# pool/verb/chain templates, AmountKeypad's digit/dot key
# labels and animation debug labels, InAppBrowser's
# title/host semantics template, and HouseKit's/Widgets'
# animation debug labels, which carry no words);
# the count only falls from here as later
# slices land. Swap/Send/Positions throw literals and
# Positions' PositionExit labelKey are classification /
# internal keys, not display copy — they move with the
# error-mapper slice, not here.
# (|| true: zero hits is the PASS case; grep exits 1 on
# no match and pipefail would kill the gate on success.)
SA01_HITS="$({ grep -hE '(Text\(|label =|title =|heading =|contentDescription =|blockerLabel =|HouseBanner\(|error =|subtitle =|actionLabel =|amountLabel =|recipientLabel =|HouseSectionLabel\(|HouseSheetTitle\(|text =|onMessage\(|status =|customError =|backupError =|revealError =|NoteRow\(|HouseInfoRow\(|placeholder =|detail =|description =|backContentDescription =|readyLabel =|message =|onClickLabel =|onLongClickLabel =|CustomAccessibilityAction\()[[:space:]]*"' \
    "$SRC/ui/screens/Unlock.kt" "$SRC/ui/screens/Onboarding.kt" \
    "$SRC/ui/screens/Settings.kt" "$SRC/ui/screens/Swap.kt" \
    "$SRC/ui/screens/Send.kt" "$SRC/ui/screens/Positions.kt" \
    "$SRC/ui/screens/NonEvm.kt" "$SRC/ui/screens/Portfolio.kt" \
    "$SRC/ui/screens/ScamGate.kt" "$SRC/ui/screens/WatchOnly.kt" \
    "$SRC/ui/screens/Accounts.kt" "$SRC/ui/screens/Activity.kt" \
    "$SRC/ui/screens/BatchSend.kt" "$SRC/ui/screens/ResultScreen.kt" \
    "$SRC/ui/screens/SwapPickerSheet.kt" "$SRC/ui/screens/Collectibles.kt" \
    "$SRC/ui/screens/Discover.kt" "$SRC/ui/screens/GlobalSearch.kt" \
    "$SRC/ui/screens/More.kt" "$SRC/ui/screens/Receive.kt" \
    "$SRC/ui/screens/LearnLiveUi.kt" "$SRC/ui/screens/AddToken.kt" \
    "$SRC/ui/screens/ReplacementReview.kt" \
    "$SRC/ui/screens/Contacts.kt" \
    "$SRC/ui/screens/SolanaExtras.kt" \
    "$SRC/ui/screens/NonEvmHistory.kt" \
    "$SRC/ui/screens/AmountKeypad.kt" \
    "$SRC/ui/screens/Approvals.kt" \
    "$SRC/ui/screens/AddressBlock.kt" \
    "$SRC/ui/screens/InAppBrowser.kt" \
    "$SRC/ui/screens/PoisoningTakeover.kt" \
    "$SRC/ui/screens/SimulationCard.kt" \
    "$SRC/ui/screens/XpubAddresses.kt" \
    "$SRC/ui/screens/Scan.kt" \
    "$SRC/ui/screens/StepUpChallenge.kt" \
    "$SRC/ui/screens/Widgets.kt" \
    "$SRC/ui/screens/AllowlistGate.kt" \
    "$SRC/ui/screens/ChainDirectoryPicker.kt" \
    "$SRC/ui/screens/HouseKit.kt" \
    "$SRC/ui/screens/About.kt" \
    "$SRC/ui/screens/AdditionalFeatures.kt" \
    "$SRC/ui/ExplorerOpener.kt" \
    "$SRC/ui/screens/PullToRefresh.kt" \
    "$SRC/send/SendErrorPolicy.kt" "$SRC/ui/CleanErrors.kt" \
    "$SRC/swap/ImpactPolicy.kt" \
    "$SRC/ui/screens/TokenPageAnatomy.kt" \
    "$SRC/ui/ReceiveQrShare.kt" \
    "$SRC/ui/screens/NftMarketplace.kt" \
    "$SRC/ui/HomePolicy.kt" \
    "$SRC/ui/MoneyScreensPolicy.kt" \
    "$SRC/ui/FamilyActionPolicy.kt" \
    "$SRC/discover/LearnDiskCache.kt" \
    "$SRC/ui/SettledTotalStore.kt" \
    "$SRC/ui/SwapSavedPairPolicy.kt" || true; } \
    | { grep -v 'label = "onboarding-step"' || true; } \
    | { grep -v 'subtitle = "${entry.address' || true; } \
    | { grep -v 'Text("${option.symbol}' || true; } \
    | { grep -v 'label = "allocation-segment-' || true; } \
    | { grep -v 'Text("$verb $symbol"' || true; } \
    | { grep -v 'contentDescription = "$stepLabel: $statusWord"' || true; } \
    | { grep -v 'Text("$name ($symbol)"' || true; } \
    | { grep -v 'text = "${attr.traitType}: ${attr.value}"' || true; } \
    | { grep -v 'label = "dapp-icon-fade-' || true; } \
    | { grep -v 'subtitle = "${pool.baseSymbol}' || true; } \
    | { grep -v 'title = "${ActivityFeed.verbFor' || true; } \
    | { grep -v 'subtitle = "${entry.chain.name}' || true; } \
    | { grep -v 'label = "\."' || true; } \
    | { grep -v 'label = "0"' || true; } \
    | { grep -v 'label = "keypad-' || true; } \
    | { grep -v 'contentDescription = "$title, $currentHost"' || true; } \
    | { grep -v 'label = "house-press"' || true; } \
    | { grep -v 'label = "quick-action-pill"' || true; } \
    | { grep -v 'label = "quick-action-strong-scale"' || true; } \
    | { grep -v 'label = "mascot-bob' || true; } \
    | { grep -v 'title = "${entry.symbol}' || true; } \
    | { grep -v 'title = "${option.symbol}' || true; } \
    | { grep -v 'contentDescription = "$newsLabel, ${article.source}"' || true; } | wc -l)"
if [ "$SA01_HITS" -ne 0 ]; then
    echo "FAIL: $SA01_HITS hardcoded user strings back in Unlock/Onboarding/Settings/Swap/Send/Positions/NonEvm/SolanaExtras/NonEvmHistory/Portfolio/ScamGate/WatchOnly/Accounts/Activity/BatchSend/ResultScreen/SwapPickerSheet/Collectibles/Discover/GlobalSearch/More/Receive/LearnLiveUi/AddToken/ReplacementReview/Contacts/AmountKeypad/Approvals/AddressBlock/InAppBrowser/PoisoningTakeover/SimulationCard/XpubAddresses/Scan/StepUpChallenge/Widgets/AllowlistGate/ChainDirectoryPicker/HouseKit/About/AdditionalFeatures/ExplorerOpener/PullToRefresh/SendErrorPolicy/CleanErrors/ImpactPolicy/TokenPageAnatomy/ReceiveQrShare/NftMarketplace/HomePolicy/MoneyScreensPolicy/FamilyActionPolicy/LearnDiskCache/SettledTotalStore/SwapSavedPairPolicy (SA-01, 55 files fix1224). STOP." >&2
    exit 1
fi
echo "SA-01 slices intact: 0 hardcoded user strings in Unlock/Onboarding/Settings/Swap/Send/Positions/NonEvm/SolanaExtras/NonEvmHistory/Portfolio/ScamGate/WatchOnly/Accounts/Activity/BatchSend/ResultScreen/SwapPickerSheet/Collectibles/Discover/GlobalSearch/More/Receive/LearnLiveUi/AddToken/ReplacementReview/Contacts/AmountKeypad/Approvals/AddressBlock/InAppBrowser/PoisoningTakeover/SimulationCard/XpubAddresses/Scan/StepUpChallenge/Widgets/AllowlistGate/ChainDirectoryPicker/HouseKit/About/AdditionalFeatures/ExplorerOpener/PullToRefresh/SendErrorPolicy/CleanErrors/ImpactPolicy/TokenPageAnatomy/ReceiveQrShare/NftMarketplace/HomePolicy/MoneyScreensPolicy/FamilyActionPolicy/LearnDiskCache/SettledTotalStore/SwapSavedPairPolicy (55 files)."
# QG-04: dependency lockfile (app/build.gradle.kts enables
# lockAllConfigurations). The lock state is generated, never
# hand-written. Exact generation command (run on the build
# machine, then keep app/gradle.lockfile with the tree):
#   ./gradlew :app:dependencies --write-locks
# Regenerate after any dependency change; OSV-scan the
# committed app/gradle.lockfile (QUALITY-GATES-1 §3,
# security-audit.yml). Locking is STRICT
# (app/build.gradle.kts), so a missing lockfile fails
# Gradle resolution — fail here first, with the fix named.
if [ -f app/gradle.lockfile ]; then
    echo "dependency lockfile present (app/gradle.lockfile)."
else
    echo "FAIL: app/gradle.lockfile missing (STRICT locking) — generate with:" >&2
    echo "  ./gradlew :app:dependencies --write-locks" >&2
    exit 1
fi

echo "== [1/5] secret scan =="
python3 scripts/secret_scan.py --self-test
python3 scripts/secret_scan.py

echo "== [2/5] unit tests =="
"$GRADLE" :app:testDebugUnitTest

echo "== [3/5] lint =="
"$GRADLE" :app:lintDebug
# BH-S07: warnings are non-breaking by config, so print
# their count from the fresh report — a rising count is
# visible in the gate output instead of scrolling past.
LINT_TXT="$(ls -t app/build/reports/lint-results-debug.txt 2>/dev/null | head -n 1 || true)"
if [ -n "${LINT_TXT:-}" ] && [ -f "$LINT_TXT" ]; then
    echo "lint warnings (fresh report): $(grep -c 'Warning:' "$LINT_TXT" || true) — baseline app/lint-baseline.xml"
else
    echo "WARN: no lint text report found to count warnings (BH-S07)." >&2
fi
# BH-S06: detekt has no Gradle plugin (not in the catalog),
# so this stage runs the detekt CLI. The checked-in config
# makes the stage REQUIRED, not optional: config present +
# (CLI absent OR baseline absent) is a FAIL, never a silent
# skip. config/detekt/baseline.xml pins pre-existing issues;
# NEW issues fail the gate (detekt.yml maxIssues: 0).
# One-time baseline generation (needs detekt CLI + JDK;
# review the result, then commit baseline.xml):
#   detekt --config config/detekt/detekt.yml \
#       --baseline config/detekt/baseline.xml \
#       --input app/src/main/java \
#       --excludes '**/Defense.kt,**/DefensePolicy.kt,**/TxFinality.kt,**/SuccessBeat.kt' \
#       --create-baseline
if [ -f config/detekt/detekt.yml ]; then
    if [ ! -f config/detekt/baseline.xml ]; then
        echo "FAIL: config/detekt/baseline.xml missing — generate it once with the --create-baseline command in scripts/verify.sh (BH-S06), review, and commit it. STOP." >&2
        exit 1
    fi
    DETEKT_BIN=""
    if command -v detekt >/dev/null 2>&1; then
        DETEKT_BIN="detekt"
    elif command -v detekt-cli >/dev/null 2>&1; then
        DETEKT_BIN="detekt-cli"
    fi
    if [ -z "$DETEKT_BIN" ]; then
        echo "FAIL: detekt config present but no detekt/detekt-cli on PATH — detekt is required by this gate (BH-S06). Install the detekt CLI and re-run. STOP." >&2
        exit 1
    fi
    echo "== detekt =="
    "$DETEKT_BIN" --config config/detekt/detekt.yml \
        --baseline config/detekt/baseline.xml \
        --input app/src/main/java --excludes '**/Defense.kt,**/DefensePolicy.kt,**/TxFinality.kt,**/SuccessBeat.kt'
else
    echo "WARN: no config/detekt/detekt.yml — detekt stage skipped (BH-S06)." >&2
fi

echo "== [4/5] build (AGP splits: arm64 deliverable + universal) =="
"$GRADLE" :app:assembleDebug

echo "== [5/5] attestation =="
if [ ! -f "$APK" ]; then
    echo "FAIL: deliverable APK not found at $APK" >&2
    exit 1
fi
ls -l "$APK" "$UNIVERSAL_APK"
sha256sum "$APK"

# Locate apksigner/zipalign: PATH first, then the Android SDK
# build-tools (ANDROID_HOME / ANDROID_SDK_ROOT / local.properties).
find_tool() {
    local name="$1"
    if command -v "$name" >/dev/null 2>&1; then
        command -v "$name"
        return 0
    fi
    local sdk=""
    sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [ -z "$sdk" ] && [ -f local.properties ]; then
        sdk="$(sed -n 's/^sdk.dir=//p' local.properties | head -n 1)"
    fi
    if [ -n "$sdk" ]; then
        ls "$sdk"/build-tools/*/"$name" 2>/dev/null | sort -V | tail -n 1
    fi
}

APKSIGNER="$(find_tool apksigner || true)"
ZIPALIGN="$(find_tool zipalign || true)"

if [ -n "${APKSIGNER:-}" ]; then
    CERT_LINE="$("$APKSIGNER" verify --print-certs "$APK" | grep -i "SHA-256" | head -n 1 || true)"
    echo "apksigner: $CERT_LINE"
    CERT_SHA256="$(echo "$CERT_LINE" | grep -oE '[0-9a-fA-F]{64}' | head -n 1 | tr 'A-F' 'a-f' || true)"
    if [ -z "$CERT_SHA256" ]; then
        echo "FAIL: could not read signing certificate SHA-256. STOP — do not deliver." >&2
        exit 1
    fi
    if [ "$CERT_SHA256" = "$RETIRED_DEBUG_CERT_SHA256" ]; then
        echo "FAIL: APK is signed with the retired former in-tree debug key (public/compromised). STOP — do not deliver." >&2
        exit 1
    fi
    echo "signing certificate recorded above (local debug key; not the retired in-tree debug certificate). Debug APKs are test-only, never releases."
else
    echo "WARN: apksigner not found — certificate fingerprint NOT verified. Do not deliver on this run." >&2
    exit 1
fi

if [ -n "${ZIPALIGN:-}" ]; then
    "$ZIPALIGN" -c -p 4 "$APK"
    echo "zipalign check passed."
else
    echo "WARN: zipalign not found — alignment NOT verified." >&2
fi

echo "VERIFY GATE PASSED"
