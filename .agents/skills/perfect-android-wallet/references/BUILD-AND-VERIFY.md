# Build, run, verify — perfect-android-wallet

- Tree: `~/workspace/wallet-app` (local), `~/wallet-app` on VM
  nice-vale (nyc region: boxd exec needs `--region nyc`).
- Version: `version.properties` only (versionCode monotonic,
  versionName semver). Bump every shipped build.
- Gate: `bash scripts/verify.sh` on VM (frozen four, secret scan,
  unit, lint, assemble, cert pin 94e4f7ab, zipalign). No delivery
  without gate PASS + counts quoted.
- Install: universal APK on emulator-5556 (CE3 1080x2400/420dpi),
  disposable user for tours, screenshot toggle disposable-only,
  owner profile restored, disposable deleted.
- Captures pixel-checked non-black; hierarchy bounds asserted for
  layout claims (one-row, bottom-anchor, no-chips).
- Monkey 600 seed 42, FATAL/ANR/CRASH 0.
- APK: clean name `Chameleonkit-Wallet-<version>.apk`, size + SHA-256,
  local = VM hash. Report + ledger in a dated batch folder.
- Phone verdict (OnePlus CE3) is acceptance; emulator is not.

## Definition of done
Baseline still works; gate PASS with counts; install + visible
tour + monkey proven; captures show the asked change; honest
remains named in the same message; backup/restore path known;
skill + guide updated, both skill copies identical.

- Version source: `version.properties` can be read first; the
  skill addendum can be updated in the same batch as a bump.
- Skill check: `python3 scripts/check_skill.py` can run from
  either skill copy; it can check every skill file, required
  markers, placeholders in Markdown files, the version
  citation, and both copies as an identical full tree. It
  cannot check on-chain balances; balance honesty can be
  checked by unit tests, gate and live tour.
- Frozen four names and hashes can be read in
  `apps/android/scripts/verify.sh` stage 0.

## Test checklist
- Templates/components with normal, empty and extreme data
  (long names, huge amounts, zero and unavailable values).
- Every screen and flow at CE3 geometry, plus small width,
  font 1.3/2.0, Light/Dark/Night; hierarchy bounds can prove
  one-row, bottom-anchor, bounded-ripple and no-chips claims.
- Baseline comparison: version/code, unit tally, frozen-four
  hashes and named remains recorded before, compared after.
- Fresh-agent check: an agent with only the skill can state
  current version, Swap header/routing/shortcut rules, News
  and Learn separation, template choice, backup/restore,
  build/verify steps and definition of done; any item it
  cannot state can be added to the skill and checked again.
