# captcha/

> **Licence boundary — read first.** Nothing in this folder is
> covered by the repository's root MIT licence. The vendored code
> is third-party copyleft material: trawl under AGPL-3.0, YTDLnis
> and Super Video Downloader under GPL-3.0, and the FuckCaptcha
> field guides under CC0 1.0 (full texts in `licenses/` and
> `guides/fuckcaptcha/LICENSE`; credits and pinned upstream
> commits below and in `../THIRD-PARTY-NOTICES`). Copying,
> modifying or redistributing anything from this folder means
> complying with those licences, including their source and
> notice obligations — the MIT terms that cover the rest of ChameleonSI
> do not apply here. This folder is not Chameleonkit code and not part of the web or
> Android wallet: nothing in `apps/` imports it, and
> `tests/captcha-boundary.test.mjs` plus
> `scripts/check-captcha-licences.mjs` and
> `scripts/check-captcha-vendor-pins.mjs` gate that separation
> mechanically. It is kept in the repository on the owner's
> explicit instruction; removing it or splitting it into its own
> repository is the owner's decision. If you fork ChameleonSI and do not
> want copyleft material in your tree, delete this folder — the
> wallets build and run without it.

A captcha challenge-solving toolkit: reference code plus a working
runner that completes (or bypasses) the challenge and returns the page
to a usable state. The runner only targets sites the operator owns or
has permission to test — the target is set with `CAPTCHA_URL` and must
also be allowlisted by origin with `CAPTCHA_ALLOWLIST` (DA-158); with
no allowlist it refuses every target.

The vendored files are third-party code, copied with their licences
and credits below. They are reference material and a runnable experiment —
not ChameleonSI code, and not a claim that any particular site's challenge is solved.
Most are verbatim upstream, but 18 of the 32 vendored code files were
edited in this repository after the 2026-11-17 import, so the set as a
whole is not verbatim. The best-known edit is
`vendors/trawl/packages/tiers/src/solvers/cloudflareCapture.ts`, which
carries a DA-158 security removal — the token-injection `deliver` method was
deleted. Every edited file is named in the modified-files list under
Credits below and carries a dated modification header of its own.

## Running it

```sh
cd captcha
npm install
npm run live-challenge
# Env: CAPTCHA_URL, CAPTCHA_ALLOWLIST, CAPTCHA_PROXY (empty = direct egress), CAPTCHA_TIMEOUT_MS
```

Set `CAPTCHA_URL` to the page that shows a captcha, and `CAPTCHA_ALLOWLIST`
to the origins the runner may target (comma-separated, exact origin match,
e.g. `CAPTCHA_ALLOWLIST=https://example.com`). Also set `CAPTCHA_OWNERSHIP_ATTESTATION` to the exact sentence `I own or have permission to test https://example.com` for the target origin. All three are required — the
runner has no default target, refuses to run without a URL, and refuses any
target whose origin is not allowlisted (DA-158). The TronScan Approval tab
(`https://tronscan.org/#/tokenapproval`) is the worked example in the section
below — a record of a past experiment, not a standing permission: running it
again requires the operator to allowlist `https://tronscan.org` deliberately.

The runner is read-only: it only interacts with the captcha challenge
itself; it never submits forms or clicks page action buttons, and never
signs or sends a transaction. It writes
`run-captcha-check/captcha-result.json` +
`run-captcha-check/captcha-result.png`.

## How it can work

Two approaches, from the two Android apps:

1. **Browser-automation solvers (trawl, TypeScript).** A real browser
   (patchright / Playwright fork + headless Chromium) loads the target page.
   `CloudflareCapture` hooks `window.turnstile.render` and captures the
   challenge parameters (sitekey, action, cData, page data) for observation.
   The token-injection step was removed (DA-158): nothing in this repo
   injects a token into a page. `challengeWait`
   (`waitForChallengeResolution`) polls the page title, clicks the Turnstile
   widget (shadow DOM, frame DOM, page coordinates, keyboard fallback) and
   watches for the `cf_clearance` cookie. The shadow-DOM leg of that click
   loop is dead in this repo: it needs pool.ts's shadowRootUnl patch and
   Camoufox forceScopeAccess, neither of which is vendored, and the runner
   uses patchright Chromium — so strategy A silently no-ops and the loop
   falls through to frame/coords/keyboard (DA-168). `turnstile` (`solveTurnstile`)
   polls for the `cf-turnstile-response` token. This is what
   `run-captcha-check/` runs.
2. **WebView cookie reuse (YTDLnis / Super Video Downloader, Android).**
   A human logs in / solves the challenge inside the app's WebView
   (`WebViewActivity`), the app reads the WebView cookie store
   (`CookieViewModel`) and exports the cookies, and the downloader reuses
   them in its own HTTP requests (`CookieUtils`). Same idea in a desktop
   browser: solve once as a human, keep the `cf_clearance` cookie, reuse the
   session. These files are Android-only and cannot run here; they are kept
   as the reference implementation of the technique.

## Status and limits

The solvers only help when the site serves an interactive Turnstile
challenge. They cannot bypass a flat IP block page: when Cloudflare decides
on IP + fingerprint alone, no solver loop gets a challenge to solve. What
changes that outcome is a different egress IP (the trawl docs note
non-interactive solving wants a residential IP and a non-automation
fingerprint) or a human solving the challenge in a real browser.

## Worked example: TronScan Approval-tab check (audit pointer P22)

The runner was first run against the TronScan Approval tab
(`https://tronscan.org/#/tokenapproval`). It works as code: it launches
headless Chromium, installs the trawl capture hook, loads the page and runs
the challenge loop. It does **not** clear Cloudflare from this network.

Live runs (patchright 1.64.3, headless shell, proxy egress), both with the
same result (verified first-hand, 2026-11-17):

- 2026-11-17 09:26–09:28 UTC, 90 s challenge budget: block page, Ray ID
  `a5bdb1e51c6176d0`, egress IP `104.29.197.209`; solver loop ran its keyboard
  fallback 28 times, then timed out.
- 2026-11-17 09:41–09:42 UTC, 30 s challenge budget, from the final
  repo-layout runner: block page again, Ray ID `a5bdc791385669dc`, egress IP
  `104.29.194.190`; 10 keyboard attempts, then timed out.

Both runs: no `cf_clearance` cookie, no Approval-tab UI. The two different
egress IPs getting the same flat block page means it is not one bad IP — the
datacenter egress class is blocked. Evidence: the run's
`run-captcha-check/captcha-result.json` and
`run-captcha-check/captcha-result.png` (renamed from their original `tronscan-result.*` names when the tool was generalised; the rename changed no bytes, and the file is the record of the 2026-11-17 TronScan run. It predates the current runner: the `approvalUI` field the current runner never writes was removed from the record 2026-12-02 (fix-audit-3 Lane G), so it is not a sample of current output — DA-167).

P22 stays blocked from here. Its live options remain: retry on
`tronscan.io`, or leave the rendered-UI finding UNVERIFIABLE.

## Contents

- `vendors/trawl/` — Cloudflare/Turnstile solvers from trawl (`dev` branch).
  `solvers/cloudflareCapture.ts`, `solvers/turnstile.ts`,
  `utils/challengeWait.ts`, plus the two utils the solvers import
  (`utils/detect.ts`, `utils/deadline.ts`) and `utils/anubis.ts` (imported by
  `detect.ts`). Needs `patchright` + `linkedom` at runtime (see
  `package.json`).
- `vendors/ytdlnis/` — WebView login + cookie export from YTDLnis (`main`).
  `ui/more/cookies/` (WebViewActivity, incognito variant, CookiesFragment),
  `database/viewmodel/CookieViewModel.kt`, `core/RuntimeManager.kt`,
  `core/packages/` (Python, NodeJS, Deno, QuickJS, FFmpeg, Aria2c, base),
  `assets/yt_dlp_plugins/` (yt-dlp postprocessor plugins).
  Note (DA-164): `core/packages/` downloads runtime APKs and yt-dlp updates from GitHub releases with no checksum or signature verification anywhere in this vendored code — the package manager's signature check is the only backstop, and only if the install goes through it. None of it runs in ChameleonSI; do not copy this download path into product code. (`updateYTDL` delegates to `YTDLUpdater`, which is not vendored in this tree, so its verification behaviour cannot be inspected here.)
- `vendors/super-video-downloader/` — WebView challenge handling from Super
  Video Downloader (`master`). `ui/main/home/browser/` (CustomWebViewClient,
  BrowserFragment, CustomWebChromeClient, `webTab/`), `ui/component/widget/`
  (NestedWebView), `util/CookieUtils.kt`.
- `run-captcha-check/` — the general runner (`test-captcha.ts`, dependencies in `package.json`)
  and the evidence from the 2026-11-17 TronScan worked example.
- `licenses/` — full licence texts for the vendored code.
- `guides/fuckcaptcha/` — field guides to 37 CAPTCHA types from FuckCaptcha (referred to as @fcukcaptcha) by @vsmutok (see the Field guides section below).

## Credits

- **trawl** — https://github.com/germondai/trawl (`dev` branch,
  pinned commit `38e4b21de1061ea531cf711fec5efa5ac46ef9ee`,
  `packages/tiers/src/solvers/` + `packages/tiers/src/utils/`).
  Licence: **GNU Affero General Public Licence v3.0** (see
  `licenses/AGPL-3.0-TRAWL.txt`).
- **YTDLnis** — https://github.com/deniscerri/ytdlnis (`main` branch,
  pinned commit `e315a527dda03a681e298359dc8e67716cf26f42`).
  Licence: **GNU General Public Licence v3.0** (see
  `licenses/GPL-3.0-YTDLNIS.txt`).
- **Super Video Downloader** — https://github.com/alexch33/super-video-downloader
  (`master` branch; no single upstream commit matches both
  unmodified files — the set as imported is mixed-vintage, see
  `vendors-manifest.json`). Licence: **GNU General Public Licence v3.0** (see
  `licenses/GPL-3.0-SVD.txt`).

- **FuckCaptcha** (referred to as @fcukcaptcha) — https://github.com/vsmutok/FuckCaptcha (commit `410c4cabfc5f8c624cfec0dcf8df51d11ca008f4`). Field guides to 37 CAPTCHA types, imported as documentation under `guides/fuckcaptcha/`. Licence: **CC0 1.0 Universal** (see `guides/fuckcaptcha/LICENSE`).

The three vendored codebases are copyleft licences. The vendored files carry no
upstream licence headers; the licence texts are reproduced in `licenses/`.
ChameleonSI itself is MIT-licensed; this folder is third-party material kept separate
under its own licences, included on the owner's explicit instruction.

Every vendored file (the 32 code files and the field guides) is
pinned by SHA-256 in `vendors-manifest.json`, with the upstream
commit evidence per set; `scripts/check-captcha-vendor-pins.mjs`
fails in CI on any drift, addition or removal until the manifest
is updated in the same change (A-SC21).

Modified files: 18 of the 32 vendored code files differ from the
2026-11-17 import and are not verbatim upstream. Each carries a dated
modification header naming its upstream and licence; the other 14
vendored code files are unedited copies. The modified files are:

- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/ui/main/home/browser/BrowserFragment.kt`
- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/ui/main/home/browser/CustomWebChromeClient.kt`
- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/ui/main/home/browser/CustomWebViewClient.kt`
- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/ui/main/home/browser/webTab/WebTab.kt`
- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/ui/main/home/browser/webTab/WebTabFactory.kt`
- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/ui/main/home/browser/webTab/WebTabFragment.kt`
- `vendors/super-video-downloader/app/src/main/java/com/myAllVideoBrowser/util/CookieUtils.kt`
- `vendors/trawl/packages/tiers/src/solvers/cloudflareCapture.ts`
- `vendors/trawl/packages/tiers/src/utils/challengeWait.ts`
- `vendors/trawl/packages/tiers/src/utils/detect.ts`
- `vendors/ytdlnis/app/src/main/assets/yt_dlp_plugins/burnsubs/yt_dlp_plugins/postprocessor/burnsubs.py`
- `vendors/ytdlnis/app/src/main/assets/yt_dlp_plugins/compatiblerecoder/yt_dlp_plugins/postprocessor/compatiblerecoder.py`
- `vendors/ytdlnis/app/src/main/assets/yt_dlp_plugins/lyrics/yt_dlp_plugins/postprocessor/lyrics.py`
- `vendors/ytdlnis/app/src/main/assets/yt_dlp_plugins/sectionmerge/yt_dlp_plugins/postprocessor/sectionmerge.py`
- `vendors/ytdlnis/app/src/main/java/com/deniscerri/ytdl/core/RuntimeManager.kt`
- `vendors/ytdlnis/app/src/main/java/com/deniscerri/ytdl/core/packages/PackageBase.kt`
- `vendors/ytdlnis/app/src/main/java/com/deniscerri/ytdl/database/viewmodel/CookieViewModel.kt`
- `vendors/ytdlnis/app/src/main/java/com/deniscerri/ytdl/ui/more/cookies/WebViewActivity.kt`

## Notes and limits

- The SVD and YTDLnis files are fragments of their apps: they import their
  own ViewModels, resources, database entities and helper classes
  (e.g. `WebTabFragment` alone has 35 own-app imports) and do not compile
  standalone. They are reference code, not a drop-in module.
- ChameleonSI `main` has an Android app tree (`apps/android`); the Kotlin files here
  are not wired into it. The runnable part of this folder is the TypeScript
  runner only.
- The first YTDLnis location given (`deniscerri/ytdl`) does not exist
  (404); the correct repo is `deniscerri/ytdlnis`.

## Field guides: FuckCaptcha

`guides/fuckcaptcha/` holds the 39 guide files from FuckCaptcha (referred to as @fcukcaptcha) by @vsmutok — 37 type guides (one per CAPTCHA type), plus a solvers guide and a resources list. They are documentation, copied verbatim — with one exception to the 'no code' reading: `captchas/arcaptcha.md` embeds a complete, runnable ~90-line Python solver (Patchright + PuzzleCaptchaSolver, lines 62–126) as part of that verbatim guide, so code WAS imported with it (DA-163). Licence: CC0 1.0 Universal (see `guides/fuckcaptcha/LICENSE`). The guides' 38 header SVGs are vendored in this copy at `guides/assets/images/captchas/` (2026-12-02, fix-audit-3 Lane F, audit-redo finding 1H-F11) and render from this copy; see the README in `guides/fuckcaptcha/` for details.

## Authorised use only

The guides in `guides/fuckcaptcha/` are operational bypass playbooks for named third parties' anti-bot systems — including Binance's login CAPTCHA and five enterprise bot-management vendors (Akamai, DataDome, Human, Imperva, Kasada) — plus generic family guides (text-OCR, GeeTest, hCaptcha, slider, VK PoW). They are research material, shipped for education and authorised research only (the framing in `guides/fuckcaptcha/README.md`), not for evading protections on services without permission. The runner is bound by the same rule in code: since DA-158 it refuses every target whose origin is not on `CAPTCHA_ALLOWLIST`, which the operator sets deliberately per run for origins they own or have permission to test. Removing the guides entirely is an owner decision (DA-162/DA-174) — this section records the guardrail, it does not remove the material.
