#!/usr/bin/env bash
# Keeps the fast-Home helper running on any number of Fire TVs that have this home screen.
#
# Fire OS forgets the helper whenever a stick restarts and will not let the stick start it itself, so a
# computer on the same Wi-Fi has to. This checks each address once a minute; where the stick is reachable,
# has the home screen installed and the helper is not running, it starts it. A stick that is off or on
# another network is skipped quietly and tried again next time.
#
#   tools/fast-home-watch.sh 192.168.1.50 192.168.1.51      keep watching these (stop with Ctrl-C)
#   tools/fast-home-watch.sh --once 192.168.1.50            check once and say what was found
#
# Each stick must have accepted this computer once ("Allow USB debugging?": Always allow); install.sh does that.
cd "$(dirname "$0")/.."
PY=tools/venv/bin/python
ONCE=0; [ "${1:-}" = "--once" ] && { ONCE=1; shift; }
[ $# -gt 0 ] || { sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
check() {
  local host="$1" state
  nc -z -G 2 "$host" 5555 >/dev/null 2>&1 || { [ $ONCE = 1 ] && echo "$host: not reachable (off, asleep without network, or on another Wi-Fi)"; return; }
  state=$(TV_HOST="$host" "$PY" -I tools/tv.py 'echo app=$(pm path com.gathin.tvhome | wc -l) helper=$(ps | grep -c "[t]vhome_home") script=$(ls /data/local/tmp/fast-home.sh 2>/dev/null | wc -l)' 2>/dev/null | tr -d '\r')
  case "$state" in
    *app=0*) [ $ONCE = 1 ] && echo "$host: the home screen is not installed (run ./install.sh $host)";;
    *helper=0*)
      case "$state" in *script=0*) TV_HOST="$host" "$PY" -I tools/b64push.py tools/fast-home.sh /data/local/tmp/fast-home.sh >/dev/null 2>&1;; esac
      TV_HOST="$host" "$PY" -I tools/tv.py 'sh /data/local/tmp/fast-home.sh' >/dev/null 2>&1
      echo "$(date '+%Y-%m-%d %H:%M') $host: helper was not running (the stick restarted); started it";;
    *helper=*) [ $ONCE = 1 ] && echo "$host: helper already running";;
    *) [ $ONCE = 1 ] && echo "$host: did not answer (has this computer been allowed on that stick?)";;
  esac
}
while :; do
  for h in "$@"; do check "$h"; done
  [ $ONCE = 1 ] && exit 0
  sleep 60
done
