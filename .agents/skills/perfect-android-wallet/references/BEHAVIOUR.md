# Behaviour rules — perfect-android-wallet

Real non-custodial wallet. (Owner txt mock/demo + safety section
ignored 28 Dec 2026: no DEMO label, no fake-only rule. Standing
invariants in AGENTS.md/SKILL.md remain: no embedded keys, seed
cannot leave the device, frozen four byte-identical, gated signing.)

- Money in integer base units; exact amounts; one format everywhere;
  tiny prices use subscript zero-count; no invented values.
- Balance/total honesty: priced subtotal named as such internally,
  unavailable named unavailable, cannot show blank/NaN/placeholder.
- One action updates every surface showing its result (unified
  family rows, token page, Activity one row per transaction).
- Input that cannot be used: clear message, nothing changes, no broadcast.
- Double tap cannot create two transactions (single-flight,
  typed outcomes, journal-before-broadcast where applicable).
- Every button can act, or can show an honest
  unavailable/no-provider state.
- Long names, huge amounts, empty lists render correctly at CE3
  geometry, font 1.3/2.0, small widths, dark/light/night.
- Errors cannot open raw exceptions/HTTP/hostnames; clean
  message + Retry; safety warnings intact, cannot be folded.
- News and Learn are separate columns; News = live sources,
  Learn = educational catalogue only. Content cannot move between them.
- Activity shows transactions only, one row per transaction.
- Create/Import and Open/Forgot are bottom-anchored, bounds-proven.

- Balances can be read from chain state and shown with the
  Activity history for the same account; where an indexer range
  is bounded, the bound can be named on the surface, and a
  balance figure cannot be invented to fill a bounded range.
- Dates and amounts can use one format per surface family
  everywhere; amount entry can accept valid decimal input and
  can show a clear message for empty, letter, negative or
  over-balance input, with no state change and no broadcast.
- Refresh can keep the current screen, account and entered
  draft, and can show updating or unavailable state in place;
  a refresh cannot move the user to another section.
- Swap current state: From/To header compact and unified, Buy
  and green circle removed from the header, only the chain
  selector pill can take the tap (bounded chain ripple), label
  and balance plain text; picker fixed to the chosen chain
  with no network-chips row; smart routing automatic with one
  compact route line, Details only (estimate fee, route, rate, impact, slippage on click); Fees & route and Relay display removed, Relay routing can still compete;
  shortcut row one row 25/50/75/MAX/slippage-percent.
- News can show live sources with search and reader; Learn can
  show the educational catalogue; each can keep its own label,
  toggle and content, and content cannot move between them.

## Do / cannot
- Can: smallest change that solves the item, one change at a
  time with a check after each, match existing code style and
  design tokens, return to the last working version from the
  named backup when a check cannot pass.
- Cannot: rewrite from scratch, change design, remove a
  feature, add a library, rename a field/file, or change a
  data format without owner direction; cannot invent files,
  functions, data or test results; cannot say done without
  having run the check; cannot remove a test to reach a pass.
- Can stop and ask when guide and code differ, when a fix
  needs a deletion or data-format change, or when a change
  cannot be tested in the current environment.
