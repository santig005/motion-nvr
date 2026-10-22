#!/usr/bin/env python3
"""Tests for camera-locate.py against fake RTSP servers on localhost. The verdict drives an env
rewrite on the NVR, so "this is NOT our camera" is asserted as carefully as "it is".
Run: python termux/tests/test-camera-locate.py
"""
import hashlib, importlib.util, os, re, socket, sys, threading

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("camera_locate", os.path.join(HERE, "..", "camera-locate.py"))
cl = importlib.util.module_from_spec(spec); spec.loader.exec_module(cl)
cl.REPLY_TIMEOUT = 1.0

REALM, NONCE = "ALFRTSP", "abc123"


def md5(s): return hashlib.md5(s.encode()).hexdigest()


def serve(handler):
    """One-shot-per-connection TCP server on a free localhost port; returns the port."""
    srv = socket.socket(); srv.bind(("127.0.0.1", 0)); srv.listen(8)
    def loop():
        while True:
            try:
                c, _ = srv.accept()
            except OSError:
                return
            threading.Thread(target=handler, args=(c,), daemon=True).start()
    threading.Thread(target=loop, daemon=True).start()
    return srv.getsockname()[1]


def recv_req(c):
    buf = b""
    while b"\r\n\r\n" not in buf:
        d = c.recv(4096)
        if not d: return None
        buf += d
    return buf.decode()


def camera(user, pw, close_after_401=False):
    """AJCloud-like: 401 + Digest challenge, then 200 only for the right digest response."""
    def h(c):
        with c:
            while True:
                req = recv_req(c)
                if req is None: return
                cseq = re.search(r"CSeq: (\d+)", req).group(1)
                m = re.search(r'response="([0-9a-f]+)".*', req)
                uri = re.search(r'uri="([^"]+)"', req)
                if m and uri:
                    good = md5(f"{md5(f'{user}:{REALM}:{pw}')}:{NONCE}:{md5('DESCRIBE:' + uri.group(1))}")
                    code = "200 OK" if m.group(1) == good else "401 Unauthorized"
                    c.sendall(f"RTSP/1.0 {code}\r\nCSeq: {cseq}\r\n\r\n".encode())
                    if code.startswith("401"): return
                    continue
                c.sendall((f"RTSP/1.0 401 Unauthorized\r\nCSeq: {cseq}\r\n"
                           f'WWW-Authenticate: Digest realm="{REALM}", nonce="{NONCE}"\r\n\r\n').encode())
                if close_after_401: return
    return h


def silent(c):
    recv_req(c); threading.Event().wait(3); c.close()


def http_box(c):
    with c:
        recv_req(c); c.sendall(b"HTTP/1.1 400 Bad Request\r\n\r\n")


PASS = FAIL = 0
def eq(label, want, got):
    global PASS, FAIL
    if want == got: PASS += 1; print(f"  ✓ {label}")
    else: FAIL += 1; print(f"  ✗ {label}\n      expected: {want}\n      actual:   {got}")

def url(port, user="fuMLrMKj", pw="kR%40P3", host="127.0.0.1"):
    return cl.parse(f"rtsp://{user}:{pw}@{host}:{port}/live/ch1")

cam = serve(camera("fuMLrMKj", "kR@P3"))              # password with '@', percent-encoded in the URL
eq("our camera, right creds → ok", "ok", cl.probe(url(cam)))
eq("a DIFFERENT camera (our creds are wrong there) → denied", "denied", cl.probe(url(cam, pw="nope")))
eq("server that hangs up after the 401 → retried on a fresh socket → ok", "ok",
   cl.probe(url(serve(camera("fuMLrMKj", "kR@P3", close_after_401=True)))))
eq("something answers, but not RTSP → denied", "denied", cl.probe(url(serve(http_box))))
eq("TCP accepts, no reply (the wedge shape) → silent", "silent", cl.probe(url(serve(silent))))

s = socket.socket(); s.bind(("127.0.0.1", 0)); free = s.getsockname()[1]; s.close()
eq("nothing listening → closed", "closed", cl.probe(url(free)))

# find(): exactly one host may accept the creds; anything else keeps the old address.
fake = {"10.0.0.5": "ok", "10.0.0.7": "denied", "10.0.0.9": "silent"}
scan = lambda t, ex, timeout=None: [h for h in fake if h not in ex]
check = lambda t: fake[t["host"]]
t = url(554, host="10.0.0.23")
eq("one match → its IP", (0, "10.0.0.5"), cl.find(t, set(), scan, check))
rc, msg = cl.find(t, {"10.0.0.5"}, scan, check)
eq("excluded hosts are not considered", 1, rc)
eq("…and a miss says what it saw (for the watchdog log)", "not found (10.0.0.7=denied, 10.0.0.9=silent)", msg)
fake["10.0.0.9"] = "ok"
eq("two hosts accept the same creds → ambiguous, rc 3", 3, cl.find(t, set(), scan, check)[0])

# 2026-09-30, live: the first watchdog sweep missed a camera that six manual sweeps then found. One
# unlucky sweep must not cost a whole RELOCATE_EVERY of not recording.
passes = []
def flaky_scan(t, ex, timeout=None):
    passes.append(timeout)
    return [] if len(passes) == 1 else ["10.0.0.5"]       # port-554 connect times out the first time
eq("a sweep that misses is repeated, more patiently", (0, "10.0.0.5"),
   cl.find(t, set(), flaky_scan, lambda t: "ok"))
eq("…the second pass waits longer", True, passes[1] > passes[0])
answers = iter(["unreachable", "ok"])
eq("a camera whose first DESCRIBE times out gets a second probe", (0, "10.0.0.5"),
   cl.find(t, set(), lambda t, ex, timeout=None: ["10.0.0.5"], lambda t: next(answers)))
calls = []
eq("…but 'denied' is an answer, not a flake (probed once per pass)", 1,
   cl.find(t, set(), lambda t, ex, timeout=None: ["10.0.0.7"], lambda t: calls.append(1) or "denied")[0])
eq("…two passes, one probe each", 2, len(calls))

orig = cl.port_open
seen = []
cl.port_open = lambda h, p, timeout=None: seen.append(h) or h == "10.0.0.5"
eq("…and only open hosts become candidates", ["10.0.0.5"], cl.candidates(t, {"10.0.0.23"}))
eq("…the whole /24 but the excluded host was swept", (253, "10.0.0.23" in seen), (len(seen), False))
cl.port_open = orig

eq("usage error → 2", 2, cl.main(["x", "nope", "rtsp://a@b/c"]))
eq("non-rtsp URL → 2", 2, cl.main(["x", "probe", "http://a/b"]))

print(f"\n{PASS} passed, {FAIL} failed")
sys.exit(1 if FAIL else 0)
