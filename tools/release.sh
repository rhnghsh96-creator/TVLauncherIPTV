#!/bin/bash
# release.sh <path-to-public-apk>      publishes it as a PRE-release: only TVs with "Early updates" on take it
# release.sh --promote <tag>           after a few days on that TV, makes it the release every TV takes
# Publishes a verified public build as a GitHub release: tvhome.apk plus tvhome.json (versionCode, size,
# SHA-256), which the app's updater reads. Refuses a build that isn't the public one, that carries a personal
# photo, or whose key differs from the one the TVs have. Run only after the build was checked on a TV.
set -euo pipefail
if [ "${1:-}" = "--promote" ]; then
  gh release edit "$2" --prerelease=false --latest
  echo "promoted $2: every TV takes it at its next daily check"; exit 0
fi
APK="$1"
cd "$(git rev-parse --show-toplevel)"
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; BT=$(ls -d /opt/homebrew/share/android-commandlinetools/build-tools/* | sort -V | tail -1)
badging=$("$BT/aapt2" dump badging "$APK")
pkg=$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$badging")
code=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")
name=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$badging")
[ "$pkg" = com.gathin.tvhome ] || { echo "not the launcher: $pkg"; exit 1; }
case "$name" in *-*) echo "a personal build ($name): only the public build is released"; exit 1;; esac
# The build says whose it is in its manifest (a family build's version looks like the public one's).
whoami=$("$BT/aapt2" dump xmltree "$APK" --file AndroidManifest.xml | grep -A2 'tvhome.who' | sed -n 's/.*android:value(0x[0-9a-f]*)="\([^"]*\)".*/\1/p' | head -1)
[ "$whoami" = public ] || { echo "this is the '$whoami' build: only the public build is released"; exit 1; }
# Nothing personal inside the APK either: its texts and resource names against the same word list.
pat=$(grep -v '^#' .git/privacy-words | grep -v '^$' | paste -sd'|' -)
if unzip -p "$APK" 'classes*.dex' resources.arsc | LC_ALL=C strings -n 4 | grep -i -w -E "$pat" | grep -v -E -f <(grep -v '^#' .git/privacy-allow) | head -5 | grep .; then
  echo "the APK holds a personal word (above)"; exit 1; fi
if unzip -l "$APK" | grep -i -E 'profile_[a-z]+\.(jpg|webp|png)'; then echo "carries a profile photo"; exit 1; fi
cert=$("$BT/apksigner" verify --print-certs "$APK" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)
want=$(cat .git/release-cert 2>/dev/null || true)
[ -n "$want" ] && [ "$cert" = "$want" ] || { echo "signing key $cert isn't the TVs' key ($want)"; exit 1; }
bash tools/privacy-scan.sh
last=$(gh release list --limit 1 --json tagName --jq '.[0].tagName' 2>/dev/null || true)
if [ -n "$last" ]; then
  lastcode=$(gh release download "$last" -p tvhome.json -O - 2>/dev/null | sed -n 's/.*"versionCode": *\([0-9]*\).*/\1/p')
  [ -z "$lastcode" ] || [ "$code" -gt "$lastcode" ] || { echo "version $code isn't above the last release's $lastcode"; exit 1; }
fi
[ "$code" -lt 2100000000 ] || { echo "version code too large"; exit 1; }
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT; cp "$APK" "$out/tvhome.apk"
sha=$(shasum -a 256 "$out/tvhome.apk" | cut -d' ' -f1); size=$(stat -f%z "$out/tvhome.apk")
printf '{"versionCode": %s, "versionName": "%s", "size": %s, "sha256": "%s"}\n' "$code" "$name" "$size" "$sha" > "$out/tvhome.json"
tag="v${name#3.}"
notes=$(awk 'NR>1 && /^## /{n++} n==1' CHANGELOG.md)
gh release create "$tag" "$out/tvhome.apk" "$out/tvhome.json" --title "${name#3.}" --notes "$notes" --prerelease
echo "pre-released $tag ($code): early-update TVs only. Promote with: tools/release.sh --promote $tag"
