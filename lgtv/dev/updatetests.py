#!/usr/bin/env python3
"""Tests the self-updater end to end, with updates signed by the real key and served from a scratch folder:
python3 -I lgtv/dev/updatetests.py"""
import importlib.util, json, os, shutil, subprocess, sys, tempfile, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))


def load(name):
    s = importlib.util.spec_from_file_location(name.replace("-", "_"), os.path.join(HERE, name + ".py"))
    m = importlib.util.module_from_spec(s)
    s.loader.exec_module(m)
    return m


rt, rel = load("runtests"), load("release-lg")
port, dbg, home = rt.free(), rt.free(), tempfile.mkdtemp(prefix="stage-update-")
box = os.path.join(home, "u")
log = open(os.path.join(home, "log"), "w")
procs = [subprocess.Popen([sys.executable, "-I", os.path.join(HERE, "standin.py"), str(port)], stdout=log, stderr=log, env=dict(os.environ, STAGE_UPDATE=box)),
         subprocess.Popen([rt.CHROME, "--headless=new", f"--remote-debugging-port={dbg}", f"--user-data-dir={home}/chrome", "--mute-audio", "--remote-allow-origins=*", "--no-first-run", "about:blank"], stdout=log, stderr=log)]
bad = 0


def mark(text):
    def change(b):
        b["js"][-1]["t"] += "\n" + text
    return change


try:
    for _ in range(100):
        try:
            page = [p for p in json.load(urllib.request.urlopen(f"http://127.0.0.1:{dbg}/json", timeout=2)) if p["type"] == "page"][0]
            urllib.request.urlopen(f"http://localhost:{port}/index.html", timeout=2).read()
            break
        except Exception:
            time.sleep(0.1)
    ws, n = rt.Ws(page["webSocketDebuggerUrl"], 60), 0

    def call(method, params):
        global n
        n += 1
        ws.send(json.dumps({"id": n, "method": method, "params": params}))
        while True:
            m = json.loads(ws.recv())
            if m.get("id") == n:
                return m.get("result", {})

    def js(x):
        r = call("Runtime.evaluate", {"expression": x, "returnByValue": True, "awaitPromise": True})
        return "ERROR " + str(r["exceptionDetails"].get("exception", {}).get("description")) if "exceptionDetails" in r else r["result"].get("value")

    def opens(wait=3.0):
        call("Page.navigate", {"url": f"http://localhost:{port}/index.html"})
        time.sleep(wait)
        return js("({b: Boot.running().build, up: Boot.updated(), mark: window.MARK || 0, home: !!document.querySelector('.hero'), sel: !!(window.Nav && Nav.current())})")

    def expect(name, got, want):
        global bad
        ok = got == want
        bad += not ok
        print(("pass  " if ok else "FAIL  ") + name + ("" if ok else f": got {got}, wanted {want}"))

    installed = {"b": 0, "up": False, "mark": 0, "home": True, "sel": True}
    opens(1)
    js(f"localStorage.setItem('stage.account', JSON.stringify({{server: location.origin, user: 'test', pass: 'test', maxConnections: 1, formats: ['ts'], alt: ''}})); localStorage.setItem('stage.updateFrom', location.origin + '/dev/update/'); 1")
    expect("starts as installed", opens(), installed)
    expect("nothing published yet", js("Update.check()"), "offline")

    rel.make(box, 100, mark("window.MARK = 100;"))
    expect("good update is taken", js("Update.check()"), "ready")
    expect("not used until the next start", js("window.MARK || 0"), 0)
    good = {"b": 100, "up": True, "mark": 100, "home": True, "sel": True}
    expect("runs at the next start", opens(), good)
    expect("its font and styles are there", js("document.fonts.load('20px Outfit').then(function (f) { return f.length === 1 && getComputedStyle(document.querySelector('.tab')).fontSize === '26px'; })"), True)
    expect("same one again: nothing to do", js("Update.check()"), "none")

    f = json.load(open(box + "/stage.json"))
    json.dump({"build": 101, "name": "x", "shell": 1}, open(box + "/version.json", "w"))
    json.dump({"payload": f["payload"].replace('"build":100', '"build":101'), "sig": f["sig"]}, open(box + "/stage.json", "w"))
    expect("tampered update is refused", js("Update.check()"), "refused")
    real, other = rel.KEY, os.path.join(home, "other.pem")
    subprocess.run(["openssl", "ecparam", "-name", "prime256v1", "-genkey", "-noout", "-out", other], check=True, capture_output=True)
    rel.KEY = other
    rel.make(box, 102, mark("window.MARK = 666;"))
    rel.KEY = real
    expect("someone else's signature is refused", js("Update.check()"), "refused")
    js("fetch('/dev/update/stage.json').then(function (r) { return r.json(); }).then(function (f) { return Boot.keep(f); })")
    expect("nor does it run when put straight into storage", opens(), installed)

    rel.make(box, 99, mark("window.MARK = 99;"))
    js("Update.check()"); opens()
    rel.make(box, 110, mark("window.MARK = 110;")); js("Update.check()"); opens()
    rel.make(box, 105, mark("window.MARK = 105;"))
    json.dump({"build": 120, "name": "x", "shell": 1}, open(box + "/version.json", "w"))
    expect("an older one passed off as new is not taken", js("Update.check()"), "none")
    expect("still on the newer", opens()["mark"], 110)
    rel.make(box, 130, lambda b: b.update(shell=2))
    expect("one that needs an install says so", js("Update.check()"), "install")

    rel.make(box, 140, lambda b: b["js"][-3].update(t="this is not ( javascript"))
    expect("a broken one is taken (its signature is good)", js("Update.check()"), "ready")
    expect("but the installed version starts instead", opens(5), installed)
    expect("and it is never taken again", js("Update.check()"), "none")

    rel.make(box, 150, mark("setTimeout(function () { document.getElementById('stage').innerHTML = ''; window.Nav = {current: function () { return null; }}; }, 300);"))
    js("Update.check()")
    for _ in range(3):
        opens(1.5)
    expect("one that goes blank is dropped after three starts", opens(), installed)

    rel.make(box, 160, mark("window.MARK = 160;"))
    expect("a later good one is taken after all that", (js("Update.check()"), opens()["mark"]), ("ready", 160))
    js("localStorage.setItem('stage.keepme', '1')")
    opens(11.5)
    expect("a working start clears the count", js("JSON.parse(localStorage.getItem('stage.bootTries')).n"), 0)
    expect("the viewer's things are untouched", js("!!Store.account() && localStorage.getItem('stage.keepme') === '1'"), True)
finally:
    for p in procs:
        p.terminate()
    for p in procs:
        p.wait(10)
    log.close()
    shutil.rmtree(home, ignore_errors=True)
print("all pass" if not bad else f"{bad} failed")
sys.exit(1 if bad else 0)
