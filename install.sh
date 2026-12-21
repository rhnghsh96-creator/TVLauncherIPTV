#!/usr/bin/env bash
# One command to put this home screen (with the IPTV player inside it) on a Fire TV.
#
#   ./install.sh 192.168.1.50                      install or update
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
[ -n "$HOST" ] || { sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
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

# The app: built fresh when the Android toolchain is on this computer, else the copy kept in dist/.
APK=dist/tvhome.apk
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}" ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
if [ -x "$JAVA_HOME/bin/java" ] && [ -d "$ANDROID_HOME" ]; then
  echo "Building…"
  ( cd launcher && { [ -f local.properties ] || echo "sdk.dir=$ANDROID_HOME" > local.properties; } && PATH="$JAVA_HOME/bin:$PATH" ./gradlew assembleRelease -q --console=plain )
  mkdir -p dist && cp launcher/app/build/outputs/apk/release/app-release.apk "$APK"
elif [ -f "$APK" ]; then
  echo "No Android toolchain here: installing the ready-built copy in $APK."
else
  echo "Nothing to install: there is no $APK and no toolchain to build one."
  echo "On a Mac:  brew install openjdk@17 && brew install --cask android-commandlinetools   then run this again."
  exit 1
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
