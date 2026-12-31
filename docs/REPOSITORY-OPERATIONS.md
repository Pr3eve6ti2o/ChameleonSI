# Repository operations

Honest status of the repository-level items that code alone cannot
close. Each entry says what is in the tree, what still needs a
repository-settings or owner action, and what is deliberately not
claimed. Nothing here changes the wallet UI.

## Hosting the example web wallet (W-11, A-SC35)

The example wallet is published to GitHub Pages from the `gh-pages`
branch by `.github/workflows/publish.yml`, gated on green CI for the
exact commit and failing closed without payer-key secrets. GitHub
Pages is example hosting, not a production recommendation: its
terms are written for static sites, and anyone running a production
wallet should self-host the same static build (`apps/web`, `npm run
build`) on infrastructure they control. The owner accepted Pages
hosting for the example on 2026-12-26; that acceptance does not
make Pages a production recommendation, and no uptime, support or
terms-compliance guarantee for a production wallet on Pages is
claimed here (W-11).

Publishing from a branch means every published bundle is committed
to `gh-pages` history. The artifact-based alternative
(`actions/upload-pages-artifact` plus `actions/deploy-pages`) avoids
that bloat, but it only works after the repository Pages source is
switched from "Deploy from a branch" to "GitHub Actions" in
Settings → Pages. Switching the workflow before that settings change
would break publishing, so the migration is recorded here and not
half-applied: change the setting first, then replace the publish
job's worktree push with the artifact deploy, keeping the CI gate
and the `.nojekyll` / `404.html` behaviour.

## Branch protection on main (A-SC5)

Branch protection is a repository setting; it cannot be enabled
from a branch. The recommended setting for `main` is: require a
pull request before merging, require the CI status checks to pass,
require branches to be up to date before merging, and block force
pushes and deletions. Until the owner enables it in Settings →
Branches, this item stays open; direct pushes to `main` remain
possible for anyone with write access. Enabling it is the owner's
settings action, deliberately not done from a branch and not
claimed as done.

## Versions and releases (A-PR3)

There is no release or version-tag policy; that is an owner
decision, recorded here rather than silently invented. The version
numbers in the tree are per-component and are not expected to match
each other:

| Component | Source of truth | Meaning |
| --- | --- | --- |
| Repository root | `package.json` | Tooling/workspace version |
| Web wallet | `apps/web/package.json` | Web app version |
| Android wallet | `apps/android/version.properties` | `versionName` for humans, monotonic `versionCode` for installs |

A mismatch between rows is not by itself a defect. What must not
happen is two sources for the same component; the Android build
reads `version.properties` only. `docs/release-procedure.md`
describes the tagged-baseline procedure, with its full ceremony
deferred by owner decision; until the owner adopts a release/tag
policy, do not invent tags or call a version-file number a
release.

## Documentation branches and checks (A-PR5)

Documentation changes run the same CI as code. The docs gates are
internal link checking (`tools/check-links.py`), markdown lint over
the named document set, the manifest-claim check
(`scripts/check-doc-manifest.mjs`) and the llms.txt freshness check.
A docs-only branch that breaks one of these is a real failure, not
noise to bypass: fix the document or the gate's allow-list in the
same branch, and do not drop facts to make a check pass. A docs
branch that deletes or weakens a recorded fact to go green is
rejected on review even when every gate passes (A-PR5).

## Dependabot backlog (A-SC14)

`.github/dependabot.yml` groups minor and patch updates, caps open
pull requests per ecosystem, applies a release-age cooldown, and
labels its pull requests `dependencies`. The backlog itself is
cleared only by reviewing and merging or closing those pull
requests; configuration cannot do that, and this document does not
claim the backlog is empty.

## Large binaries (A-SC34)

Committed binaries (for example the Android wallet-core AAR and
WASM artefacts) make checkouts large, and history cannot be shrunk
without rewriting it. What the tree now enforces going forward:
`scripts/check-large-files.mjs` fails CI when a tracked file over
5 MiB is not on its explicit allow-list, so new large binaries need
a deliberate, reviewed exception instead of landing silently.

## Scheduled workflows (A-SC6)

`e2e-live.yml` and `security-audit.yml` run on weekly schedules
plus manual dispatch and never block a merge. A schedule in the
tree is not evidence of a run: until the Actions tab shows completed
runs for both, treat their coverage as unproven and check the first
scheduled runs after any change to them. Schedules in tree:
`e2e-live.yml` Sundays 06:23 UTC, `security-audit.yml` Thursdays
05:41 UTC, both also `workflow_dispatch`. First completed run of
each is the evidence that closes A-SC6; the cron lines alone do
not.

## Privacy, sanctions and Cyber Resilience Act (W-12)

There is no privacy policy, no sanctions screening and no Cyber
Resilience Act (CRA) conformity process for Bawa, and none is
claimed. These are owner/legal decisions; this section records the
current facts honestly instead of inventing a policy:

- **Privacy.** Bawa is self-custodial and ships no analytics or
  account system in the example wallets; keys and vault data stay
  on the user's device. That is not a privacy policy: the wallet
  still talks to third-party RPC, price, indexer and swap-quote
  providers, and each provider sees the requester's IP address and
  whatever addresses or amounts the request carries, under that
  provider's own terms. Anyone operating a hosted deployment for
  other people needs their own privacy policy naming those flows.
- **Sanctions.** No address screening, geoblocking or sanctions
  list checking is implemented in the wallet, the payment pages or
  the auto-sweep relayer. A hosted operator who needs screening
  must add it at their own layer; the self-custodial code does not
  perform it and does not claim to.
- **CRA.** No CRA conformity assessment, CE marking, vulnerability
  -handling process under the CRA, or EU declaration of conformity
  exists for this repository. `SECURITY.md` describes ordinary
  vulnerability reporting only; it is not a CRA process. Whether
  the CRA applies to a given distribution is a legal question for
  the distributor, recorded here as undecided, not answered.

## Chain logo licences (A-SC28)

`docs/CREDITS.md` records provenance for all 95 chain logos: 67
from Trust Wallet Assets under MIT, and 28 (22 DefiLlama, 5
CoinGecko, 1 Tatum) whose sources state no licence. Provenance is
not a licence grant: for those 28 the marks remain their owners',
no permission is claimed, and a rights-holder objection is
resolved by replacing or removing the named logo files under
`apps/web/src/assets/chains/` and updating the CREDITS table in
the same change. Do not describe the 28 as licensed, and do not
add new logos from a no-licence source without recording the same
provenance row.

## Named-chain request routing (A-BD11)

`scripts/classify-request.mjs` routes a bare named-chain request
to `multichain-extended-wallet` only when that profile covers
every named chain; otherwise it fails closed and names the
covering profile(s). Solana plus Sui, and bare Sui, therefore
fail closed naming `web-power-user`, because Sui coverage sits
only there. Widening Sui into the extended profile is an owner
decision (it changes what the builder guide promises to build);
until that decision, the fail-closed message is the honest
behaviour, not a bug to paper over by widening silently.

## Auto-sweep detection wording (N-AS-12)

The bundled relayer detects payments by balance polling; it does
not subscribe to the forwarder's `NativeReceived` log or to token
`Transfer` logs. `docs/AUTO-SWEEP.md` and
`tools/autosweep-relayer/README.md` state this explicitly (the
event exists for external indexers watching pre-deployed
forwarders). Any future doc or code comment claiming log-based
detection in the relayer is wrong until the relayer implements
it; grep for `NativeReceived` before repeating such a claim.
