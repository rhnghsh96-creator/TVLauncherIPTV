#!/bin/bash
# privacy-scan.sh [--history]
# Stops a push that would publish something personal. Checks every file git would push (and with --history, every
# file in every commit being pushed) for:
#   - the personal words in .git/privacy-words (names, home addresses; that list is never pushed itself),
#   - photos outside the app's own artwork, signing keys, adb keys, local.properties, people.local.gradle,
#   - an IPTV stream address with an account in it (/live/<user>/<pass>/), or a password in a URL.
# Exit 1 with the list of findings, 0 when clean. Installed as the pre-push hook (tools/install-hooks.sh).
set -u
cd "$(git rev-parse --show-toplevel)"
WORDS=.git/privacy-words
ALLOW=.git/privacy-allow
allowed() { if [ -f "$ALLOW" ]; then grep -v -E -f <(grep -v "^#" "$ALLOW" | grep -v "^$"); else cat; fi; }
found=0
say() { echo "  $*"; found=1; }

check_tree() {   # $1 = a commit, or "" for what's staged/tracked now
  local ref="$1" files hits
  if [ -n "$ref" ]; then files=$(git ls-tree -r --name-only "$ref"); else files=$(git ls-files -c -o --exclude-standard); fi
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    case "$f" in
      *.jks|*.keystore|*adbkey*|*local.properties|*people.local.gradle|*privacy-words) say "${ref:-now}: a private file: $f";;
      launcher/app/src/main/res/*) ;;   # the app's own artwork (icons, wallpapers) is checked by the words below only
      lgtv/icon.png|lgtv/largeIcon.png) ;;   # Stage for LG's app icons: the same Stage art as the launcher's
      *.jpg|*.jpeg|*.png|*.webp|*.heic)
        case "$f" in docs/screens/*|docs/*.png|docs/*.jpg) ;; *) say "${ref:-now}: a photo outside the app's artwork: $f";; esac;;
    esac
  done <<< "$files"
  if [ -f "$WORDS" ]; then
    local pat; pat=$(grep -v '^#' "$WORDS" | grep -v '^$' | paste -sd'|' -)
    if [ -n "$pat" ]; then
      if [ -n "$ref" ]; then
        hits=$(git grep -I -i -w -n -E "$pat" "$ref" -- . 2>/dev/null | allowed)
        [ -n "$hits" ] && { echo "$hits" | head -40 | sed 's/^/  /'; found=1; }
        hits=$(git ls-tree -r --name-only "$ref" | grep -i -E "(^|[/_.-])($pat)([/_.-]|$)")
        [ -n "$hits" ] && { echo "$hits" | sed "s/^/  ${ref}: a file named after someone: /"; found=1; }
      else
        hits=$(git grep --untracked -I -i -w -n -E "$pat" -- . 2>/dev/null | allowed)
        [ -n "$hits" ] && { echo "$hits" | head -60 | sed 's/^/  /'; found=1; }
        hits=$(git ls-files -c -o --exclude-standard | grep -i -E "(^|[/_.-])($pat)([/_.-]|$)")
        [ -n "$hits" ] && { echo "$hits" | sed 's/^/  a file named after someone: /'; found=1; }
      fi
    fi
  else
    say "no $WORDS on this Mac: can't check for personal words, so nothing is pushed"
  fi
  # An IPTV address with its account, or a password in a link.
  local g=(git grep -I -n -E '/(live|movie|series)/[A-Za-z0-9._-]{3,}/[A-Za-z0-9._-]{3,}/[0-9]+|[?&](username|password)=[^&<"[:space:]{}$]{3,}')
  if [ -n "$ref" ]; then g+=("$ref"); else g+=(--untracked); fi
  hits=$("${g[@]}" -- . ':!tools/privacy-scan.sh' ':!*Test.java' 2>/dev/null)
  [ -n "$hits" ] && { echo "$hits" | head -20 | sed 's/^/  account-like: /'; found=1; }
}

echo "Privacy scan: what would be pushed"
check_tree ""
if [ "${1:-}" = "--history" ]; then
  for c in $(git rev-list "${2:-HEAD}"); do check_tree "$c"; done
fi
if [ "$found" = 1 ]; then echo "Stopped: personal items above would be published."; exit 1; fi
echo "Clean."
