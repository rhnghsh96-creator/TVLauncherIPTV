#!/bin/bash
# Screenshots of the newer screens in about a minute, with no D-pad walking: each step jumps straight to a screen
# through the app's test door (only adb can open it) and stands on the row to check.
#
#   tools/tv-shots.sh <tv-address> [folder]       e.g.  tools/tv-shots.sh 192.168.1.50 shots
#
# It opens screens, so run it only when nobody is watching. It never plays anything and changes no setting.
set -u
TV=${1:?usage: tv-shots.sh <tv-address> [folder]}; OUT=${2:-shots}
ADB=${ADB:-adb}; a(){ "$ADB" -s "$TV:5555" "$@"; }
"$ADB" connect "$TV:5555" >/dev/null
mkdir -p "$OUT"
P=com.gathin.tvhome
home(){ a shell am start -n $P/.Hooks "$@" >/dev/null; }
iptv(){ a shell am start -n $P/.IptvHooks "$@" >/dev/null; }
shot(){ sleep "${2:-2}"; a exec-out screencap -p > "$OUT/$1.png"; echo "  $OUT/$1.png"; }
back(){ a shell input keyevent 4; sleep 0.6; }

a shell input keyevent 224                                   # wake the screen
home --ez closepicker true --es newstext "Boston Celtics 118 – 121 Golden State Warriors  ·  Kansas City Chiefs 27 – 24 Philadelphia Eagles  ·  Final"
shot 1-home-final-scores 4
home --es newstext "New episodes · The Long Name of a Very Long Series, Another Show With a Long Title, A Third One"
shot 2-home-new-episodes
home --es focustext "Resume";                                     shot 2b-home-resume-label 3
home --ez extraspage true; sleep 2; a shell input keyevent $(printf '20 %.0s' $(seq 1 18)); shot 3-settings-middle 2
a shell input keyevent $(printf '20 %.0s' $(seq 1 40));          shot 4-settings-this-app 2
home --es profilepage kid --es focustext "Bedtime";              shot 5-child-profile-bedtime 3
home --ez reportqr true;                                          shot 6-problem-report-qr 3
back
iptv --es focustext "New This Week";                              shot 7-stage-new-this-week 9
back
a shell input keyevent 3; sleep 2                           # Home, the first dock app selected
shot 8-dock-1 1.5
a shell input keyevent 22;                                        shot 9-dock-2 1.5
a shell input keyevent 22;                                        shot 10-dock-3 1.5
a shell input keyevent 3
echo "done"
