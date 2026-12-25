#!/usr/bin/env python3
"""Talks to the app running on an LG TV in Developer Mode through its web inspector (port 9998).

    inspect.py <tv-address> eval  "<javascript expression>"     evaluates it in the app's page, prints the result
    inspect.py <tv-address> log   [seconds]                      prints console messages and errors for a while
    inspect.py <tv-address> shot  <out.png>                      a screenshot of the app's page

Never evaluate anything that reads the viewer's account (localStorage 'stage.account'): results are printed.
"""
import base64
import json
import sys
import time
import urllib.request

import os
import socket
import struct


class Ws:
    """A small WebSocket client (text frames only): enough for the inspector, with no package to install."""

    def __init__(self, url, timeout=20):
        host, rest = url[len("ws://"):].split("/", 1)
        h, _, port = host.partition(":")
        self.s = socket.create_connection((h, int(port or 80)), timeout=timeout)
        key = base64.b64encode(os.urandom(16)).decode()
        self.s.sendall((f"GET /{rest} HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                        f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n").encode())
        head = b""
        while b"\r\n\r\n" not in head:
            head += self.s.recv(1)
        if b" 101 " not in head.split(b"\r\n")[0]:
            raise RuntimeError("inspector refused: " + head.split(b"\r\n")[0].decode(errors="replace"))
        self.buf = b""

    def settimeout(self, t):
        self.s.settimeout(t)

    def send(self, text):
        data = text.encode()
        head = bytearray([0x81])
        n = len(data)
        if n < 126:
            head.append(0x80 | n)
        elif n < 65536:
            head += bytes([0x80 | 126]) + struct.pack(">H", n)
        else:
            head += bytes([0x80 | 127]) + struct.pack(">Q", n)
        mask = os.urandom(4)
        self.s.sendall(bytes(head) + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))

    def _read(self, n):
        while len(self.buf) < n:
            chunk = self.s.recv(65536)
            if not chunk:
                raise ConnectionError("inspector closed")
            self.buf += chunk
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def recv(self):
        msg = b""
        while True:
            b1, b2 = self._read(2)
            n = b2 & 0x7F
            if n == 126:
                n = struct.unpack(">H", self._read(2))[0]
            elif n == 127:
                n = struct.unpack(">Q", self._read(8))[0]
            payload = self._read(n)
            op = b1 & 0x0F
            if op == 8:
                raise ConnectionError("inspector closed")
            if op == 9:
                continue
            msg += payload
            if b1 & 0x80:
                return msg.decode(errors="replace")

    def close(self):
        self.s.close()


class websocket:
    WebSocketTimeoutException = socket.timeout

    @staticmethod
    def create_connection(url, timeout=20):
        return Ws(url, timeout)

TV = sys.argv[1]
CMD = sys.argv[2] if len(sys.argv) > 2 else "eval"
ARG = sys.argv[3] if len(sys.argv) > 3 else ""
if ARG.startswith("@"):                       # @file: the expression is read from that file
    ARG = open(ARG[1:]).read()


def page_ws():
    pages = json.load(urllib.request.urlopen(f"http://{TV}:9998/json", timeout=8))
    for p in pages:
        if p.get("type") == "page" and "com.tvhome.stage" in p.get("url", ""):
            return p["webSocketDebuggerUrl"]
    sys.exit("Stage is not open on the TV (no inspectable page)")


def main():
    ws = websocket.create_connection(page_ws(), timeout=20)
    n = [0]

    def send(method, params=None):
        n[0] += 1
        ws.send(json.dumps({"id": n[0], "method": method, "params": params or {}}))
        return n[0]

    def wait(want_id):
        while True:
            m = json.loads(ws.recv())
            if m.get("id") == want_id:
                return m
            if "method" in m:
                show(m)

    def show(m):
        if m["method"] == "Runtime.consoleAPICalled":
            args = " ".join(str(a.get("value", a.get("description", ""))) for a in m["params"]["args"])
            print(f"[console.{m['params']['type']}] {args}")
        elif m["method"] == "Runtime.exceptionThrown":
            d = m["params"]["exceptionDetails"]
            print(f"[exception] {d.get('text')} {d.get('exception', {}).get('description', '')}")
        elif m["method"] == "Log.entryAdded":
            e = m["params"]["entry"]
            print(f"[{e.get('source')}/{e.get('level')}] {e.get('text')} {e.get('url', '')}")

    if CMD == "eval":
        ws.settimeout(180)
        send("Runtime.enable")
        r = wait(send("Runtime.evaluate", {"expression": ARG, "returnByValue": True, "awaitPromise": True}))
        res = r.get("result", {})
        if "exceptionDetails" in res:
            print("exception:", res["exceptionDetails"].get("exception", {}).get("description"))
        else:
            v = res.get("result", {})
            print(json.dumps(v.get("value"), indent=1) if "value" in v else v.get("description", v.get("type")))
    elif CMD == "log":
        send("Runtime.enable")
        send("Log.enable")
        end = time.time() + float(ARG or 10)
        ws.settimeout(1)
        while time.time() < end:
            try:
                m = json.loads(ws.recv())
                if "method" in m:
                    show(m)
            except websocket.WebSocketTimeoutException:
                pass
    elif CMD == "net":
        # What servers answer while an expression runs: status, host, headers. Paths are never printed (they hold the account).
        import re as _re
        def where(u):
            """Scheme and part of the host only. Anything not understood completely is hidden, never passed through."""
            m = _re.fullmatch(r"(https?)://([A-Za-z0-9.-]+)(:\\d+)?(/.*)?", u or "", _re.S)
            if m:
                return f"{m.group(1)}://{m.group(2)[:3]}***{m.group(3) or ''}"
            return "(address with no host)" if _re.match(r"https?:///", u or "") else "(address hidden)"
        keep = ("content-type", "content-length", "content-range", "accept-ranges", "server", "access-control-allow-origin")
        heads = lambda h: {k.lower(): (where(v) if k.lower() == "location" else v) for k, v in (h or {}).items() if k.lower() in keep + ("location",)}
        ws.settimeout(60)
        send("Network.enable")
        want = send("Runtime.evaluate", {"expression": ARG, "returnByValue": True, "awaitPromise": True})
        while True:
            m = json.loads(ws.recv())
            q = m.get("params", {})
            if m.get("method") == "Network.requestWillBeSent" and q.get("redirectResponse"):
                r = q["redirectResponse"]
                print("  redirect", r["status"], where(r["url"]), "->", where(q["request"]["url"]), heads(r.get("headers")))
            elif m.get("method") == "Network.responseReceived":
                r = q["response"]
                print("  answer", r["status"], where(r["url"]), r.get("protocol"), heads(r.get("headers")))
            elif m.get("method") == "Network.loadingFailed":
                print("  failed", q.get("errorText"), q.get("blockedReason", ""), json.dumps(q.get("corsErrorStatus", ""))[:120])
            elif m.get("id") == want:
                print(json.dumps(m["result"].get("result", {}).get("value"), indent=1))
                break
    elif CMD == "shot":
        r = wait(send("Page.captureScreenshot", {"format": "png"}))
        open(ARG, "wb").write(base64.b64decode(r["result"]["data"]))
        print(ARG)
    ws.close()


if __name__ == "__main__":
    main()
