# Changelog

Newest first. Each release on GitHub carries `tvhome.apk`, which TVs running the launcher find by themselves
(once a day, or Settings → THIS APP → Check for update) and offer with Fire TV's own Install screen.

## Stage for LG 1.7.1 · 25 December 2026

- Suggestions count how many people voted: a 9.2 from a few hundred no longer beats everything.
- A language picked in the Filter of Films or Series stays there; it used to narrow Home, Encore and Search too.
- Live TV and the Guide open on favourites or the channel watched last, with your own country's categories first.
- Titles without "(Hindi) (CAM)" and the like; missing posters filled in; faster with a large library.

## Stage for LG 1.7 · 25 December 2026

- **Match day**: Sports opens on today's games by kick-off time with their channels, or the next day's when there are none.
- **League tables and top scorers.** OK on a club follows it.
- **From the kick-off** on a game's page, on channels that keep their programmes; and a notice ten minutes before a team
  you follow plays.
- **Award winners** under Top 100: Oscars, BAFTA, Golden Globes, Cannes and the Emmys, by year.
- **Search by description**: "90s heist film", "funny French series", "space films rated over 8".
- **The best sound for this TV** is picked when a film has several copies, where the provider says what sound they have.
- **Sound and subtitles are remembered** for each series.

## Stage for LG 1.6 · 25 December 2026

- **Encore is simpler**: one suggestion with the reason for it, one row picked for you, and small posters.
- **It learns from what you do**, not only from Like: what you finish, leave early, save, and search for and then watch.
- **Top 100** films and series, numbered, by IMDb, Rotten Tomatoes or popularity, and by genre: only what your provider has.
- **Moods** as cards, each going deep enough to fill a page.
- Moving around: a row remembers where you were, Up returns to the tab you are on, Back goes to the top of a page first.

## Stage for LG 1.5 · 25 December 2026

- **Stage on LG TVs**, new: films, series, live TV, TV guide with reminders and catch-up, sports, Encore, profiles, and a
  player with Skip intro, subtitles, sleep timer and automatic backups. See `lgtv/README.md`.
- **Updates itself** from this page, signed, falling back to the installed version if an update doesn't start.
- With LG's Magic Remote: point at and drag along the timeline, and scroll with the wheel. Red keeps the picture in a
  corner while you browse.
- Known: LG's player refuses some sound formats a Fire TV plays. Voice and showing an HDMI input in a corner are trials.

## 2026.12.21 · first public release

### New
- **Updates over Wi-Fi.** The app checks this repo's latest release once a day and from Settings → Check for
  update. It installs only a file that matches its checksum and is signed with the same key as the app on the TV,
  never mid-playback, and always through Fire TV's own Install screen.
- **Problem reports.** A crash or a freeze longer than 5 seconds saves a short report on the TV (the version,
  the screens just before, where it was stuck). Settings → Something's wrong saves one by hand. Reports never hold
  the IPTV account or network addresses, stay on the TV, and only the newest 10 are kept.
- **One build for everyone.** The published build carries no names, photos or places. A TV that had a personal
  build keeps its profiles, photos, teams, weather place and IPTV sign-in when it updates to this one.
- **Fire TV's own home** in Settings: opens Amazon's home screen; the Home button brings TV Home back.
- **Stage is first in the dock** for new profiles and new installs (it wasn't in the starting dock at all).
- **Resume** just says Resume; the title and time left show under it when you move onto it.
- **Safe mode.** Three crashes within ten minutes and Home opens a plain recovery screen: check for an update, send
  the problem report, open Fire TV's own home, or try again. A bad update can't lock a TV out.
- **Early updates.** New versions go first to TVs with Settings → Early updates on, and to everyone a few days later.
- **Send a problem report** from Settings: a QR code for your phone opens it as a GitHub bug report, to read and send.
- **Final scores** of your teams under the clock on Home for 18 hours, taking turns with new episodes.
- **Flip between live games:** watching a game, Up and Down go to the other live games (your teams first); OK lists
  this game's other channels.
- **Tune to tracked games:** when a game you chose with Track starts and nothing is playing, Stage counts down ten
  seconds (Back to stay) and switches to it. After 20 minutes with no button pressed it asks "Still watching?".
- **New This Week** on Stage: what your provider added in the last 7 days, less what you've seen; a day when the
  provider added its whole back catalogue doesn't count.
- **Check favourites overnight:** between 3 and 5 am, while the TV sleeps, a few favourite channels are tried; one
  failing two nights running goes to the end of Favourites. One good night brings it back.
- **Bedtime** for a child's profile: from the chosen time until 6 am it plays nothing.
- **Score notes while watching** (off unless you turn it on): a short note at the top when a tracked game scores.
- **Skip intro** now looks like the button it is; Play/Pause always pauses.
- **Layout checks.** Every player panel and the game page are tested on a simulated 1080p screen: no cut or
  overlapping text, no pale text on a selected row, and the selected row always fully in view with the next one
  peeking.

### Fixed
- Player Options: the heading was overlapped by the list when scrolled, and the last rows were cut off at the
  bottom.
- A button selected before it appeared could show white text on a white background.
- Game page: the Track button no longer falls off the card with long team names; long "Watch on" channel names
  scroll when selected; the stats list no longer spills over the card when scrolled.
- Long channel names in Backups scroll when selected instead of being cut.

- Updates: the download's key is read the way Android 9 and later sign apps (the older way could read none and
  refuse every update); two checks at once no longer overwrite each other; a failed install is cleaned up.
- Problem reports: waking from sleep is no longer reported as a freeze; the IPTV server's name is hidden even where
  it appears without a link.
- The app name above the selected dock app no longer overlaps the app's icon, and it shows again after Home or
  "Who's watching?".
- After an update the Home helper starts again by itself, so the Home button stays instant (it used to need a
  computer to start it again), and TV Home comes back to the front instead of leaving Amazon's home showing.
- The weather line under the clock is no longer cut to the width of the news line under it.
- `install.sh` installs the newest release (checked against its checksum) instead of needing Java and the
  Android tools; `--build` still builds from source.
- Home's news line can't show a grown-up's scores on a child's profile after a quick profile switch.

### Known issues
- The update needs "Install unknown apps" allowed for the launcher once (Fire TV asks the first time).
- A TV that never had a personal build starts with one profile called "Me": rename it in Settings → Profiles.
- Lip-sync: use Fire TV's own Settings → Display & Sounds → Audio → AV Sync Tuning; the player has no delay of its own.
