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
build`) on infrastructure they control.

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
possible for anyone with write access.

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
reads `version.properties` only.

## Documentation branches and checks (A-PR5)

Documentation changes run the same CI as code. The docs gates are
internal link checking (`tools/check-links.py`), markdown lint over
the named document set, the manifest-claim check
(`scripts/check-doc-manifest.mjs`) and the llms.txt freshness check.
A docs-only branch that breaks one of these is a real failure, not
noise to bypass: fix the document or the gate's allow-list in the
same branch, and do not drop facts to make a check pass.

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
scheduled runs after any change to them.
