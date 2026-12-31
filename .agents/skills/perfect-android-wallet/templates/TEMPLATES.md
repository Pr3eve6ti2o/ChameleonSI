# Templates — perfect-android-wallet

Copied verbatim from SKILL.md (28 Dec 2026 upgrade), not retyped.
A template here is a presentation variant (T1-T6) over one invariant
foundation, plus HouseKit component parameters. Layout lives in
tokens/components; values live in data/state. No hardcoded names or
amounts in components.

## Template rules
- Every component/template field: name, type, required/optional,
  default, limits, example — see field tables below.
- Missing required field = compile/test failure with a clear error.
  A screen must never show a blank gap, "undefined", "NaN" or a raw
  placeholder. Unavailable data renders a named unavailable state
  with Retry where a retry exists — never invented values.
- Do not change a shared component to fix one case. Add an option
  whose default keeps all old output identical.
- Never rename/remove a field, testTag, class or file without
  updating every user and recording it in the ledger.
- A new template/component passes the same gate as existing ones:
  verify.sh, captures dark/light, font/density matrix, monkey.

## Component field tables (core)
| Component | Field | Type | Required | Default | Limits | Example |
|---|---|---|---|---|---|---|
| ShortcutCell (Swap) | label | String | yes | — | 1-3 words / percent | "0.5%" |
| ShortcutCell | contentDescription | String | no | label | full spoken meaning | "Slippage Auto · 0.5%" |
| ShortcutCell | enabled | Boolean | yes | — | disabled = paler + hairline | true |
| ShortcutCell | tag | String | yes | — | unique testTag | "swap-slippage-row" |
| ShortcutCell | filled | Boolean | no | false | MAX only | false |
| SwapShortcuts row | cells | 5 equal weight(1f) | yes | — | ONE row, never wraps | 25/50/75/MAX/0.5% |
| AssetRow | symbol/name/icon | String/Url? | yes/yes/no | monogram fallback | name never cut off | ETH/Ethereum |
| HouseSheet | title | String | yes | — | <=5 words | "Select token" |
| SwapPanelHeader | labelRes | Int (string) | yes | — | From or To | R.string.swap_from |
| SwapPanelHeader | chain | Chain | yes | — | selector pill only can take tap | Ethereum |
| SwapPanelHeader | balanceText | String | yes | "" can render empty | plain text, one line | "0.25 ETH" |
| SwapPanelHeader | chainTag | String | yes | — | unique testTag | "swap-from-chain" |
| SwapPanelHeader | onChainClick | () -> Unit | yes | — | bounded ripple on pill | opens chain section |
| SmartRouting line | chosenName/via | String/String? | yes/no | — | one compact line, route named once | "Smart routing · Auto · LI.FI" |

Swap shortcut row invariant (28 Dec 2026): 25 / 50 / 75 / MAX /
slippage-percent on ONE row; no USD denomination button; no
"Slippage Auto" words on the chip face; percent chip tappable
beside MAX opens the slippage sheet. Swap header invariant
(0.10.81): From/To unified compact, Buy and green circle
removed from the header, only the chain selector pill can take
the tap (bounded chain ripple), label and balance plain text.
Smart routing invariant (0.10.79): routing automatic, best
net-of-gas route installed, one compact route line, full
estimate fee/route/rate/impact/slippage in Details only; picker fixed to the chosen chain,
network-chips row removed.

### Template variants — different wallets from a few prompts

A template is a **presentation layer over one invariant foundation**,
never a separate wallet implementation. Pick a variant, apply it
through tokens + HouseKit only, and custody/chains/signing/prices/
error policy do not move. That is how a fresh agent creates a
recognisably different wallet from a few prompts without re-deriving
the backend or weakening a gate. (Taxonomy adapted from GPT 6.3
the external model, final-launch docs pass 15 Dec 2026, reviewed — not pasted.)

| ID | Variant | Visual language | Pick when |
|---|---|---|---|
| T1 | **Familiar** (default; shipped anatomy) | Mainstream wallet anatomy, generous spacing, recognisable controls, mint/cream wallet mark | Broad consumer launch, fastest familiar onboarding, no design supplied |
| T2 | **Ink** | Minimal colour, ink-navy/porcelain, typography-led, thin hairlines, whitespace | Premium/restrained brand; reduce decoration, never discoverability |
| T3 | **Spectrum** | Colour-rich: chain accents, allocation strip, brand gradients, expressive actions | Strong differentiation; colour supports hierarchy, never sole status signal; safety surfaces stay sober |
| T4 | **Midnight** | Dark-first layered surfaces, luminous restrained accents, true-black Night | Night/OLED-first audience — still ships full Light/Dark/System; dark-first ≠ dark-only |
| T5 | **Blueprint** | Token/component system from an authorised Figma/Compose pattern base (FormaUI Apache-2.0; Brankas Figma pending owner licence) | White-label/derivatives, repeatable design system, authorised design supplied |
| T6 | **Portfolio** | Holdings-first, denser asset rows, combined multichain balances prominent | Power users; density up, but one coin list, no zero-collapse, actions never hidden |

**Picker:** no design supplied → T1. Luxury → T2 (alt T4).
Differentiation → T3 (alt T5). OLED/night → T4 (alt T2).
Derivatives/white-label → T5 (alt T1). Holdings-heavy → T6 (alt T1).
Authorised Figma → T5 + closest visual variant for anatomy.

**Invariant across EVERY template (changing one = not a template,
it's a new product decision needing owner direction):** non-custodial,
seed on-device, no backend/analytics/embedded keys; vault
Argon2id/Keystore/biometric + lock-destroys-keys; signing gates +
frozen four; WalletConnect absent, in-app browser EIP-1193 connect (mega section; Learn/explorer view-only);
unified Receive all chains; multichain grouping highest-first; one
coin list no zero-collapse; nav icons same shape selected/unselected;
animated QR logo composited exact-centre by us; live Learn+search;
error-UX law (no raw errors); title-only rows; Mini features named toggles only (Send to many/News/Positions/NFTs + screenshot default OFF); System/Light/Dark/Night themes; accessibility floors
(48dp, 16sp body, 4.5:1). Wallet icon (drawn wallet, mint/cream) is
the shipped mark — a variant may re-skin it only as original art,
never back to the owl, never a reference app's mascot.

**Applying a template (in order, one screen at a time after step 3):**
1. Baseline: record version/code, unit tally, frozen-four hashes,
   named remains. Never start with a rewrite.
2. Tokens first (`ui/theme/Theme.kt` only raw hex): canvas/surface/
   elevated/primary/accent/text/positive/warning/danger, type scale,
   spacing [4,8,14,20,28,36], radius grammar, motion ≤300ms +
   reduced-motion. Map all four themes; Night = true black page/
   surface, near-black containers, text ≥4.5:1 (Dark ≠ Night).
3. HouseKit components before screens: balance header, oval action
   row, asset row, selector, sheet/dialog, input, nav. Configurable:
   shape/colour/density/typography. Invariant: meaning, enabled
   state, blocker-labelled CTA, confirmation clarity, testTags.
4. Icon system: one set (Heroicons MIT → `ui/icons/AppIcons.kt`),
   consistent stroke/optical weight/bounding box, nav shape-stable;
   token/chain icons from `trustwallet/assets` pinned commit,
   bundled contract-keyed, monogram fallback, never generated,
   never remote for QR centres; DApp icons own-host/bundled.
5. QR: §2 Receive rules — exact-centre composite, fade-through,
   decode-proof at shipped icon size.
6. Screens in main-task order (doorway → Home → Send/Receive →
   Swap → rest), §4 section loop, before/after captures, word/tap
   counts, 5-second test.
7. Validate: all themes, fontScale 1.3/2.0, ~309dp width, long
   names/amounts, empty/offline/provider-down, frozen hashes,
   full unit tally stated-then-hit, install proofs 3/3.

**Template licence rules:** original/owned/documented-rights only;
record source, author, licence, modifications, attribution in
`THIRD-PARTY-LICENSES.md` + in-app Licences; Figma/fonts/icons/code
licensed separately; community availability ≠ commercial permission;
anatomy-matching ≠ copying brand/art/copy; never buy/download paid
templates yourself (owner per-person licence); trademark clearance
is separate from template licence. No complete licence-clean Compose
wallet code template exists (67 searched) — T5 is pattern assembly,
not a drop-in app; say so, don't fake it.

**Starter prompt per variant** (prepend: "Use the
perfect-android-wallet skill. Presentation-only via tokens +
HouseKit; preserve every invariant in the template section;
support System/Light/Dark/Night; ledger + captures; report
verification and remains separately."):
- T1: "Apply Familiar: mainstream anatomy, balance/actions/assets
  hierarchy, restrained polish. Begin main-task-first."
- T2: "Apply Ink: typography, whitespace, hairlines, restrained
  accent. Every action stays discoverable."
- T3: "Apply Spectrum: colour as content (chain accents, allocation,
  brand gradient hero only). Safety surfaces sober, contrast held."
- T4: "Apply Midnight: dark-first layered surfaces + true-black
  Night, luminous restrained accent, full light theme retained."
- T5: "Apply Blueprint: semantic tokens + modular HouseKit from
  [authorised source + licence]. Brand config separate from behaviour."
- T6: "Apply Portfolio: holdings-first dense rows, combined
  multichain balances, unified list + highest-first detail kept."

---

### Template token tables (exact values; T1 = shipped, no-op)

Apply = edit `ui/theme/Theme.kt` tokens only (+ HouseKit shape/
density params), then section loop + captures + token-test update.
Contrast ≥4.5:1 for text on page in every theme; Night stays true
black in all variants. Radius grammar unless stated: chip 10,
control 20, card 28, panel 32, sheet 32. Spacing [4,8,14,20,28,36].

- **T1 Familiar = shipped theme, zero diff.** PageLight #FFFFFF,
  RaisedLight #FFFFFF, SheetLight #F5F5F5, HairlineLight #E3E3E3,
  PageDark #000000, RaisedDark #141414, SheetDark #1C1C1C,
  HairlineDark #2A2A2A, primary #111111 light / #FFFFFF dark pill, indigo #4F46E5
  accent, mint/cream wallet mark. If your diff is not empty, you
  are not applying T1.
- **T2 Ink:** pageLight #FAFAF8, raised #FFFFFF, sheet #F2F2F0,
  hairline #E2E2DE, pageDark #0A0A0C, raisedDark #141416,
  sheetDark #1B1B1E, hairlineDark #2C2C30; accent ink-navy
  #1B2A4A (dark #A8BCD8); radius card 18, panel 24 (restrained);
  type headlineMedium 30/36, body as shipped; density spacious
  (section spacing 24→32). Decoration down, discoverability same.
- **T3 Spectrum:** T1 ground; accent indigo #4F46E5 + violet
  #7C3AED gradient hero only; chain-accent allocation strip on
  token page/Positions (never Home chart); gain #157454 /
  loss #C02539; radius card 28; density shipped. Colour never
  sole status signal; safety surfaces sober.
- **T4 Midnight:** dark-first. PageDark #070B18, RaisedDark
  #10172B, SheetDark #18213C, HairlineDark #263356, dark primary
  #959DFF, onPrimary #0B1020; light = T1 retained; Night true
  black; default theme preference = Dark on first run (mechanism:
  theme-mode pref default, user can change; record it). Contrast
  proven in behaviour test (≥6.9:1 body).
- **T5 Blueprint:** tokens extracted from the authorised source
  into Theme.kt semantic roles (canvas/surface/elevated/primary/
  accent/text/positive/warning/danger) with licence recorded;
  no source + licence = T5 disabled, say so. Brand config separate
  from behaviour; HouseKit parameters from source, invariants kept.
- **T6 Portfolio:** T1 colours; density compact-professional:
  asset row min-height 64dp, section spacing 16, titleMedium
  17/24 for row titles, combined multichain value prominent,
  ≥6 rows visible with hero; actions never hidden, one coin list,
  no zero-collapse. Density floor: body ≥16sp still — compact
  means spacing, never tiny type (zoomed-out verdict).

HouseKit per variant: shape from radius grammar above, density
from variant, typography from §2 scale; meaning, enabled state,
blocker-labelled CTA, confirmation clarity and testTags invariant.
Golden/capture proof: Home + Send + Receive + More in Light/Dark/
Night before/after; DesignTokenTest updated to variant values in
the same commit, never left red.


---

### Any supplied template — intake to working wallet (2026-12-29)

The skill creates the wallet from **any template the owner supplies**:
Figma/design file, screenshots or idea images, HTML/CSS, a Compose or
other code kit, a zip, a token/theme export, or a written style brief.
T1-T6 are starting points when nothing is supplied; a supplied
template becomes a new variant (T7, T8, ...) through this intake,
never a rewrite and never a second wallet implementation.

**1. Inventory before editing.** List every supplied file/screen/
component/token with source and licence. Record what is present,
what is missing (states, themes, flows), and what contradicts the
invariants above. Licence unclear = pattern reference only (anatomy,
spacing, hierarchy); no copied art, brand, copy or code until rights
are recorded in `THIRD-PARTY-LICENSES.md`.

**2. Map, do not transplant.** Fill one mapping table before code:
supplied element -> Chameleonkit token (`Theme.kt` semantic role) or HouseKit
component -> screen/flow -> data field (name, type, required/optional,
default, limits, example). Values live in data/state; layout lives in
tokens/components; no hardcoded names, amounts or addresses. A
supplied element with no Chameleonkit equivalent is either a new HouseKit
option whose default keeps old output identical, or it is dropped
and recorded — never silently faked. A Chameleonkit flow the template lacks
keeps the shipped anatomy in the new tokens.

**3. Invariants win.** Custody, chains, signing, prices, error policy,
accessibility floors and every invariant above stay fixed whatever
the template shows. Template extras that imply unbuilt features
(sidebars, fake sections, decorative actions) are not built; the
nearest honest surface is used and the substitution recorded.

**4. Build order.** Baseline captures -> tokens (all themes) ->
HouseKit components -> screens in main-task order, one at a time ->
flows end to end. Smallest change, test after each, revert to the
last working state if a step breaks.

**5. Proof matrix.** Every template passes the same gate as T1-T6:
verify.sh, captures Light/Dark/Night at phone width, font/density
matrix, long names and huge amounts, empty/offline/provider-down
states, no blank gaps or raw placeholders, missing required field =
clear compile/test failure. Fresh-agent test: an agent with only this
skill plus the supplied template must reach the same mapping table
without guessing; every guess is a skill gap — fix the skill, retest.

**Done:** mapping table complete, invariants intact, proof matrix
green, licence recorded, variant added to the picker table above with
its starter prompt, backup of the previous skill state named.

**Intake clarifications (fresh-agent test, 2026-12-29):**
- Described but not in hand = inventory incomplete: extract exact
  values only from the supplied source; never invent a palette. Ask
  for the source, or map structure only and mark values OPEN.
- Light-only template: Light map from source; Dark derived by
  inverting semantic roles onto the T1 dark ground keeping the
  supplied accent hue; Night true black. Contrast proof decides.
  Default theme stays System unless the variant states otherwise.
- Supplied card radius replaces card only; chip/control/panel/sheet
  keep shipped grammar unless the source defines them.
- Nav destinations are invariant (Home/Send/Swap/Browser/More);
  a template restyles the nav, it does not re-pick destinations.
  Large width: centred column at ContentMaxWidth, no sidebar/panes.
- Attribution record goes in `THIRD-PARTY-LICENSES.md` and in-app
  Licences; exact wording from the licence text, never paraphrased.
- Spacing: shipped code scale wins; variant spacing is a density
  multiplier on it, not a second scale.
- Balance header fields: `balanceText`/`metaText` formatted strings,
  required, one line each; money stays integer base units in state.
- Owner supplying a template is material to map, not direction to
  break invariants; breaking one needs explicit owner words.
