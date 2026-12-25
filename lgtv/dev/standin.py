#!/usr/bin/env python3
"""A stand-in IPTV provider for testing Stage for LG: made-up channels, films and series, no real content.

    python3 -I lgtv/dev/standin.py [port]      then open http://localhost:<port>/ (the app is served too)

Sign in with server http://localhost:<port>, username test, password test. Pictures are drawn (SVG).

Streams play a generated clip (dev/media/clip.mp4 and .mkv, made by dev/make-clip.swift) with a running clock. The
account allows ONE connection, as many real ones do: asking for a different stream while one is open, or within
LINGER seconds of it closing, is refused. The category "Test cases" holds titles that go wrong in known ways.
GET /dev/log lists the stream requests seen, so a test can check what the app really asked for.
A desktop browser can't decode MPEG-TS, so a live .ts is answered with the MP4 clip: the order of requests and the
screens are tested here, TS decoding only on a TV.
"""
import base64
import datetime
import json
import os
import re
import select
import sys
import threading
import time
import urllib.parse
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8099
APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NOW = int(time.time())
CLIP = {}
for _x in ("mp4", "mkv"):
    with open(os.path.join(APP, "dev", "media", "clip." + _x), "rb") as _f:
        CLIP[_x] = _f.read()

LIVE_CATS = [("1", "News"), ("2", "Sports"), ("3", "Kids"), ("4", "Movies 24/7"),
             ("5", "A category with a very long name to check how it is cut on the side")]
FILM_CATS = [("10", "New Releases"), ("11", "Action"), ("12", "Comedy"), ("13", "Drama"), ("14", "Documentaries")]
SERIES_CATS = [("20", "Drama Series"), ("21", "Comedy Series"), ("22", "Reality")]

WORDS = ["Silver", "Harbor", "Midnight", "Echo", "Northern", "Paper", "Glass", "Summer", "Last", "Quiet",
         "River", "Atlas", "Orbit", "Golden", "Hidden", "Winter", "Velvet", "Iron", "Little", "Lantern"]


def title(i, long_every=17):
    a, b = WORDS[i % len(WORDS)], WORDS[(i * 7 + 3) % len(WORDS)]
    t = f"The {a} {b}" if i % 3 else f"{a} {b}"
    if i % long_every == 0:
        t += ": A Much Longer Title That Has To Be Cut Somewhere Sensible"
    return t


def art(kind, i):
    return f"http://localhost:{PORT}/art/{kind}/{i}.svg"


LIVE = [{"num": i + 1, "name": (f"Channel {i + 1} HD" if i % 9 else f"US: A Very Long Channel Name Number {i + 1} FHD"),
         "stream_type": "live", "stream_id": 1000 + i, "stream_icon": art("logo", i) if i % 4 else "",
         "category_id": LIVE_CATS[i % len(LIVE_CATS)][0], "added": str(NOW - i * 3600)} for i in range(180)]
FILMS = [{"num": i + 1, "name": title(i), "stream_type": "movie", "stream_id": 5000 + i,
          "stream_icon": art("poster", i), "rating": str(round(5 + (i * 37 % 50) / 10, 1)),
          "category_id": FILM_CATS[i % len(FILM_CATS)][0], "container_extension": "mp4",
          "added": str(NOW - i * 5 * 3600), "year": str(1990 + i % 35)} for i in range(400)]
SERIES = [{"num": i + 1, "name": title(i + 50), "series_id": 8000 + i, "cover": art("poster", i + 50),
           "plot": "A made-up series for testing. " * (1 + i % 4), "genre": "Drama", "rating": str(round(6 + (i % 30) / 10, 1)),
           "category_id": SERIES_CATS[i % len(SERIES_CATS)][0], "last_modified": str(NOW - i * 7 * 3600),
           "releaseDate": f"{2005 + i % 20}-01-01"} for i in range(60)]


# Well-known titles too, so Encore's public lists find something "on the provider" (names only; streams still 404).
REAL_FILMS = ["The Shawshank Redemption (1994)", "The Godfather (1972)", "The Dark Knight (2008)", "Pulp Fiction (1994)",
              "Inception (2010)", "Fight Club (1999)", "Forrest Gump (1994)", "The Matrix (1999)", "Interstellar (2014)",
              "EN| Parasite (2019)", "Whiplash (2014)", "The Prestige (2006)", "Gladiator (2000)", "Oppenheimer (2023)",
              "Dune: Part Two (2024)", "Everything Everywhere All at Once (2022)", "Spider-Man: Across the Spider-Verse (2023)",
              "Top Gun: Maverick (2022)", "Knives Out (2019)", "The Grand Budapest Hotel (2014)", "La La Land (2016)",
              "Mad Max: Fury Road (2015)", "Arrival (2016)", "Get Out (2017)", "Paddington 2 (2017)", "Coco (2017)",
              "Toy Story (1995)", "Finding Nemo (2003)", "Up (2009)", "The Lion King (1994)", "Superbad (2007)",
              "The Hangover (2009)", "Bridesmaids (2011)", "Notting Hill (1999)", "Pride & Prejudice (2005)",
              "Se7en (1995)", "Gone Girl (2014)", "Heat (1995)", "Blade Runner 2049 (2017)", "Alien (1979)"]
REAL_SERIES = ["Breaking Bad", "The Wire", "Chernobyl", "The Sopranos", "Succession", "The Bear", "Severance",
               "Fleabag", "Ted Lasso", "The Office", "Friends", "Stranger Things", "Dark", "Better Call Saul",
               "Band of Brothers", "Planet Earth II", "Bluey", "Peppa Pig", "The Crown", "Shogun"]
for i, n in enumerate(REAL_FILMS):
    FILMS.append({"num": 500 + i, "name": n, "stream_type": "movie", "stream_id": 7000 + i, "stream_icon": art("poster", 200 + i),
                  "rating": str(7 + (i % 3)), "category_id": FILM_CATS[i % len(FILM_CATS)][0], "container_extension": "mp4",
                  "added": str(NOW - i * 9000)})
for i, n in enumerate(REAL_SERIES):
    SERIES.append({"num": 100 + i, "name": n, "series_id": 9000 + i, "cover": art("poster", 300 + i), "plot": "A well-known series, for testing.",
                   "genre": "Drama", "rating": str(8 + (i % 2)), "category_id": SERIES_CATS[i % len(SERIES_CATS)][0],
                   "last_modified": str(NOW - i * 8000), "releaseDate": "2015-01-01"})


# Titles that go wrong in known ways: id -> behaviour.
CASES = [("ok-mp4", "Case: plays (MP4)", "mp4"), ("ok-mkv", "Case: plays (MKV)", "mkv"), ("redirect", "Case: plays after a redirect", "mp4"),
         ("slow", "Case: starts after 6 seconds", "mp4"), ("404", "Case: file missing (404)", "mp4"), ("empty", "Case: empty answer (200)", "mp4"),
         ("silent", "Case: never answers", "mp4"), ("drop", "Case: connection drops part way", "mp4"), ("garbage", "Case: not a video", "mp4"),
         ("404", "Case: first copy missing, second plays (2020)", "mkv"), ("ok-mp4", "EN| Case: first copy missing, second plays (2020)", "mp4")]
CASE_OF = {}
FILM_CATS.append(("99", "Test cases"))
for i, (what, n, ext) in enumerate(CASES):
    CASE_OF[str(7900 + i)] = what
    FILMS.append({"num": 900 + i, "name": n, "stream_type": "movie", "stream_id": 7900 + i, "stream_icon": art("poster", 400 + i),
                  "rating": "7", "category_id": "99", "container_extension": ext, "added": str(NOW + 60 - i)})
# Pictures as providers really send them.
PICS = [("missing", ""), ("null", None), ("404", f"http://localhost:{PORT}/art-404/x.jpg"), ("never answers", f"http://127.0.0.1:{PORT}/art-hang/@.jpg"),
        ("spaces in the address", f"http://localhost:{PORT}/art/poster/77 .svg"), ("TMDB path", "/kqjL17yufvn9OVLyXYpvtyrFfak.jpg"),
        ("no scheme", f"//localhost:{PORT}/art/poster/78.svg"), ("fine", art("poster", 79))]
FILM_CATS.append(("98", "Picture cases"))
for i in range(32):
    n, u = PICS[i % len(PICS)]
    FILMS.append({"num": 950 + i, "name": f"Picture: {n} {i // len(PICS) + 1}", "stream_type": "movie", "stream_id": 7950 + i,
                  "stream_icon": u.replace("@", str(i)) if u else u, "rating": "6", "category_id": "98", "container_extension": "mp4", "added": str(NOW - 86400 * 30 - i)})
CASE_OF["7941"] = "nohost"      # sent on to an address with no server name, unless asked for at 127.0.0.1 (the other door)
for _i, _n in ((1900, "UK: Twin News FHD"), (1901, "UKHD | Twin News HD")):     # one dead, its twin alive
    LIVE.append({"num": _i, "name": _n, "stream_type": "live", "stream_id": _i, "stream_icon": "", "category_id": "4", "added": str(NOW)})
CASE_OF["1900"] = "404"
CASE_OF["1005"] = "404"          # a dead channel
CASE_OF["1010"] = "drop"         # a channel that drops

# The guide. Channels go through half-hour, hour and two-hour programmes by their number; by the last digit of the id:
# 4 has no guide at all, 6 answers only the short form, 9 fails on the full table (500) and answers the short form.
# Every third channel keeps its programmes for 3 days (catch-up). The panel's clock is Kathmandu's (+5:45), nobody's here.
PANEL_TZ = datetime.timezone(datetime.timedelta(hours=5, minutes=45))
EPG_LOG = {"asked": [], "now": 0, "most": 0}
for _c in LIVE:
    _c["tv_archive"] = 1 if _c["stream_id"] % 3 == 0 else 0
    _c["tv_archive_duration"] = "3" if _c["tv_archive"] else 0
SHOWS = ["The Evening News", "Late Show", "Cooking with Nobody", "The Long Match: Northern Rovers v Southern Wanderers, Second Leg",
         "Weather", "Garden Rescue", "A Film About Trains", "Quiz Hour", "Old Comedies", "World Report"]


def panel_time(t):
    return datetime.datetime.fromtimestamp(t, PANEL_TZ).strftime("%Y-%m-%d %H:%M:%S")


def epg(sid, start, stop):
    """The made-up programmes of a channel that touch start..stop, as a panel sends them."""
    b = lambda x: base64.b64encode(x.encode()).decode()
    long = [1800, 3600, 7200, 900][sid % 4]
    out, t = [], int(start // long * long)
    while t < stop:
        n = t // long
        words = "What happens in this made-up programme, told at some length so that it has to be cut. " * (1 + n % 4)
        out.append({"id": str(n), "epg_id": str(sid), "title": b(SHOWS[(n + sid) % len(SHOWS)] + (f" {n % 100}" if n % 3 else "")), "lang": "",
                    "start": panel_time(t), "end": panel_time(t + long), "description": b(words.strip()), "channel_id": f"ch{sid}",
                    "start_timestamp": str(t), "stop_timestamp": str(t + long), "now_playing": 1 if t <= time.time() < t + long else 0,
                    "has_archive": 1 if sid % 3 == 0 and t + long < time.time() else 0})
        t += long
    return out


LINGER = 1.5
lock = threading.Lock()
state = {"id": None, "open": 0, "closed": 0.0}
LOG = []
FAULT = {"fail": "", "delay": 0.0, "epg": ""}
down = {}


def busy_now():
    """Like a real panel, a stream still counts for LINGER seconds after it closes."""
    return state["id"] is not None and (state["open"] > 0 or time.time() - state["closed"] < LINGER)



def svg(kind, i):
    hue = (int(i) * 47) % 360
    w, h = (300, 180) if kind == "logo" else (400, 600)
    label = f"CH {int(i) + 1}" if kind == "logo" else title(int(i))[:22]
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">
<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="hsl({hue},60%,45%)"/>
<stop offset="1" stop-color="hsl({(hue + 60) % 360},60%,22%)"/></linearGradient></defs>
<rect width="{w}" height="{h}" fill="url(#g)"/>
<text x="50%" y="50%" fill="#fff" font-family="Helvetica" font-size="{36 if kind == 'logo' else 30}" text-anchor="middle">{label}</text></svg>"""


class Server(ThreadingHTTPServer):
    request_queue_size = 256          # a page of posters asks for dozens at once; the default of 5 resets the rest
    daemon_threads = True


class Handler(SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def __init__(self, *a, **k):
        super().__init__(*a, directory=APP, **k)

    def log_message(self, fmt, *args):
        pass

    def end_headers(self):
        self.send_header("Cache-Control", "no-store")      # an edited file is always the one served
        super().end_headers()

    def send_json(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def plain(self, code, ctype="text/html; charset=UTF-8"):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def stream(self, path):
        _, kind, _user, _pass, name = path.split("/", 4)
        sid, _, ext = name.rpartition(".")
        case = CASE_OF.get(sid, "ok")
        note = {"t": round(time.time(), 2), "kind": kind, "id": sid, "ext": ext, "range": self.headers.get("Range"), "case": case}
        note.update(getattr(self, "asked", None) or {})
        LOG.append(note)
        del LOG[:-300]
        if kind == "live" and ext == "m3u8":
            note["said"] = "405"
            return self.plain(405)
        with lock:
            busy = state["id"] not in (None, sid) and (state["open"] > 0 or time.time() - state["closed"] < LINGER)
            counted = not busy and case not in ("404", "empty")      # nothing was served, so nothing is counted
            if counted:
                state["id"] = sid
                state["open"] += 1
        if busy:
            note["said"] = "refused: another connection"
            return self.plain(403)
        try:
            if case in ("404", "empty"):
                note["said"] = case
                return self.plain(404 if case == "404" else 200)
            if case == "drop" and time.time() < down.get(sid, 0):
                note["said"] = "503, still down"
                return self.plain(503)
            if case == "nohost" and "127.0.0.1" not in (self.headers.get("Host") or ""):
                note["said"] = "302 to nowhere"
                self.send_response(302)
                self.send_header("Location", "http://" + self.path)
                self.send_header("Content-Length", "0")
                return self.end_headers()
            if case == "redirect" and "moved" not in self.path:
                note["said"] = "302"
                self.send_response(302)
                self.send_header("Location", self.path + "?moved=1")
                self.send_header("Content-Length", "0")
                return self.end_headers()
            if case == "slow":
                time.sleep(6)
            if case == "silent":
                note["said"] = "silence"
                for _ in range(300):                       # until the player hangs up (or a minute), as a real server notices
                    if select.select([self.connection], [], [], 0.2)[0]:
                        break
                self.close_connection = True
                return None
            data = b"This is not a video. " * 5000 if case == "garbage" else CLIP["mkv" if ext == "mkv" else "mp4"]
            size, start, end = len(data), 0, len(data) - 1
            m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
            if m:
                start = int(m.group(1))
                end = min(end, int(m.group(2))) if m.group(2) else end
                if start >= size:
                    return self.plain(416)
            note["said"] = "206" if m else "200"
            self.send_response(206 if m else 200)
            self.send_header("Content-Type", "video/x-matroska" if ext == "mkv" else "video/mp4")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(end - start + 1))
            if m:
                self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            self.end_headers()
            stop = max(1_500_000, start + 1_000_000) if case == "drop" else size
            at = start
            while at <= end:
                if at >= stop:
                    note["said"] = "dropped"
                    if start == 0 or at > start + 65536:
                        down[sid] = time.time() + 2.5        # the server is away for a moment, so the player must come back
                    self.close_connection = True
                    return None
                self.wfile.write(data[at:min(end + 1, at + 65536)])
                at += 65536
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            with lock:
                if counted and state["id"] == sid:
                    state["open"] = max(0, state["open"] - 1)
                    state["closed"] = time.time()

    def guide(self, a, sid, limit):
        """The guide's answers: the full table (three days back, a day and a half on), or the next few programmes."""
        if FAULT["epg"] == "hang":
            for _ in range(300):                       # until the app gives up on it (or a minute)
                if select.select([self.connection], [], [], 0.2)[0]:
                    break
            self.close_connection = True
            return None
        time.sleep(0.15)
        if FAULT["epg"] == "fail" or (a == "get_simple_data_table" and sid % 10 == 9):
            return self.plain(500)
        if FAULT["epg"] == "none" or sid % 10 == 4 or (a == "get_simple_data_table" and sid % 10 == 6):
            return self.send_json({"epg_listings": []})
        now = time.time()
        if a == "get_short_epg":
            return self.send_json({"epg_listings": epg(sid, now, now + 86400)[:limit]})
        return self.send_json({"epg_listings": epg(sid, now - 3 * 86400, now + 36 * 3600)})

    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        q = dict(urllib.parse.parse_qsl(u.query))
        if u.path.split("/")[1] in ("live", "movie", "series") and u.path.count("/") == 4:
            return self.stream(u.path)
        if u.path.startswith("/timeshift/"):           # catch-up: /timeshift/user/pass/minutes/2026-12-25:18-30/id.ts
            m = re.match(r"/timeshift/([^/]+)/([^/]+)/(\d+)/(\d{4}-\d\d-\d\d:\d\d-\d\d)/(\d+)\.ts$", urllib.parse.unquote(u.path))
            if not m or m.group(1, 2) != ("test", "test"):
                return self.plain(404)
            at = datetime.datetime.strptime(m.group(4), "%Y-%m-%d:%H-%M").replace(tzinfo=PANEL_TZ).timestamp()
            self.asked = {"minutes": int(m.group(3)), "start": m.group(4), "unix": int(at)}
            try:
                return self.stream(f"/timeshift/test/test/{m.group(5)}.ts")
            finally:
                self.asked = None
        if u.path.startswith("/dev/update/"):          # a folder a test made: STAGE_UPDATE
            try:
                body = open(os.path.join(os.environ["STAGE_UPDATE"], os.path.basename(u.path)), "rb").read()
            except (KeyError, OSError):
                return self.plain(404)
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            return self.wfile.write(body)
        if u.path == "/dev/set":                       # /dev/set?linger=8 : how long a closed stream keeps counting
            global LINGER
            LINGER = float(q.get("linger", LINGER))
            FAULT["fail"], FAULT["delay"] = q.get("fail", ""), float(q.get("delay", 0))   # one action to fail; seconds to hold series info
            FAULT["epg"] = q.get("epg", "")            # hang: guide requests are never answered; none: nothing listed; fail: 500
            EPG_LOG["asked"], EPG_LOG["most"] = [], EPG_LOG["now"]
            LOG.clear()
            return self.send_json({"linger": LINGER})
        if u.path == "/dev/epglog":                    # which guide requests came, and the most open at once
            return self.send_json(EPG_LOG)
        if u.path == "/dev/log":
            return self.send_json(LOG)
        if u.path.startswith("/art-404/"):
            return self.plain(404)
        if u.path.startswith("/art-hang/"):
            time.sleep(45)
            return self.plain(504)
        if u.path.startswith("/art/"):
            _, _, kind, name = u.path.split("/", 3)
            body = svg(kind, name.split(".")[0].replace("%20", "").strip()).encode()
            self.send_response(200)
            self.send_header("Content-Type", "image/svg+xml")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Access-Control-Allow-Origin", "*")
            self.end_headers()
            self.wfile.write(body)
            return
        if u.path != "/player_api.php":
            return super().do_GET()
        if q.get("username") != "test" or q.get("password") != "test":
            return self.send_json({"user_info": {"auth": 0}})
        a = q.get("action", "")
        if a and a == FAULT["fail"]:
            return self.plain(500)
        if a == "get_series_info" and FAULT["delay"]:
            time.sleep(FAULT["delay"])
        if a == "":
            return self.send_json({"user_info": {"auth": 1, "status": "Active", "max_connections": "1", "active_cons": str(1 if busy_now() else 0), "allowed_output_formats": ["ts"], "exp_date": str(NOW + 90 * 86400)},
                                   "server_info": {"url": "localhost", "port": str(PORT), "timezone": "Asia/Kathmandu", "timestamp_now": int(time.time()), "time_now": panel_time(time.time())}})
        cats = {"get_live_categories": LIVE_CATS, "get_vod_categories": FILM_CATS, "get_series_categories": SERIES_CATS}
        if a in cats:
            return self.send_json([{"category_id": c, "category_name": n, "parent_id": 0} for c, n in cats[a]])
        if a == "get_live_streams":
            return self.send_json(LIVE)
        if a == "get_vod_streams":
            return self.send_json(FILMS)
        if a == "get_series":
            return self.send_json(SERIES)
        if a == "get_vod_info":
            return self.send_json({"info": {"plot": "A made-up film for testing the title page. " * 3, "genre": "Drama",
                                            "duration": "1h 52m", "cast": "Alex Doe, Sam Roe, Jordan Poe"},
                                   "movie_data": {"container_extension": next((f["container_extension"] for f in FILMS if str(f["stream_id"]) == q.get("vod_id")), "mp4")}})
        if a == "get_series_info":
            sid = (int(q.get("series_id", "8000")) - 8000) % len(SERIES)
            seasons = 1 + sid % 4
            eps = {str(s): [{"id": str(90000 + sid * 100 + s * 20 + e), "episode_num": e + 1,
                             "title": f"Episode {e + 1}" if e % 3 else f"A Longer Episode Title {e + 1}",
                             "container_extension": "mkv",
                             "info": {"duration": "45:00", "plot": "Something happens in this made-up episode. " * 2,
                                      "movie_image": art("poster", sid * 10 + e)}}
                            for e in range(6 + s)] for s in range(1, seasons + 1)}
            return self.send_json({"info": {"name": SERIES[sid]["name"]}, "episodes": eps})
        if a in ("get_short_epg", "get_simple_data_table"):
            with lock:
                EPG_LOG["asked"].append({"action": a, "id": q.get("stream_id")})
                EPG_LOG["now"] += 1
                EPG_LOG["most"] = max(EPG_LOG["most"], EPG_LOG["now"])
            try:
                return self.guide(a, int(q.get("stream_id") or 0), int(q.get("limit") or 4))
            finally:
                with lock:
                    EPG_LOG["now"] -= 1
        return self.send_json({})


if __name__ == "__main__":
    print(f"stand-in provider and app on http://localhost:{PORT}/")
    Server(("127.0.0.1", PORT), Handler).serve_forever()
