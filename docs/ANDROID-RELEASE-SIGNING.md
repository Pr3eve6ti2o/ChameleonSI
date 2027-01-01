# Android release signing — owner-held key plan

Status: first release-signed APK ships as 0.10.89 (versionCode 111) on
GitHub Releases, built unsigned by `.github/workflows/release-apk.yml`
and signed locally. The release key is owner-held outside this repository;
no key or password is in this tree. Any
`Chameleonkit-Wallet-0.10.88.apk` in circulation remains a
**test-only debug build**.

Release signing certificate SHA-256 fingerprint:

`24:D6:47:09:9E:88:A4:81:CB:A4:F7:A2:F5:19:3C:00:21:E4:B0:C7:75:E5:9D:6D:70:71:57:5F:D9:67:8D:43`

## Why

Android only installs an update over an existing app when the new APK is
signed with the same key as the installed one. Debug builds sign with
the build machine's standard local AGP debug key, kept outside this
tree; there is no in-tree keystore and no pinned debug identity. (A
debug keystore was formerly committed in the tree; it has been
removed, its key must be treated as public/compromised, and
`apps/android/scripts/verify.sh` fails attestation if an APK signed
with that retired certificate is presented for delivery.) A debug
signature proves nothing about who built the APK, debug builds are
debuggable, and debug APKs from different machines are not
update-compatible with each other. A debug build must never be
presented as a release, and no debug APK is shipped from this repo.

The release build type already has no signing config by design:
`assembleRelease` produces an unsigned APK for the owner to sign with a
key only the owner holds.

## Step 1 — owner generates the release key (once, offline)

Run on the owner's own machine, never in CI and never in this repo:

```sh
keytool -genkeypair -v \
  -keystore chameleonkit-release.jks \
  -alias chameleonkit-release \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storetype PKCS12
```

Use a long, unique password from a password manager. The certificate
name fields are public in every signed APK; use a project name, not
personal details the owner does not want published.

## Step 2 — storage and backup

- Keep `chameleonkit-release.jks` outside any git repository. `*.jks`,
  `*.keystore` and `key.properties` are gitignored in
  `apps/android/.gitignore` with no exceptions, and
  `apps/android/scripts/verify.sh` stage 0 fails if any keystore file
  is present in `apps/android/`; the file should never be copied into
  the tree at all.
- Losing this key means no update can ever be installed over the
  release app; users would have to uninstall and reinstall, losing
  app data. Keep at least two encrypted backups in separate places
  (for example an encrypted drive and a password-manager attachment),
  and record the keystore password and alias with them.
- Never send the keystore or its password through chat, email or an
  issue tracker.

## Step 3 — record the public fingerprint

The certificate fingerprint is public and is how users verify a
download is genuine:

```sh
keytool -list -v -keystore chameleonkit-release.jks -alias chameleonkit-release
```

Publish the SHA-256 fingerprint in this file and in
`apps/android/README.md` when the first release ships. Anyone can then
check an APK with:

```sh
apksigner verify --print-certs Chameleonkit-Wallet-<version>.apk
```

## Step 4 — build and sign a release

1. Bump `versionCode` and `versionName` together in
   `apps/android/version.properties`; never reuse a versionCode.
2. Run the full gate: `bash scripts/verify.sh` in `apps/android`
   (unit tests, lint, assemble, certificate attestation).
3. Build the unsigned release: `./gradlew :app:assembleRelease`.
4. Sign and align the arm64 APK with the owner key (`apksigner sign`
   after `zipalign`), or point a local, uncommitted
   `keystore.properties` at the keystore and let Gradle sign. Either
   way the keystore path and passwords stay on the owner's machine.
5. Verify before publishing: `apksigner verify --print-certs` shows
   the Step 3 fingerprint, `aapt2 dump badging` shows
   `com.chameleonsi.wallet` with the new version, and the APK is not
   debuggable (`android:debuggable` absent/false).
6. Install on a real device, create/import a throwaway wallet, and
   confirm send/receive screens work before announcing.

## Step 5 — optional CI signing

Only if the owner wants CI-built releases: store the keystore as a
base64 GitHub Actions secret plus password secrets, decode it in the
release job only, and delete it in the same job. This trades safety
for convenience — anyone who can change workflows could exfiltrate the
key — so local signing (Step 4) is the recommended default. Debug CI
builds keep using each machine's local debug key and are never releases.

## Step 6 — migration for current testers

The first release-signed APK cannot update the debug-signed install
(different key). Testers must:

1. Back up their recovery phrase first — uninstalling deletes app
   data, including the vault.
2. Uninstall the test build.
3. Install the release APK and import the phrase.

Say this plainly in the release notes. After that, every release
signed with the same owner key updates in place.

## Interim labelling (until Step 4 ships)

- `apps/android/README.md` labels `Chameleonkit-Wallet-0.10.88.apk` test-only,
  debug-signed, not a release.
- Do not rebuild or redistribute a debug APK as a newer version.
  Android source fixes land in main; they reach users only in the
  first owner-signed release.
