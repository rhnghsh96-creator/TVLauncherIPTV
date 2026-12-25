# Stage for LG TVs (webOS)

The IPTV app from TV Home, rebuilt for LG TVs: films, series, live channels, a TV guide, sports, and Encore's
recommendations matched to what your provider has. **Bring your own subscription** (Xtream Codes); nothing is included.

Developed on a 2026 LG set (webOS 26). Older sets are untested.

## Install (once, from a computer)

1. On the TV, install LG's **Developer Mode** app, sign in with a free LG developer account, turn on Dev Mode Status and
   Key Server. Note the passphrase it shows.
2. Fetch the TV's key and unlock it with that passphrase:

   ```bash
   mkdir -p ~/.tvhome/lg && curl -o ~/.tvhome/lg/webos_rsa http://<tv-address>:9991/webos_rsa
   cp ~/.tvhome/lg/webos_rsa ~/.tvhome/lg/tv_key && chmod 600 ~/.tvhome/lg/tv_key && ssh-keygen -p -N "" -f ~/.tvhome/lg/tv_key
   ```
3. `lgtv/install-lg.sh <tv-address>`

LG stops opening apps installed this way when Developer Mode runs out: press **Extend** in its app before then.

## Updates

Stage looks once a day for `lgtv/update/version.json` here and takes a newer version by itself, used the next time it
opens (Settings, Update by itself, turns that off). An update runs only if it is signed with this project's key, is newer
than what is installed, and starts properly; otherwise the installed version is used. If you fork this, make your own
key and put its public half in `js/boot.js`.

## What it sends, and where

Your login goes only to your provider. Titles are looked up on JustWatch and Wikidata, scores on ESPN, weather on
Open-Meteo, updates on GitHub; subtitles on OpenSubtitles only if you add your own key. No accounts, no analytics.

## Working on it

Plain JavaScript, no build step. `python3 -I lgtv/dev/standin.py 8099` serves the app with a made-up provider
(sign in `http://localhost:8099`, test, test). It needs `dev/media/clip.mp4` and `clip.mkv`: make the first with
`swiftc -O dev/make-clip.swift -o /tmp/clip && /tmp/clip lgtv/dev/media/clip.mp4 180`, the second by remuxing it.

- `dev/runtests.py`: every screen and playback test, in headless Chrome, side by side.
- `dev/updatetests.py`: the self-updater, with good, tampered, old and broken updates.
- `dev/inspect.py <tv> eval|log|shot`: talks to the app on a TV in Developer Mode.
- `dev/release-lg.py`: makes and signs an update.
