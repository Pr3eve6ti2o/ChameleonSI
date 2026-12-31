# Design values pointer — perfect-android-wallet

Exact values live in code, not duplicated here (duplication drifts):
- Tokens: `app/src/main/java/com/chameleonsi/wallet/ui/theme/Theme.kt`
  (only raw hex; SizeTokens, Spacing, MoneyActionColors).
<!-- vale off -->
- Law: easy to understand + easy to use = convenient; damn good
  looking.
<!-- vale on --> Ten criteria in SKILL.md section 1.
- Hard floors: targets >=48dp, body >=16sp, contrast >=4.5:1,
  buttons 1-3 words, headings <=5, title-only rows.
- Themes: System/Light/Dark/Night (Night true black).
- Icons: one set (AppIcons), token icons real/bundled, cannot be
  generated, chain badge small circular no white ring.
- Template token tables: templates/TEMPLATES.md (copied from skill).

- Template spacing scale [4,8,14,20,28,36] and radius grammar
  (chip 10, control 20, card 28, panel 32, sheet 32) can be
  read in templates/TEMPLATES.md token tables; shipped code
  tokens can be read in Theme.kt (Spacing xs 4, sm 8, md 12,
  lg 16, xl 24, xxl 32), the only raw-hex file, and code
  tokens can be used for exact shipped values.
- Swap header: MoneyPanelHeaderHeight token (TouchTarget),
  ChainDiscSmall 20dp chain disc; only the chain selector pill
  can take the tap, ripple bounded to that pill.
