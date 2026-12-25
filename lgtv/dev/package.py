#!/usr/bin/env python3
"""Packages Stage for LG as a webOS .ipk (what LG's ares-package makes), without Node.

    python3 -I lgtv/dev/package.py [out-folder] [--person <folder>]   → <out>/com.tvhome.stage_<version>_all.ipk

--person names a private folder (never in the repository) with person.json {name, place: {name, lat, lon, country}}
and face.jpg; the package then carries js/person.js with them, so the TV greets its owner by name with their
photo. Without it the package carries no one.

An .ipk is an `ar` archive: debian-binary, control.tar.gz (the control file) and data.tar.gz (the app under
usr/palm/applications/<id>/). The dev/ folder is left out.
"""
import io
import json
import os
import sys
import tarfile
import time

import base64

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ARGS = sys.argv[1:]
PERSON = ARGS[ARGS.index("--person") + 1] if "--person" in ARGS else None
REST = [a for i, a in enumerate(ARGS) if a != "--person" and (i == 0 or ARGS[i - 1] != "--person")]
OUT = REST[0] if REST else os.path.join(APP, "dist")


def person_js():
    """js/person.js for a private folder: the name and place, and the photo as a data URL."""
    if not PERSON:
        return None
    info = json.load(open(os.path.join(PERSON, "person.json")))
    face = os.path.join(PERSON, "face.jpg")
    if os.path.exists(face):
        info["face"] = "data:image/jpeg;base64," + base64.b64encode(open(face, "rb").read()).decode()
    return ("// Made by dev/package.py from a private folder: never in the repository.\nwindow.PERSON = "
            + json.dumps(info) + ";\n").encode()


def tgz(members):
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:gz", format=tarfile.GNU_FORMAT) as t:
        for name, data, mode in members:
            info = tarfile.TarInfo(name)
            info.mtime = int(time.time())
            info.uid = info.gid = 0
            info.uname = info.gname = "root"
            if data is None:
                info.type = tarfile.DIRTYPE
                info.mode = 0o755
                t.addfile(info)
            else:
                info.size = len(data)
                info.mode = mode
                t.addfile(info, io.BytesIO(data))
    return buf.getvalue()


def ar(entries):
    out = io.BytesIO()
    out.write(b"!<arch>\n")
    for name, data in entries:
        head = f"{name:<16}{int(time.time()):<12}{0:<6}{0:<6}{'100644':<8}{len(data):<10}`\n"
        out.write(head.encode())
        out.write(data)
        if len(data) % 2:
            out.write(b"\n")
    return out.getvalue()


def main():
    info = json.load(open(os.path.join(APP, "appinfo.json")))
    app_id, version = info["id"], info["version"]
    base = f"usr/palm/applications/{app_id}"
    members, dirs = [], set()

    def add_dir(d):
        parts = d.split("/")
        for i in range(1, len(parts) + 1):
            p = "/".join(parts[:i])
            if p and p not in dirs:
                dirs.add(p)
                members.append(("./" + p, None, 0o755))

    add_dir(base)
    # What this install is, so that only newer updates replace it.
    add_dir(base + "/js")
    num = int(time.strftime("%y%m%d%H%M", time.gmtime()))
    members.append(("./" + base + "/js/build.js", ("window.STAGE_BUILD = " + json.dumps({"build": num, "name": version}) + ";\n").encode(), 0o644))
    pj = person_js()
    if pj:
        add_dir(base + "/js")
        members.append(("./" + base + "/js/person.js", pj, 0o644))
    for root, subdirs, files in os.walk(APP):
        rel = os.path.relpath(root, APP)
        subdirs[:] = sorted(s for s in subdirs if not (rel == "." and s in ("dev", "dist", "private", "service", "update")) and not s.startswith("."))
        for f in sorted(files):
            if f.startswith(".") or (rel == "js" and f in ("person.js", "build.js")):
                continue
            path = os.path.join(root, f)
            target = base + ("" if rel == "." else "/" + rel) + "/" + f
            add_dir(os.path.dirname(target))
            members.append(("./" + target, open(path, "rb").read(), 0o644))
    # The helper service (type on your phone), and the note that tells the TV this package has one.
    sdir, sid = os.path.join(APP, "service"), app_id + ".phone"
    if os.path.isdir(sdir):
        add_dir(f"usr/palm/services/{sid}")
        for f in sorted(os.listdir(sdir)):
            members.append((f"./usr/palm/services/{sid}/{f}", open(os.path.join(sdir, f), "rb").read(), 0o644))
        add_dir(f"usr/palm/packages/{app_id}")
        note = {"app": app_id, "id": app_id, "loc_name": info["title"], "services": [sid], "vendor": info["vendor"], "version": version}
        members.append((f"./usr/palm/packages/{app_id}/packageinfo.json", json.dumps(note, indent=2).encode(), 0o644))
    size = sum(len(m[1]) for m in members if m[1])
    control = (f"Package: {app_id}\nVersion: {version}\nSection: misc\nPriority: optional\nArchitecture: all\n"
               f"Installed-Size: {size // 1024 + 1}\nMaintainer: TV Home\nDescription: {info['title']}\n"
               f"webOS-Package-Format-Version: 2\nwebOS-Packager-Version: x.y.x\n").encode()
    ipk = ar([("debian-binary", b"2.0\n"),
              ("control.tar.gz", tgz([("./control", control, 0o644)])),
              ("data.tar.gz", tgz(members))])
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, f"{app_id}_{version}_all.ipk")
    open(path, "wb").write(ipk)
    print(path)


if __name__ == "__main__":
    main()
