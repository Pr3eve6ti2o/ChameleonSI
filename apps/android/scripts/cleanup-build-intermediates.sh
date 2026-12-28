#!/usr/bin/env bash
# trusthome063: bounded post-gate cleanup of THIS programme's
# own build intermediates only, so a gate cannot regrow the
# VM disk to 100% (26 Dec: 100%/188M during the 0.10.62 gate,
# ending 99%/1.5G; root cause = backups/AVDs/repos/packs are
# protected, intermediates + caches are the regrowth).
# Targets, all regenerable and owned by this build:
#   app/build, build, .gradle   (Gradle outputs in this tree)
#   ~/.gradle/caches            (dependency cache, ~635M;
#                                re-downloads on next gate)
#   ~/.m2/repository            (Robolectric runtime cache,
#                                ~335M; re-downloads on tests)
# Never repos, skills, templates, images, backups, AVDs, SDK.
# The deliverable APK must be copied out BEFORE running this
# (verify.sh attests it in app/build). Prints df before/after.
set -euo pipefail
cd "$(dirname "$0")/.."
case "$PWD" in
  */wallet-app) ;;
  *) echo "FAIL: refusing outside wallet-app: $PWD" >&2; exit 1 ;;
esac
echo "== cleanup-build-intermediates: before =="
df -h . | tail -1
du -sh app/build build .gradle \
  "$HOME/.gradle/caches" "$HOME/.m2/repository" 2>/dev/null || true
rm -rf app/build build .gradle \
  "$HOME/.gradle/caches" "$HOME/.m2/repository"
echo "== cleanup-build-intermediates: after =="
df -h . | tail -1
