#!/usr/bin/env python3
"""Charge the NVR phone through a CozyLife smart plug, over the LAN only (no cloud, no key).

    phone-power.py status     print the plug's state and the phone's battery
    phone-power.py on|off     switch the plug
    phone-power.py auto       one control pass: charge below LOW, stop at HIGH (run by watchdog.sh)

Why: the phone used to charge on a fixed Smart-plug schedule (18:20-04:00), and on 2026-10-21 at
22:56 -- inside that window -- the plug was OFF and the phone was discharging at 44 %. A schedule
can't see the battery; the phone can. So the phone asks for power itself:

    battery <= LOW  (default 35)  -> plug ON
    battery >= HIGH (default 85)  -> plug OFF
    in between                    -> leave the plug as it is (the plug's state IS the hysteresis memory)
    battery unreadable            -> plug ON  (charging too long is harmless; dying is not)

LOW is 35 to match the app's low-battery alert (< 35 % and not charging): with the plug doing its
job that alert never fires, so when it does it means "the automatic charge failed", not "routine".

The one thing this CANNOT cover: a phone that is already dead (or offline) can't switch its own
charger on. Keep a short daily schedule in the CozyLife app as the backstop.

CozyLife local protocol (verified 2026-10-21 on pid O28YAL, fw 1.0.2): TCP 5555, one JSON line each
way, no auth. cmd 0 = device info (did, mac), cmd 2 = query, cmd 3 = set. Attr "1" is the relay:
write 255 for on / 0 for off; it reads back 1 / 0.

Config (private, never committed): ~/.phone-plug.json   {"did": "...", "ip": "192.168.101.30"}
The router has no DHCP reservations, so the plug is identified by its did, not its IP: if the saved
IP doesn't answer as that did, the /24 is swept on port 5555 and the new IP is remembered.
Exit: 0 = ok (auto: nothing to do or action confirmed); 1 = failed; 2 = usage.
"""
import concurrent.futures, json, os, socket, subprocess, sys, time

CONF = os.environ.get("PHONE_PLUG_CONF", os.path.expanduser("~/.phone-plug.json"))
STATE = os.environ.get("PHONE_PLUG_STATE", os.path.expanduser("~/.phone-plug.state"))
EVENTS = os.environ.get("PHONE_PLUG_EVENTS", "/sdcard/Movies/Camaras/events.jsonl")
# Published every auto pass for the app (rides cloud-sync's *.json lane, like sync_status.json): plug
# state, the last switch, any live problem. A stale `updated` means this controller stopped running.
STATUS = os.environ.get("PHONE_PLUG_STATUS", "/sdcard/Movies/Camaras/charger.json")
LOW = int(os.environ.get("PHONE_CHARGE_LOW", "35"))
HIGH = int(os.environ.get("PHONE_CHARGE_HIGH", "85"))
PORT, ATTR_SWITCH, ON, OFF = 5555, "1", 255, 0


def log(msg):
    print(f"{time.strftime('%Y-%m-%d %H:%M:%S')} [charger] {msg}", flush=True)


def event(ev, msg):
    """One line in the global events.jsonl (same shape cloud-sync.sh writes; the phone, not a camera)."""
    try:
        with open(EVENTS, "a", encoding="utf-8") as f:
            f.write(json.dumps({"ts": int(time.time()), "cam": None, "svc": "charger", "ev": ev, "msg": msg},
                               separators=(",", ":")) + "\n")
    except OSError:
        pass


def ask(ip, cmd, msg, timeout=4.0, tries=3):
    """One request to the plug, retried. Measured from the NVR phone on 2026-10-22: ~1 in 6 requests to
    this plug (-72 dBm) simply times out, and a pass makes 2-3 of them, so without retries the plug
    read as 'unreachable' every few passes. A refusal (res != 0) is an answer, not a glitch: no retry."""
    last = None
    for n in range(tries):
        try:
            return _ask_once(ip, cmd, msg, timeout)
        except (OSError, ValueError) as e:      # timeout / reset / half a reply
            last = e
            if n < tries - 1:
                time.sleep(1)
    raise last


def _ask_once(ip, cmd, msg, timeout):
    with socket.create_connection((ip, PORT), timeout=timeout) as s:
        s.settimeout(timeout)
        sn = str(int(time.time() * 1000))
        s.sendall((json.dumps({"cmd": cmd, "pv": 0, "sn": sn, "msg": msg}) + "\r\n").encode())
        buf = b""
        while not buf.endswith(b"\n"):
            d = s.recv(4096)
            if not d:
                break
            buf += d
    r = json.loads(buf.decode())
    if r.get("res") != 0:
        raise RuntimeError(f"plug refused: {r}")
    return r["msg"]


def did_at(ip, timeout=4.0, tries=3):
    try:
        return ask(ip, 0, {}, timeout, tries).get("did")
    except Exception:
        return None


def sweep(did, subnet):
    """Find the plug by its did on <subnet>.1-254. Most addresses refuse or don't exist, so each host
    gets a short timeout -- but two tries, because the plug itself drops ~1 request in 6."""
    def probe(i):
        ip = f"{subnet}.{i}"
        return ip if did_at(ip, timeout=2.0, tries=2) == did else None
    with concurrent.futures.ThreadPoolExecutor(max_workers=48) as ex:
        hits = [ip for ip in ex.map(probe, range(1, 255)) if ip]
    return hits[0] if len(hits) == 1 else None


def remember(c):
    try:
        tmp = CONF + ".tmp"
        fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(c, f)
        os.replace(tmp, CONF)
    except OSError as e:
        log(f"could not save the new IP ({e}); will sweep again next time")


def locate(c):
    """The plug's current IP, verified by did. Sweeps the /24 (and remembers the result) if it moved."""
    if did_at(c["ip"]) == c["did"]:
        return c["ip"]
    ip = sweep(c["did"], c["ip"].rsplit(".", 1)[0])
    if not ip:
        raise RuntimeError(f"plug {c['did']} not found (not at {c['ip']}, sweep found nothing)")
    log(f"plug moved {c['ip']} -> {ip}; remembering it")
    remember(dict(c, ip=ip))
    return ip


def plug_is_on(ip):
    return int(ask(ip, 2, {"attr": [0]})["data"][ATTR_SWITCH]) != 0


def set_plug(ip, on):
    ask(ip, 3, {"attr": [int(ATTR_SWITCH)], "data": {ATTR_SWITCH: ON if on else OFF}})
    time.sleep(1)
    return plug_is_on(ip) == on


def read_battery():
    """(pct, plugged) from termux-api, or None. Termux:API can hang when Android restricts it."""
    try:
        out = subprocess.run(["termux-battery-status"], capture_output=True, text=True, timeout=10).stdout
        j = json.loads(out)
        return int(j["percentage"]), j.get("plugged", "UNPLUGGED") != "UNPLUGGED"
    except Exception:
        return None


def decide(pct, plug_on, low=LOW, high=HIGH):
    """True = switch ON, False = switch OFF, None = leave it. pct None = battery unreadable."""
    if pct is None:
        return None if plug_on else True
    if pct <= low and not plug_on:
        return True
    if pct >= high and plug_on:
        return False
    return None


def note(key, msg):
    """Log a recurring problem once per change, not every pass (auto runs every few minutes)."""
    try:
        prev = open(STATE, encoding="utf-8").read()
    except OSError:
        prev = ""
    if prev != key:
        if msg:
            log(msg)
        try:
            with open(STATE, "w", encoding="utf-8") as f:
                f.write(key)
        except OSError:
            pass


def publish(plug_on, pct, problem, action=None):
    """Write charger.json for the app. The last switch (action/ts/pct) is carried over from the previous
    file until a new one happens, so the app can say "switched on at 03:10 with 35 %". Best-effort and
    atomic: a half-written file must never read as a different state."""
    now = int(time.time())
    try:
        with open(STATUS, encoding="utf-8") as f:
            prev = json.load(f)
    except (OSError, ValueError):
        prev = {}
    out = {"updated": now, "plug_on": plug_on, "battery": pct, "low": LOW, "high": HIGH, "problem": problem}
    for k in ("last_action", "last_action_ts", "last_action_pct"):
        if k in prev:
            out[k] = prev[k]
    if action:
        out.update(last_action=action, last_action_ts=now, last_action_pct=pct)
    try:
        tmp = STATUS + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(out, f, separators=(",", ":"))
        os.replace(tmp, STATUS)
    except OSError:
        pass


def auto(c):
    bat = read_battery()
    pct, plugged = bat if bat else (None, None)
    try:
        ip = locate(c)
        on = plug_is_on(ip)
    except Exception as e:
        note("unreachable", f"!! cannot reach the plug: {e}")
        if pct is not None and pct <= LOW:
            event("unreachable", f"battery {pct}% and the plug does not answer")
        publish(None, pct, "unreachable")
        return 1
    want = decide(pct, on)
    problem = None
    if bat is None:
        problem = "nobattery"
        note("nobattery", "!! battery unreadable (termux-api) -- keeping the plug ON")
    elif on and not plugged and pct < HIGH:
        # The relay is on but no current reaches the phone: cable out, charger dead, plug overloaded.
        problem = "nocurrent"
        note("nocurrent", f"!! plug is ON but the phone is not charging ({pct}%) -- check the cable/charger")
    else:
        note("ok", "")
    if want is None:
        publish(on, pct, problem)
        return 0
    what = "ON" if want else "OFF"
    why = f"battery {pct}%" if pct is not None else "battery unreadable"
    try:
        ok = set_plug(ip, want)
    except Exception as e:
        ok, why = False, f"{why}; {e}"
    if ok:
        log(f"🔌 plug {what} ({why}; charge between {LOW}% and {HIGH}%)")
        event("on" if want else "off", why)
        # A fresh switch supersedes "nocurrent", which was judged against the previous relay state.
        publish(want, pct, "nobattery" if problem == "nobattery" else None, action="on" if want else "off")
        return 0
    log(f"!! asked the plug for {what} ({why}) but it did not confirm")
    event("failed", f"{what} not confirmed: {why}")
    publish(on, pct, "failed")
    return 1


def main(argv):
    if len(argv) < 2 or argv[1] not in ("status", "on", "off", "auto"):
        print(__doc__)
        return 2
    try:
        with open(CONF, encoding="utf-8") as f:
            c = json.load(f)
    except Exception as e:
        log(f"!! no plug config {CONF} ({e})")
        return 1
    if argv[1] == "auto":
        return auto(c)
    try:
        ip = locate(c)
        if argv[1] == "status":
            print(json.dumps({"ip": ip, "on": plug_is_on(ip), "battery": read_battery(), "low": LOW, "high": HIGH}))
            return 0
        ok = set_plug(ip, argv[1] == "on")
        log(f"plug {argv[1].upper()} {'confirmed' if ok else 'NOT confirmed'}")
        return 0 if ok else 1
    except Exception as e:
        log(f"!! {e}")
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
