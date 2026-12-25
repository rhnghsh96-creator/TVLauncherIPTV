#!/usr/bin/env python3
"""Runs every test file against the stand-in, side by side: each gets its own stand-in, port and headless Chrome, so
none can disturb another. Never touches a TV or a real provider.

    python3 -I lgtv/dev/runtests.py [play app feature guide sports]
"""
import base64, json, os, re, shutil, socket, subprocess, sys, tempfile, threading, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
src = open(os.path.join(HERE, "inspect.py")).read()
ns = {"base64": base64, "json": json, "os": os, "socket": socket}
import struct
ns["struct"] = struct
exec(src[src.index("class Ws:"):src.index("class websocket:")], ns)          # the small WebSocket client
Ws = ns["Ws"]
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
SUITES = {"play1": ("playtests", "PlayTests", 0), "play2": ("playtests", "PlayTests", 1), "play3": ("playtests", "PlayTests", 2),
          "app": ("apptests", "AppTests", None), "feature1": ("featuretests", "FeatureTests", 0), "feature2": ("featuretests", "FeatureTests", 1),
          "guide": ("guidetests", "GuideTests", None), "sports": ("sportstests", "SportsTests", None)}
PARTS = {"play": 3, "feature": 2}
UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36"


def free():
    s = socket.socket(); s.bind(("127.0.0.1", 0)); p = s.getsockname()[1]; s.close(); return p


def run(name, out):
    file, obj, part = SUITES[name]
    port, dbg, home = free(), free(), tempfile.mkdtemp(prefix="stage-test-")
    log = open(os.path.join(home, "log"), "w")
    procs = [subprocess.Popen([sys.executable, "-I", os.path.join(HERE, "standin.py"), str(port)], stdout=log, stderr=log)]
    try:
        procs.append(subprocess.Popen([CHROME, "--headless=new", f"--remote-debugging-port={dbg}", f"--user-data-dir={home}/chrome", "--window-size=1920,1080",
                                       "--mute-audio", "--autoplay-policy=no-user-gesture-required", "--remote-allow-origins=*", "--no-first-run", f"--user-agent={UA}", "about:blank"], stdout=log, stderr=log))
        page = None
        for _ in range(100):
            try:
                page = [p for p in json.load(urllib.request.urlopen(f"http://127.0.0.1:{dbg}/json", timeout=2)) if p["type"] == "page"][0]
                urllib.request.urlopen(f"http://localhost:{port}/index.html", timeout=2).read()
                break
            except Exception:
                time.sleep(0.1)
        ws, n = Ws(page["webSocketDebuggerUrl"], 60), [0]

        def call(method, params):
            n[0] += 1
            ws.send(json.dumps({"id": n[0], "method": method, "params": params}))
            while True:
                m = json.loads(ws.recv())
                if m.get("id") == n[0]:
                    return m.get("result", {})

        def js(x):
            r = call("Runtime.evaluate", {"expression": x, "returnByValue": True, "awaitPromise": True})
            if "exceptionDetails" in r:
                raise RuntimeError(r["exceptionDetails"].get("exception", {}).get("description", "error"))
            return r["result"].get("value")

        call("Emulation.setDeviceMetricsOverride", {"width": 1920, "height": 1080, "deviceScaleFactor": 1, "mobile": False})   # exactly a TV's screen
        call("Page.navigate", {"url": f"http://localhost:{port}/index.html"})
        time.sleep(1)
        js("localStorage.setItem('stage.account', JSON.stringify({server: location.origin, user: 'test', pass: 'test', maxConnections: 1, formats: ['ts'], alt: ''})); 1")
        call("Page.navigate", {"url": f"http://localhost:{port}/index.html"})
        time.sleep(4)
        pick = "undefined"
        if part is not None:
            of = PARTS[re.sub(r"\d", "", name)]
            pick = f"{obj}.names.filter(function (_, i) {{ return i % {of} === {part}; }})"
        js(f"import('/dev/{file}.js').then(function () {{ window.OUT = null; {obj}.run({pick}).then(function (r) {{ window.OUT = r; }}, function (e) {{ window.OUT = {{ERROR: String(e)}}; }}); return 1; }})")
        end = time.time() + 240
        while time.time() < end:
            time.sleep(1)
            r = js("window.OUT")
            if r:
                out[name] = r
                return
        out[name] = {"ERROR": "did not finish in 4 minutes"}
    except Exception as e:
        out[name] = {"ERROR": repr(e)[:300]}
    finally:
        for p in procs:
            p.terminate()
        for p in procs:
            try:
                p.wait(5)
            except subprocess.TimeoutExpired:
                p.kill()
        log.close()
        shutil.rmtree(home, ignore_errors=True)


def main():
    want = sys.argv[1:] or ["play", "app", "feature", "guide", "sports"]
    names = [s for s in SUITES if re.sub(r"\d", "", s) in want or s in want]
    out, t0 = {}, time.time()
    threads = [threading.Thread(target=run, args=(s, out)) for s in names]
    for t in threads:
        t.start()
        time.sleep(0.4)
    for t in threads:
        t.join()
    total = bad = 0
    for s in names:
        r = out.get(s, {"ERROR": "nothing came back"})
        total += len(r)
        for k, v in r.items():
            if not str(v).startswith("pass"):
                bad += 1
                print(f"{s}: {k}: {v}")
    print(f"{total - bad} of {total} pass, in {time.time() - t0:.0f} s")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
