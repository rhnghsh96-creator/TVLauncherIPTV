#!/usr/bin/env bash
# One command to put this home screen (with the IPTV player inside it) on a Fire TV.
#
#   ./install.sh 192.168.1.50                      install or update (the newest release from GitHub)
#   ./install.sh 192.168.1.50 --build              build this folder and install that instead
#   ./install.sh 192.168.1.50 --debloat LIST       also switch off the packages in LIST (see examples/)
#   ./install.sh 192.168.1.50 --undo               give the stick back: Amazon's screensaver, this app removed
#
# Before the first run, on the TV: Settings > My Fire TV > About > press OK on the device name seven times,
# then Developer Options > ADB Debugging: On. The TV and this computer must be on the same Wi-Fi. The first
# time, the TV asks "Allow USB debugging?": choose Always allow.
#
# What it does, all of it reversible with --undo: installs the app, gives it the three permissions it uses
# (changing the screensaver setting, reading the system log to notice the Home button, drawing its Home cover),
# sets its photo screensaver, and starts the helper that makes the Home button open it at once. It never
# touches Amazon's launcher or updater. An IPTV account is typed on the TV itself and is stored only there.
set -euo pipefail
cd "$(dirname "$0")"
HOST="${1:-}"; MODE="${2:-}"; LIST="${3:-}"
[ -n "$HOST" ] || { sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
export TV_HOST="$HOST"
PY=tools/venv/bin/python
if [ ! -x "$PY" ]; then
  echo "Setting up the small Python environment the installer talks to the TV with…"
  python3 -m venv tools/venv && tools/venv/bin/pip install -q -r tools/requirements.txt
fi
tv() { printf '%s\n' "$@" | "$PY" -I tools/tv.py --batch; }

echo "Connecting to $HOST (accept the prompt on the TV if it asks)…"
MODEL=$("$PY" -I tools/tv.py 'getprop ro.product.model' | tr -d '\r\n') || { echo "Could not reach the TV. Is ADB Debugging on, and is it on this Wi-Fi?"; exit 1; }
MAKER=$("$PY" -I tools/tv.py 'getprop ro.product.manufacturer' | tr -d '\r\n')
echo "Found: $MAKER $MODEL"
[ "$MAKER" = "Amazon" ] || { echo "This installer is for Fire TV. For Android TV or Google TV use launcher/build-and-install.sh."; exit 1; }

if [ "$MODE" = "--undo" ]; then
  tv "pkill -f '[t]vhome_hom[e]'; echo helper stopped" \
     "settings put secure screensaver_components com.amazon.ftv.screensaver/.app.services.ScreensaverService" \
     "pm uninstall com.gathin.tvhome" "rm -f /data/local/tmp/fast-home.sh"
  echo "Done. The stick is back on Amazon's home screen and screensaver."
  exit 0
fi

# The app: the newest release from GitHub, checked against its checksum, so the TV keeps updating itself from the
# releases (they are all signed with one key). `--build` builds from this folder instead; a copy built here is signed
# with this computer's own key, and the releases' updates will then be refused on that TV.
APK=dist/tvhome.apk
REPO=rhnghsh96-creator/TVLauncherIPTV
mkdir -p dist
if [ "$MODE" = "--build" ]; then
  export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}" ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
  echo "Building…"
  ( cd launcher && { [ -f local.properties ] || echo "sdk.dir=$ANDROID_HOME" > local.properties; } && PATH="$JAVA_HOME/bin:$PATH" ./gradlew assembleRelease -q --console=plain ) || exit 1
  cp launcher/app/build/outputs/apk/release/app-release.apk "$APK"
else
  echo "Downloading the newest release…"
  curl -fsSL -o dist/tvhome.json "https://github.com/$REPO/releases/latest/download/tvhome.json" \
    && curl -fsSL -o "$APK.part" "https://github.com/$REPO/releases/latest/download/tvhome.apk" || {
      echo "Couldn't download the release. Check the internet connection, or build it here: ./install.sh <tv-address> --build"; exit 1; }
  want=$(sed -n 's/.*"sha256" *: *"\([0-9a-f]*\)".*/\1/p' dist/tvhome.json)
  got=$(shasum -a 256 "$APK.part" | cut -d' ' -f1)
  if [ -z "$want" ] || [ "$want" != "$got" ]; then echo "The download doesn't match its checksum: not installing it."; rm -f "$APK.part"; exit 1; fi
  mv "$APK.part" "$APK"
fi

echo "Sending the app to the TV…"
"$PY" -I tools/b64push.py "$APK" /data/local/tmp/tvhome.apk >/dev/null
"$PY" -I tools/b64push.py tools/fast-home.sh /data/local/tmp/fast-home.sh >/dev/null
tv "pm install -r /data/local/tmp/tvhome.apk" "rm -f /data/local/tmp/tvhome.apk" \
   "pm grant com.gathin.tvhome android.permission.WRITE_SECURE_SETTINGS" \
   "pm grant com.gathin.tvhome android.permission.READ_LOGS" \
   "appops set com.gathin.tvhome SYSTEM_ALERT_WINDOW allow" \
   "settings put secure screensaver_components com.gathin.tvhome/com.gathin.tvhome.PhotoDream" \
   "sh /data/local/tmp/fast-home.sh" \
   "am start -n com.gathin.tvhome/.MainActivity" | grep -E "Success|Failure|helpers|Error" || true

if [ "$MODE" = "--debloat" ] && [ -n "$LIST" ]; then
  echo "Switching off the packages in $LIST (undo: tools/restore.sh $LIST)…"
  tools/disable.sh "$LIST" >/dev/null && echo "done"
fi
cat <<MSG

Installed on $MAKER $MODEL. Press Home on the remote.
  - After the stick restarts (power cut, update), run once from this computer:
        TV_HOST=$HOST $PY -I tools/tv.py 'sh /data/local/tmp/fast-home.sh'
    Without it Home still works, a few seconds slower.
  - IPTV: open the IPTV tile and type your provider's details on the TV.
  - To remove everything: ./install.sh $HOST --undo
MSG
