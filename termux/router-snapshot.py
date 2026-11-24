#!/usr/bin/env python3
"""Snapshot who is on the LAN right now, by asking the router's own admin API.

    router-snapshot.py <reason> <output.jsonl>

Appends one JSON line: {"ts": <epoch>, "reason": <reason>, "clients": [{"name","ip","mac","lease_s"}, ...]}
to <output.jsonl>, then trims it to the newest SNAPSHOT_MAX_LINES. Reason is a free-text tag (e.g.
"wedged") so later lines can be told apart by trigger without a separate index.

Why this exists: 2026-11-23, a wedge investigation found Wi-Fi congestion (from a known phone) behind
one outage, but couldn't explain a second, earlier one the same morning because nobody was awake to
check who was on the network at the time. This captures that evidence automatically, at the moment a
wedge is classified, instead of depending on a human being up at 6am with a browser.

Router: a C-Data FD514GS1-R550 ONU ("ONU Web Management System", `/get.json?module=...` /
`/post.json`). Auth is unrelated to WPA2: a plain username+md5(password) POST to /post.json
returns a bearer token, sent back as the `Authorization` header (no "Bearer " prefix) on later
GETs; a `Referer` header is required or every call is refused with "Referer is null" regardless of
the token. None of this is documented anywhere — reverse-engineered from the router's own minified
JS (2026-11-23) because its web UI has no API docs and no system log to check after the fact.

Config (private, never committed): ~/.router.json
    {"host": "192.168.101.1", "user": "admin", "pass": "admin"}

Best-effort only: never raises past main(), always exits 0/1, meant to be called backgrounded and
time-limited (`timeout 15 ... &`) from a shell loop that must not stall on a slow or unreachable
router — which, ironically, is also the condition this is trying to capture evidence of.
Exit: 0 = snapshot appended; 1 = failed (nothing written); 2 = usage.
"""
import hashlib, json, os, sys, time
import requests

CONF = os.environ.get("ROUTER_CONF", os.path.expanduser("~/.router.json"))
SNAPSHOT_MAX_LINES = 500          # a handful of wedges a day, even on a bad week, stays far under this
TIMEOUT_S = 8                     # per HTTP call; the outer `timeout` on the whole process is the real backstop


def log(msg):
    print(f"{time.strftime('%Y-%m-%d %H:%M:%S')} [router-snapshot] {msg}", flush=True)


def login(host, user, password):
    ref = {"Referer": f"http://{host}/index.html"}
    enc = hashlib.md5(password.encode("utf-8")).hexdigest()
    r = requests.post(
        f"http://{host}/post.json",
        json={"module": "login", "username": user, "encryPassword": enc},
        headers=ref, timeout=TIMEOUT_S,
    )
    r.raise_for_status()
    body = r.json()
    if body.get("code") != 0 or not body.get("token"):
        raise RuntimeError(f"login refused: {body}")
    return body["token"], ref


def client_list(host, token, ref):
    r = requests.get(
        f"http://{host}/get.json",
        params={"module": "lan_terminal_conn_inform", "page": 1, "num": 100},
        headers={**ref, "Authorization": token}, timeout=TIMEOUT_S,
    )
    r.raise_for_status()
    body = r.json()
    if body.get("code") != 0:
        raise RuntimeError(f"client list refused: {body}")
    out = []
    for c in body.get("client_list", []):
        out.append({
            "name": c.get("terminal_name"),
            "ip": c.get("terminal_ip"),
            "mac": c.get("terminal_mac"),
            "lease_s": c.get("terminal_leased_times"),
        })
    return out


def append_snapshot(path, line):
    tmp = path + ".tmp"
    old = []
    try:
        with open(path, encoding="utf-8") as f:
            old = f.readlines()
    except FileNotFoundError:
        pass
    old.append(json.dumps(line) + "\n")
    old = old[-SNAPSHOT_MAX_LINES:]
    with open(tmp, "w", encoding="utf-8") as f:
        f.writelines(old)
    os.replace(tmp, path)


def main(argv):
    if len(argv) != 3:
        print(__doc__)
        return 2
    reason, out_path = argv[1], argv[2]
    try:
        with open(CONF, encoding="utf-8") as f:
            c = json.load(f)
        token, ref = login(c["host"], c["user"], c["pass"])
        clients = client_list(c["host"], token, ref)
    except Exception as e:
        log(f"!! could not get a snapshot ({e})")
        return 1
    try:
        append_snapshot(out_path, {"ts": int(time.time()), "reason": reason, "clients": clients})
    except Exception as e:
        log(f"!! got the client list but could not write it ({e})")
        return 1
    log(f"snapshot written ({len(clients)} clients, reason={reason})")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
