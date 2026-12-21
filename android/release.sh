#!/usr/bin/env bash
# Publishes a version from macOS or Linux; release.ps1 does the same on Windows. This script tags the commit;
# GitHub Actions (.github/workflows/release.yml) then builds and signs the prod APK from that tag, attests where it
# came from and publishes it as a GitHub release in the repository set by uaaw.updateRepo (gradle.properties).
# Phones running the app pick it up.
#
#   ./release.sh --notes "What changed"             # test, tag, push the tag, wait for the release
#   ./release.sh --notes "..." --dry-run            # test and build here with the local key, publish nothing
#
# Before a release: raise versionCode and versionName in app/build.gradle, commit and push.
# Needs: a JDK (JAVA_HOME or java on the PATH), the Android SDK (ANDROID_HOME or local.properties), gh logged in,
# and once the "release" environment on GitHub (release-secrets.ps1). --dry-run also needs the signing key in
# ~/.uaalertwidget-signing/ and app/google-services.json.
set -euo pipefail
cd "$(dirname "$0")"

die() { echo "error: $*" >&2; exit 1; }
usage() {
    echo 'Usage: ./release.sh --notes "What changed"     test, tag, push the tag, wait for the release'
    echo '       ./release.sh --notes "..." --dry-run    test and build here with the local key, publish nothing'
}
sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }

notes=''
have_notes=false
dry_run=false
while [ $# -gt 0 ]; do
    case "$1" in
        --notes) [ $# -ge 2 ] || die "--notes needs the text, in quotes"; notes=$2; have_notes=true; shift ;;
        --dry-run) dry_run=true ;;
        -h | --help) usage; exit 0 ;;
        *) usage >&2; die "unknown argument: $1" ;;
    esac
    shift
done
# Trim the notes as a whole; the tag keeps the lines inside as written.
notes="${notes#"${notes%%[![:space:]]*}"}"
notes="${notes%"${notes##*[![:space:]]}"}"
$have_notes && [ -n "$notes" ] || { usage >&2; die "--notes is required: what changed in this version"; }

code=$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]+([0-9]+).*/\1/p' app/build.gradle | head -n1)
name=$(sed -nE "s/^[[:space:]]*versionName[[:space:]]+'([^']+)'.*/\1/p" app/build.gradle | head -n1)
repo=$(sed -nE 's/^uaaw\.updateRepo=(.+)$/\1/p' gradle.properties | head -n1 | tr -d '[:space:]')
[ -n "$code" ] && [ -n "$name" ] || die "versionCode or versionName not found in app/build.gradle"
[ -n "$repo" ] || die "uaaw.updateRepo not found in gradle.properties"
tag="v$name"

if $dry_run; then
    [ -f "$HOME/.uaalertwidget-signing/keystore.properties" ] || die "Release signing key not found in $HOME/.uaalertwidget-signing"
    [ -f app/google-services.json ] || die "app/google-services.json missing: the release would have no push notifications (see README, Push server)"
    ./gradlew testProdReleaseUnitTest assembleProdRelease --console=plain -q || die "Tests or build failed"
    apk=app/build/outputs/apk/prod/release/app-prod-release.apk
    mkdir -p ../dist
    out="../dist/UAAlertsWidget-$name-$code.apk"
    cp -f "$apk" "$out"
    echo "Built $out (version $name, code $code, commit $(git rev-parse HEAD))"
    echo "SHA-256 $(sha256 "$out")"
    echo "Dry run: a real release is built by GitHub from tag $tag, so its APK and hash will differ"
    exit 0
fi

# A release must match a commit that is on GitHub, and each version goes out once.
[ -z "$(git status --porcelain)" ] || die "Uncommitted changes: commit them first, so the release matches the code"
[ -z "$(git tag --list "$tag")" ] || die "Tag $tag already exists: raise versionName and versionCode in app/build.gradle"
if gh release view "$tag" --repo "$repo" >/dev/null 2>&1; then die "Release $tag already exists in $repo"; fi
git fetch --quiet origin
[ -n "$(git branch -r --contains HEAD)" ] || die "This commit is not on GitHub yet: push its branch first"

# Quick check here, so a failing test does not cost a pushed tag.
./gradlew testProdReleaseUnitTest --console=plain -q || die "Tests failed"

# The tag's message is the release title and notes; the workflow adds the commit, the APK's SHA-256 and the certificate.
msg=$(mktemp "${TMPDIR:-/tmp}/uaaw-tag-XXXXXX")
printf 'UA Alerts Widget %s\n\n%s\n' "$name" "$notes" > "$msg"
if ! git tag -a "$tag" -F "$msg" --cleanup=whitespace; then rm -f "$msg"; die "Tagging failed"; fi
rm -f "$msg"
git push origin "$tag" || die "Pushing tag $tag failed"
echo "Pushed $tag. GitHub now builds, signs, attests and publishes it."

run=''
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    sleep 3
    run=$(gh run list --repo "$repo" --workflow release.yml --branch "$tag" --limit 1 \
        --json databaseId --jq '.[0].databaseId // empty' 2>/dev/null || true)
    [ -z "$run" ] || break
done
if [ -z "$run" ]; then echo "Follow it at https://github.com/$repo/actions/workflows/release.yml"; exit 0; fi
gh run watch "$run" --repo "$repo" --exit-status || die "The release build failed: https://github.com/$repo/actions/runs/$run
If it was a passing problem, re-run the job there. Otherwise fix it, delete the tag (git push origin :refs/tags/$tag; git tag -d $tag) and run this script again."
echo "Published https://github.com/$repo/releases/tag/$tag"
