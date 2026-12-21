# Setting this up on another Fire TV (for a person or a fresh Claude session)

This guide takes a Fire TV from factory state to this home screen and IPTV player, with an existing
person's lists brought over as their own profile. Every step can be undone (`./install.sh <address> --undo`).

## What you need

- A Mac or PC on the same Wi-Fi as the Fire TV, with Python 3 (and, to build from source, Java 17 and the
  Android command-line tools; without them the ready-built `dist/tvhome.apk` is used; that file is not in
  the GitHub copy, so take it from the take-home kit).
- This repository: `git clone https://github.com/rhnghsh96-creator/TVLauncherIPTV.git`
- Optional: a profile file (`profile-<name>-latest.json`) exported from another TV running this app. It holds
  the watchlist, likes, watched marks, followed people and collections, Continue Watching places, IPTV
  favourites, pinned channels, dock and app order, Encore's countries, services and lists, sports teams,
  Prelude topics, the Extras switches and per-series subtitle/audio/picture choices. It never holds an IPTV
  account, a PIN or any key.

## Steps

1. **On the TV, turn on ADB.** Settings > My Fire TV > About: press OK on the device name seven times. Then
   Settings > My Fire TV > Developer Options > ADB Debugging: On. Note the TV's address: Settings > My Fire TV >
   About > Network.
2. **Install.** In the repository folder: `./install.sh <tv-address>`. The TV asks "Allow USB debugging?":
   choose *Always allow*. The script installs the app, gives it its three permissions, sets its screensaver and
   starts the helper that makes the Home button open it at once.
   - Optional clean-up of Amazon's extras: pick the list in `examples/` that matches the TV's model
     (`getprop ro.product.model`), read it, then `./install.sh <tv-address> --debloat examples/<model>/debloat.txt`.
     Packages are only disabled, never removed (`tools/restore.sh` brings them back). If no list matches, do
     not guess one: leave it.
3. **Bring a person's lists over** (optional). Copy the profile file into the app's own folder on the TV (the
   app cannot read any other place, such as Download) and import it as a new profile, for example "Sam":

   ```bash
   cd <repository folder>
   D=/sdcard/Android/data/com.gathin.tvhome/files
   printf '%s\n' 'am start -n com.gathin.tvhome/.Hooks --ez export_cleanup true; sleep 3' \
     | TV_HOST=<tv-address> tools/venv/bin/python -I tools/tv.py --batch
   TV_HOST=<tv-address> tools/venv/bin/python -I tools/b64push.py profile-main-latest.json $D/import.json
   printf '%s\n' "am start -n com.gathin.tvhome/.Hooks --es import_profile $D/import.json --es import_as Sam; sleep 8" \
     "logcat -d -s TvHomeCmd" "rm $D/import.json" | TV_HOST=<tv-address> tools/venv/bin/python -I tools/tv.py --batch
   ```

   The log line says `imported as Sam: … settings and … titles`, and the TV shows a notice. Importing again
   with the same name updates that profile. Continue Watching, favourites and pinned channels show once the
   same IPTV provider is signed in.
4. **IPTV account.** Typed on the TV only, never on the computer: open IPTV, choose sign-in, and use
   **Type on phone** (scan the QR code, fill in server, username and password on the phone, Send). Or, from a
   TV that already has it: its IPTV settings > *Send this setup* shows an 11-digit code to type on the new TV.
5. **Subtitles key** (optional): IPTV > profile > OpenSubtitles > Type on phone, paste the key from
   opensubtitles.com (API consumers).
6. **Check:** Home opens on Home-button presses, Encore opens with Left from the first dock app, IPTV plays
   a channel and a film, the imported profile shows its watchlist in Encore.

## For a Claude session doing this

- Start here, then read `firetv-clean/CONTEXT.md` if it is in the folder (the working notes); otherwise this
  file, `README.md` and `notes/`.
- Rules that never bend: never type, print, log or copy an IPTV account, password, PIN or key; never `cat`
  the app's `shared_prefs`; never uninstall the app or change its signing key once an account is typed (it
  would be lost); reversible changes only, no root; don't drive the TV while someone is watching (check
  `dumpsys power` and what is in front first); open screens with the `.Hooks` / `.IptvHooks` test doors, and
  press OK only after a screenshot shows what is selected; put the TV to sleep (`input keyevent 223`) when done.
- Test doors (adb only): `am start -n com.gathin.tvhome/.Hooks --ez closepicker true`, `--ez today true`
  (Encore), `--es export_profile main` (writes `/sdcard/Android/data/com.gathin.tvhome/files/profile-main-latest.json`,
  then `--ez export_cleanup true` removes it), `--es import_profile <file> --es import_as <Name>`;
  `am start -n com.gathin.tvhome/.IptvHooks` (IPTV).
