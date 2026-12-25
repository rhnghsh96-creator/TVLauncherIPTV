#!/usr/bin/env python3
"""Makes a signed update for Stage on LG TVs: lgtv/update/stage.json and version.json, which TVs read from GitHub.

    python3 -I lgtv/dev/release-lg.py [out-folder] [--build N]

Signed with ~/.tvhome/lg/update_key.pem (ECDSA P-256), which never leaves this computer: TVs run nothing without its
signature. Lose the key and TVs need one install by computer to learn a new one, so keep a copy somewhere safe.
Carries the shared app only: no person.js, no service, no icons (those come with an install, see SHELL in boot.js).
"""
import base64, json, os, re, subprocess, sys, tempfile, time

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KEY = os.path.expanduser("~/.tvhome/lg/update_key.pem")


def read(p):
    return open(os.path.join(APP, p), encoding="utf-8").read()


def sign(data):
    with tempfile.NamedTemporaryFile() as f:
        f.write(data); f.flush()
        der = subprocess.run(["openssl", "dgst", "-sha256", "-sign", KEY, f.name], check=True, capture_output=True).stdout
    # DER SEQUENCE of two INTEGERs -> the 64 bytes WebCrypto wants
    at, out = 2, b""
    for _ in range(2):
        n = der[at + 1]
        out += der[at + 2:at + 2 + n].lstrip(b"\0").rjust(32, b"\0")
        at += 2 + n
    return base64.b64encode(out).decode()


def build_number():
    return int(time.strftime("%y%m%d%H%M", time.gmtime()))


def make(out, build=None, change=None):
    boot = read("js/boot.js")
    names = re.findall(r"'([^']+)'", re.search(r"var FILES = \[(.*?)\];", boot, re.S).group(1))
    css = re.findall(r"'([^']+)'", re.search(r"var STYLES = \[(.*?)\];", boot, re.S).group(1))
    info = json.loads(read("appinfo.json"))
    body = {"build": build or build_number(), "name": info["version"], "shell": int(re.search(r"var SHELL = (\d+)", boot).group(1)),
            "css": "\n".join(read(c) for c in css).replace("../fonts/", "fonts/"), "js": [{"n": n, "t": read(n)} for n in names]}
    if change:
        change(body)
    payload = json.dumps(body, ensure_ascii=False, separators=(",", ":"))
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "stage.json"), "w", encoding="utf-8") as f:
        json.dump({"payload": payload, "sig": sign(payload.encode())}, f, ensure_ascii=False)
    with open(os.path.join(out, "version.json"), "w") as f:
        json.dump({"build": body["build"], "name": body["name"], "shell": body["shell"]}, f)
    return body


if __name__ == "__main__":
    a = sys.argv[1:]
    n = int(a[a.index("--build") + 1]) if "--build" in a else None
    rest = [x for i, x in enumerate(a) if x != "--build" and (i == 0 or a[i - 1] != "--build")]
    b = make(rest[0] if rest else os.path.join(APP, "update"), n)
    print(f"{b['name']} build {b['build']}, {sum(len(j['t']) for j in b['js']) // 1024} KB of code")
