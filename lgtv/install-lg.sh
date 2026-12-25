#!/bin/bash
# Packages Stage for LG and installs it on an LG TV in Developer Mode, then opens it.
#
#   lgtv/install-lg.sh <tv-address> [--person <private-folder>]      (see dev/package.py for --person)
# NO_OPEN=1 installs without opening Stage, for a TV someone may be using.
#
# Once per TV first: Developer Mode app on the TV (Dev Mode Status and Key Server on), then fetch and unlock its key:
#   curl -o ~/.tvhome/lg/webos_rsa http://<tv-address>:9991/webos_rsa
#   cp ~/.tvhome/lg/webos_rsa ~/.tvhome/lg/tv_key && ssh-keygen -p -N "" -f ~/.tvhome/lg/tv_key   (type the TV's passphrase)
set -euo pipefail
TV=${1:?usage: install-lg.sh <tv-address>}
cd "$(dirname "$0")"
KEY=~/.tvhome/lg/tv_key
[ -f "$KEY" ] || { sed -n '5,8p' "$0"; exit 1; }
IPK=$(python3 -I dev/package.py dist "${@:2}")
ID=$(python3 -I -c 'import json;print(json.load(open("appinfo.json"))["id"])')
tv() { ssh -i "$KEY" -p 9922 -o UserKnownHostsFile=~/.tvhome/lg/known_hosts -o StrictHostKeyChecking=accept-new \
  -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o ConnectTimeout=10 -o BatchMode=yes \
  -o LogLevel=ERROR prisoner@"$TV" "$@"; }
echo "Sending $(basename "$IPK")…"
tv 'mkdir -p /media/developer/temp && cat > /media/developer/temp/stage.ipk' < "$IPK"
echo "Installing…"
# The installer reports each step; it is done at "installed" (or "failed"). At most 15 s.
state=$(tv "(luna-send-pub -i luna://com.webos.appInstallService/dev/install '{\"id\":\"$ID\",\"ipkUrl\":\"/media/developer/temp/stage.ipk\",\"subscribe\":true}' & p=\$!; \
  for i in \$(seq 1 15); do sleep 1; done; kill \$p) 2>&1 | grep -o '\"state\":\"[^\"]*\"' | grep -m1 -E 'installed|fail'" || true)
echo "  ${state:-no answer from the installer}"
tv 'rm -f /media/developer/temp/stage.ipk' || true
if [ -n "${NO_OPEN:-}" ]; then echo "Not opened (NO_OPEN)"; exit 0; fi
echo "Opening…"
# luna-send-pub answers only in its streaming form (-i) here; it is stopped after a few seconds.
tv "(luna-send-pub -i luna://com.webos.applicationManager/launch '{\"id\":\"$ID\"}' & p=\$!; sleep 5; kill \$p) 2>&1 | head -1"
