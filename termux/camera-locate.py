#!/usr/bin/env python3
"""Find a camera by WHO it is, not by the IP it had yesterday.

    camera-locate.py probe URL                  is the camera behind URL where URL says it is?
    camera-locate.py find  URL [--exclude IP]   scan URL's /24 for the host that accepts URL's creds

URL is the camera's RTSP URL with its credentials (the RTSP_DETECT/RTSP_MAIN of its camN.env).

Why this exists (2026-09-29): the router (C-Data, no DHCP reservations, 24 h leases) gave Camara2 a
new address after it spent 40 h unplugged -- .23 became .19 -- and camN.env hardcodes the IP, so the
camera came back on, the app switched it on, and the NVR spent 8 h knocking on an empty address.

Identity = the RTSP credentials. They are random per device on these AJCloud cameras, so a DESCRIBE
that authenticates can only be THIS camera; any other host answers 401, or has no RTSP at all. The
MAC would be the nicer anchor, but Android 13 hides the ARP table from Termux (`ip neigh`: netlink
bind denied; /proc/net/arp: permission denied -- checked on the NVR phone 2026-09-30).

probe prints one verdict and exits 0 only for "ok":
    ok           RTSP answered and accepted these credentials   -> the camera is here
    denied       RTSP (or something) answered but refused them  -> ANOTHER device holds this IP
    closed       nothing listens on the port                    -> not a camera (or one still booting)
    silent       TCP accepts but no RTSP reply                  -> the known wedge shape, OR busy
    unreachable  no route / connect timed out                   -> off, unplugged, or away
find prints the single matching IP and exits 0; exit 1 = not found, 3 = ambiguous (two hosts accept
the same creds -- never guess, the caller keeps the old address). On failure it prints the reason.
"""
import hashlib, os, socket, sys, time
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import unquote, urlsplit

CONNECT_TIMEOUT = float(os.environ.get("LOCATE_CONNECT_TIMEOUT", "3"))
REPLY_TIMEOUT = float(os.environ.get("LOCATE_REPLY_TIMEOUT", "5"))
SCAN_TIMEOUT = float(os.environ.get("LOCATE_SCAN_TIMEOUT", "1.5"))   # per host, port-554 sweep
SCAN_WORKERS = int(os.environ.get("LOCATE_SCAN_WORKERS", "64"))


def parse(url):
    u = urlsplit(url)
    if u.scheme != "rtsp" or not u.hostname:
        raise ValueError(f"not an rtsp URL: {url!r}")
    port = u.port or 554
    return {"host": u.hostname, "port": port, "path": u.path or "/",
            "user": unquote(u.username or ""), "password": unquote(u.password or "")}


def with_host(t, host):
    return dict(t, host=host)


def bare_url(t):
    return f"rtsp://{t['host']}:{t['port']}{t['path']}"


def read_reply(sock):
    """One RTSP response head -> (status code, {lower-case header: [values]}). None = no reply."""
    sock.settimeout(REPLY_TIMEOUT)
    buf = b""
    while b"\r\n\r\n" not in buf and len(buf) < 16384:
        try:
            chunk = sock.recv(4096)
        except (socket.timeout, OSError):
            break
        if not chunk:
            break
        buf += chunk
    if not buf:
        return None
    lines = buf.split(b"\r\n\r\n", 1)[0].decode("latin-1").split("\r\n")
    parts = lines[0].split(" ", 2)
    if len(parts) < 2 or not parts[0].startswith("RTSP/") or not parts[1].isdigit():
        return 0, {}                     # something answered, and it is not an RTSP server
    headers = {}
    for ln in lines[1:]:
        if ":" in ln:
            k, v = ln.split(":", 1)
            headers.setdefault(k.strip().lower(), []).append(v.strip())
    return int(parts[1]), headers


def auth_params(value):
    """'Digest realm="x", nonce="y", qop=auth' -> ('digest', {'realm': 'x', ...})."""
    scheme, _, rest = value.partition(" ")
    params, key, val, quoted, cur = {}, "", "", False, ""
    for ch in rest + ",":
        if ch == '"':
            quoted = not quoted
        elif ch == "," and not quoted:
            if "=" in cur:
                key, val = cur.split("=", 1)
                params[key.strip().lower()] = val.strip().strip('"')
            cur = ""
        else:
            cur += ch
    return scheme.lower(), params


def md5(s):
    return hashlib.md5(s.encode()).hexdigest()


def authorization(t, challenges, method="DESCRIBE"):
    """The Authorization header for the strongest scheme offered (Digest, else Basic); None if neither."""
    uri = bare_url(t)
    offers = [auth_params(c) for c in challenges]
    for scheme, p in offers:
        if scheme == "digest" and "nonce" in p:
            ha1 = md5(f"{t['user']}:{p.get('realm', '')}:{t['password']}")
            ha2 = md5(f"{method}:{uri}")
            fields = [f'username="{t["user"]}"', f'realm="{p.get("realm", "")}"',
                      f'nonce="{p["nonce"]}"', f'uri="{uri}"']
            if "auth" in [q.strip() for q in p.get("qop", "").split(",")]:
                cnonce, nc = md5(str(time.time()))[:16], "00000001"
                resp = md5(f"{ha1}:{p['nonce']}:{nc}:{cnonce}:auth:{ha2}")
                fields += ["qop=auth", f"nc={nc}", f'cnonce="{cnonce}"']
            else:
                resp = md5(f"{ha1}:{p['nonce']}:{ha2}")
            fields.append(f'response="{resp}"')
            if "opaque" in p:
                fields.append(f'opaque="{p["opaque"]}"')
            return "Digest " + ", ".join(fields)
    for scheme, _ in offers:
        if scheme == "basic":
            import base64
            tok = base64.b64encode(f"{t['user']}:{t['password']}".encode()).decode()
            return "Basic " + tok
    return None


def connect(t):
    return socket.create_connection((t["host"], t["port"]), timeout=CONNECT_TIMEOUT)


def describe(sock, t, cseq, auth=None):
    req = f"DESCRIBE {bare_url(t)} RTSP/1.0\r\nCSeq: {cseq}\r\nAccept: application/sdp\r\n"
    if auth:
        req += f"Authorization: {auth}\r\n"
    sock.sendall((req + "\r\n").encode())
    return read_reply(sock)


def probe(t):
    try:
        sock = connect(t)
    except ConnectionRefusedError:
        return "closed"
    except OSError:
        return "unreachable"
    try:
        r = describe(sock, t, 1)
        if r is None:
            return "silent"
        code, headers = r
        if code == 200:
            return "ok"
        if code != 401:
            return "denied"
        auth = authorization(t, headers.get("www-authenticate", []))
        if not auth:
            return "denied"
        r = describe(sock, t, 2, auth)
        if r is None:                     # some servers close after the 401: retry on a fresh socket
            sock.close()
            sock = connect(t)
            r = describe(sock, t, 1, auth)
        if r is None:
            return "silent"
        return "ok" if r[0] == 200 else "denied"
    except OSError:
        return "unreachable"
    finally:
        try:
            sock.close()
        except OSError:
            pass


def port_open(host, port, timeout=None):
    try:
        socket.create_connection((host, port), timeout=timeout or SCAN_TIMEOUT).close()
        return True
    except OSError:
        return False


def candidates(t, exclude, timeout=None):
    """Every host of t's /24 with the RTSP port open, minus the excluded ones."""
    prefix = t["host"].rsplit(".", 1)[0]
    hosts = [f"{prefix}.{i}" for i in range(1, 255)]
    hosts = [h for h in hosts if h not in exclude]
    with ThreadPoolExecutor(max_workers=SCAN_WORKERS) as ex:
        open_ = list(ex.map(lambda h: port_open(h, t["port"], timeout), hosts))
    return [h for h, o in zip(hosts, open_) if o]


def find(t, exclude, scan=candidates, check=probe):
    """-> (exit code, ip or message). Only an unambiguous single match counts.

    Two passes, the second slower: the links here are weak (pings to a camera spike past 800 ms), and
    one unlucky sweep costs a whole RELOCATE_EVERY of not recording. Live on 2026-09-30 the first
    watchdog attempt missed a camera that six manual sweeps a minute later all found. A host that
    answers "silent"/"unreachable" gets a second probe for the same reason; "denied" is an answer."""
    seen = {}
    for timeout in (SCAN_TIMEOUT, SCAN_TIMEOUT * 2):
        hits = []
        for h in scan(t, exclude, timeout):
            v = check(with_host(t, h))
            if v in ("silent", "unreachable"):
                v = check(with_host(t, h))
            seen[h] = v
            if v == "ok":
                hits.append(h)
        if hits:
            break
    if len(hits) == 1:
        return 0, hits[0]
    if not hits:
        detail = ", ".join(f"{h}={v}" for h, v in sorted(seen.items())) or "no RTSP host on the /24"
        return 1, f"not found ({detail})"
    return 3, "ambiguous: " + " ".join(hits)


def main(argv):
    if len(argv) < 3 or argv[1] not in ("probe", "find"):
        print(__doc__.strip().splitlines()[2], file=sys.stderr)
        return 2
    try:
        t = parse(argv[2])
    except ValueError as e:
        print(e, file=sys.stderr)
        return 2
    if argv[1] == "probe":
        v = probe(t)
        print(v)
        return 0 if v == "ok" else 1
    exclude = set()
    rest = argv[3:]
    while rest:
        if rest[0] == "--exclude" and len(rest) > 1:
            exclude.add(rest[1]); rest = rest[2:]
        else:
            print(f"unknown argument {rest[0]!r}", file=sys.stderr)
            return 2
    rc, out = find(t, exclude)
    print(out)          # the IP on success, the reason otherwise; the exit code says which
    return rc


if __name__ == "__main__":
    sys.exit(main(sys.argv))
