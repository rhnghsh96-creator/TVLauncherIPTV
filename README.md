# TV Home: a clean Fire TV home screen with its own IPTV app

**Made for people who watch IPTV, and just as good for people who don't.**

If you have an IPTV subscription (an Xtream Codes login: server, username and password from your provider),
**Stage** turns it into a proper streaming app. Films, series and live channels are in one place, with posters,
ratings, Continue Watching and New This Week. It also has favourites, a TV guide, Skip intro, subtitles,
a switch to a backup stream when a channel fails, and live games matched to their channels.

If you don't, everything else still works: a calm home screen with no ads, **Encore** recommendations, **Sports**
scores for your teams, weather, profiles for everyone in the house, and the apps you already use.

![Home: the clock, weather and a dock of apps, with Stage selected](docs/screen-home.jpg)

| Control Center | Encore |
|---|---|
| ![Control Center: sleep timer, night dim, VPN, profiles, settings](docs/screen-control.jpg) | ![Encore: recommendations from IMDb's top lists, on any service](docs/screen-encore.jpg) |

Before and after, on a Fire TV Edition set:

![Fire TV home screen with ads (top) and TV Home (bottom)](docs/firetv-home-before-after.jpg)

**Bring your own subscription.** The app comes with no channels, playlists or accounts, and none are sold or
pointed to here. Each person signs in with their own provider, on their own TV.

## What you get

- **Home**: a full-screen photo that changes with the time of day, a dock of your apps, the clock and weather,
  your teams' final scores and new episodes under the clock, and **Resume** to go straight back to what you were
  watching.
- **Stage** (IPTV): films, series and channels with posters and ratings, Continue Watching, New This Week,
  favourites, a guide, Skip intro, subtitles, and backup streams. Watching a game, Up and Down flip between
  live games.
- **Encore**: things to watch next, from what you like and finish.
- **Sports**: today's games and scores for the teams and leagues you follow. With IPTV, OK on a game tunes to it.
- **Profiles**: one per person, with a PIN if wanted. Children's profiles have a kids lock and a bedtime.
- **Keeps itself current** from this repo's releases (see [Updates](#updates)), and never interrupts something
  playing.
- **Fire TV's own home** is one click away in Settings whenever you want it.

## Install

Tested on Fire TV Stick 4K Max (Fire OS 8). Other Fire TV sticks and Fire TV Edition TVs should work.

**1. Get the app (no computer needed).** On the Fire TV, install **Downloader** from the Amazon Appstore. Then go to
Settings → My Fire TV → Developer options → Install unknown apps → Downloader: On. (If you don't see Developer
options: Settings → My Fire TV → About, press OK on the device name seven times.) In Downloader, type:

    https://github.com/rhnghsh96-creator/TVLauncherIPTV/releases/latest/download/tvhome.apk

Install it and open **TV Home** from Your Apps. Stage, Encore and Sports all work from here.

**2. Make it your Home button (one time, with a computer).** Fire OS doesn't let an app make itself the home
screen, so this takes one step from a Mac or PC on the same Wi-Fi. On the TV: Developer options → ADB debugging:
On, and note the address under About → Network. On the computer:

    git clone https://github.com/rhnghsh96-creator/TVLauncherIPTV.git
    cd TVLauncherIPTV && ./install.sh <tv-address>

Choose *Always allow* when the TV asks. From then on the Home button opens TV Home. Everything can be undone
with `./install.sh <tv-address> --undo`, and Amazon's own home stays on the TV.

**3. Sign in to IPTV (optional).** Open Stage and choose sign-in. **Type on phone** shows a code: scan it and type
your provider's details on your phone, so nothing has to be typed with the remote.

## On an LG TV

Stage also runs on LG TVs by itself, without a stick: see [lgtv/README.md](lgtv/README.md). It is installed once from a
computer and then updates itself.

## Extras for tinkerers

The repo started as a TV clean-up kit (forked from [Gathin23/tv-vibehack](https://github.com/Gathin23/tv-vibehack)),
and those tools are still here: disable Amazon's ad and telemetry apps over ADB, reversibly.

### Clean-up with an AI assistant

1. On the TV: Settings → Device Preferences → About → press OK on **Build** seven times → back →
   Developer options → turn on **USB debugging** (and Network/ADB debugging if your TV shows it).
   Keep the TV on and on the same Wi-Fi as your computer.
2. Open Claude Code (or your assistant of choice) on your computer and paste the prompt from
   [`PROMPT.md`](PROMPT.md), filling in your TV model.
3. Accept the "Allow USB debugging?" prompt on the TV when told to, then answer the checklist
   questions (which apps you use, which four go in the dock).

That's it. The assistant backs up, debloats, builds and installs the launcher, and verifies each
step with screenshots from the TV. If you'd rather do it by hand, the pieces are below.

### What's in the repo

| Path | What it is |
|---|---|
| [`PROMPT.md`](PROMPT.md) | The prompt. Brand-neutral; the assistant discovers your TV's bloat. |
| [`launcher/`](launcher/) | The tvOS-style launcher. Edit `app/src/main/res/values/config.xml` for your dock, hidden apps and Live TV package, then run `build-and-install.sh`. |
| [`tools/tv.py`](tools/tv.py) | Pure-Python ADB client (shell, batch, push, pull). Works where the stock `adb` is blocked. |
| [`tools/b64push.py`](tools/b64push.py) | Uploads larger files (APKs) as base64 chunks with an md5 check. |
| [`tools/disable.sh`](tools/disable.sh), [`tools/restore.sh`](tools/restore.sh) | Apply or undo a debloat list. |
| [`examples/`](examples/) | Per-TV debloat lists. Add yours, see [CONTRIBUTING.md](CONTRIBUTING.md). |


## Talking to the TV by hand

```bash
python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
export TV_HOST=192.168.1.50                                   # your TV's IP
tools/venv/bin/python -I tools/tv.py --probe                 # model, Android version, firmware
tools/venv/bin/python -I tools/tv.py 'pm list packages'      # one command
printf 'cmd1\ncmd2\n' | tools/venv/bin/python -I tools/tv.py --batch
tools/disable.sh examples/xiaomi-mi-tv-4a/debloat.txt        # apply a list
tools/restore.sh examples/xiaomi-mi-tv-4a/debloat.txt        # undo it, restore stock launcher
```

### Gotchas we hit

- **macOS: `adb connect` says "No route to host"** while the port is clearly open. Recent macOS
  treats the Google-signed `adb` as its own app under Local Network privacy and silently blocks it.
  `tools/tv.py` avoids the binary entirely.
- **No "wireless debugging" toggle** on some TVs (Xiaomi among them). USB debugging alone opens
  network ADB on port 5555.
- **Chained `pm` commands** (`pm disable a; pm disable b`) may silently stop after the first. Run
  one per shell call; `--batch` does this.
- **Large pushes hang** through the Python client. Use `tools/b64push.py` for APKs.
- **Disable the stock launcher only after the new one is installed**, or the Home button lands on
  a factory test app.
- **Third-party launchers** often charge for basics like a custom wallpaper. Hence `launcher/`.
- **No on-screen keyboard** after switching launchers (seen on Xiaomi): the default input method
  pointed at a Baidu IME that isn't installed. Fix with
  `tools/tv.py 'ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME'`.

## Fire TV

Fire OS is Android underneath, but it guards its home screen. Tested on a Hisense Fire TV Edition
(Fire OS 8, Android 11, model AFTOLCBC82).

![Amazon screensaver (top) and the launcher's screensaver (bottom)](docs/firetv-screensaver-before-after.jpg)

To set it up:

1. On the TV, open **Settings → Device & Software → About**, select the device name seven times,
   then go back to **Developer Options** and turn on **ADB debugging**.
2. Run `TV_HOST=<tv ip> launcher/build-and-install.sh`. On Fire TV it installs the launcher, turns
   on its Home redirect and sets its screensaver. It leaves Amazon's launcher alone.
3. Optional: disable the ad and telemetry packages with
   `tools/disable.sh examples/hisense-fire-tv-AFTOLCBC82/debloat.txt`.

How it differs from Android TV:

- **Amazon's launcher stays.** Fire OS ignores the default-home setting, and Amazon's launcher also
  hosts Settings. Disabling it locks you out of Settings. The launcher's `HomeRedirectService`
  opens the launcher whenever Amazon's home screen comes up, so Amazon's screen shows for a moment
  before yours.
- **Settings keeps working.** Amazon's home screen also flashes up on the way into Settings, right
  after a window from Amazon's settings app. The redirect leaves that flash alone.
- **To open Amazon's own home,** use Settings → Fire TV's own home. The Home button brings TV Home back.
- **ADB turns off when the TV restarts.** Turn **ADB debugging** back on in Developer Options
  before you connect again.
- **Some packages are protected.** Fire OS refuses to disable the four packages listed in the
  example debloat list. Undo the rest with `tools/restore.sh` and the same list.
- **AirPlay has no screen of its own.** The AirPlay tile opens nothing, and casting from an iPhone
  works anyway.

## Supported TVs

Android TV and Google TV: Xiaomi/Redmi, TCL, Hisense, Sony, OnePlus, Realme, Nvidia Shield and most
others. Fire TV: see [Fire TV](#fire-tv). Not Samsung Tizen or LG webOS. Tested so far on the models
in [`examples/`](examples/).

## Updates

The launcher keeps itself current from this repo's [releases](../../releases): once a day it looks for a newer
`tvhome.apk`, checks its checksum and that it is signed with the same key as the copy on the TV, and then Fire TV
asks before installing. It never interrupts something playing. Settings → THIS APP → Check for update does the
same at any time. What changed is in [CHANGELOG.md](CHANGELOG.md).

## How to give feedback

- **Something broke?** [Open a bug report](../../issues/new?template=bug_report.yml). If the app saved a problem
  report (Settings → THIS APP → Something's wrong, or by itself after a crash), paste it in.
- **An idea?** [Suggest it](../../issues/new?template=feature_request.yml).
- Please never post your IPTV address or login, your TV's network address, or photos of people.

## Contributing

Add your TV's debloat list, improve the launcher, or sharpen the prompt. See
[CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

MIT, see [`LICENSE`](LICENSE). The Outfit and Open Sans typefaces are under the SIL Open Font
License, see `launcher/FONT-LICENSE-OFL.txt`. Photo credits are in [`CREDITS.md`](CREDITS.md).
