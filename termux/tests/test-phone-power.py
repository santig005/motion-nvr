#!/usr/bin/env python3
"""Tests for phone-power.py: the charge decision, and the auto pass against a fake plug and a fake
battery. The failure paths (plug moved, plug silent, battery unreadable) are the ones that would
leave the NVR phone to die, and none of them can be produced on demand with the real hardware.
Run: python termux/tests/test-phone-power.py
"""
import importlib.util, json, os, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("phone_power", os.path.join(HERE, "..", "phone-power.py"))
pp = importlib.util.module_from_spec(spec); spec.loader.exec_module(pp)
pp.time.sleep = lambda s: None
LOGS = []
pp.log = LOGS.append
d = tempfile.mkdtemp()
pp.CONF, pp.STATE, pp.EVENTS = (os.path.join(d, n) for n in ("plug.json", "plug.state", "events.jsonl"))

PASS = FAIL = 0
def eq(label, want, got):
    global PASS, FAIL
    if want == got: PASS += 1; print(f"  ✓ {label}")
    else: FAIL += 1; print(f"  ✗ {label}\n      expected: {want}\n      actual:   {got}")


print("decide (LOW=35, HIGH=80)")
eq("low and off -> ON", True, pp.decide(35, False, 35, 80))
eq("low but already on -> leave it", None, pp.decide(20, True, 35, 80))
eq("full and on -> OFF", False, pp.decide(80, True, 35, 80))
eq("full and already off -> leave it", None, pp.decide(95, False, 35, 80))
eq("in between, charging -> keep charging up to HIGH", None, pp.decide(60, True, 35, 80))
eq("in between, not charging -> keep draining down to LOW", None, pp.decide(60, False, 35, 80))
eq("battery unreadable and off -> ON (dying is the failure that matters)", True, pp.decide(None, False))
eq("battery unreadable and on -> leave it on", None, pp.decide(None, True))


class FakePlug:
    """CozyLife semantics over the ask() seam: cmd 0 info, 2 query, 3 set (255 on / 0 off, reads 1/0)."""
    def __init__(self, ip, did="PLUG", on=False, obey=True):
        self.ip, self.did, self.on, self.obey, self.sets = ip, did, on, obey, []

    def ask(self, ip, cmd, msg, timeout=4.0):
        if ip != self.ip:
            raise OSError("connection refused")
        if cmd == 0:
            return {"did": self.did}
        if cmd == 2:
            return {"attr": [1, 2], "data": {"1": 1 if self.on else 0, "2": 0}}
        if cmd == 3:
            v = msg["data"]["1"]
            self.sets.append(v)
            if self.obey:
                self.on = v != 0
            return msg


def run(plug, battery, conf_ip="10.0.0.30"):
    with open(pp.CONF, "w") as f:
        json.dump({"did": "PLUG", "ip": conf_ip}, f)
    for p in (pp.STATE, pp.EVENTS):
        if os.path.exists(p): os.remove(p)
    LOGS.clear()
    pp.ask = plug.ask
    pp.read_battery = lambda: battery
    c = json.load(open(pp.CONF))
    return pp.auto(c)

def events():
    return [json.loads(l)["ev"] for l in open(pp.EVENTS)] if os.path.exists(pp.EVENTS) else []


print("\nauto pass")
p = FakePlug("10.0.0.30", on=False)
eq("low battery switches the plug on", 0, run(p, (30, False)))
eq("…sent 255 (on)", [255], p.sets)
eq("…and recorded an 'on' event for the app", ["on"], events())

p = FakePlug("10.0.0.30", on=True)
eq("full battery switches it off", 0, run(p, (85, True)))
eq("…sent 0 (off)", [0], p.sets)

p = FakePlug("10.0.0.30", on=True)
eq("mid-charge: nothing is sent", 0, run(p, (60, True)))
eq("…no command at all", [], p.sets)

p = FakePlug("10.0.0.30", on=False)
eq("unreadable battery switches the plug on", 0, run(p, None))
eq("…sent 255", [255], p.sets)

p = FakePlug("10.0.0.30", on=False, obey=False)
eq("a plug that does not obey is a failure", 1, run(p, (30, False)))
eq("…and the app sees a 'failed' event", ["failed"], events())

p = FakePlug("10.0.0.30", on=True)
run(p, (50, False))
eq("relay on but phone not charging is flagged (cable/charger)", True, any("not charging" in m for m in LOGS))

print("\nthe plug moved (DHCP)")
p = FakePlug("10.0.0.41", on=False)
eq("found by did on the /24 and switched on", 0, run(p, (30, False), conf_ip="10.0.0.30"))
eq("…its new IP is remembered", "10.0.0.41", json.load(open(pp.CONF))["ip"])
eq("…and the did is kept", "PLUG", json.load(open(pp.CONF))["did"])
if os.name == "posix":
    eq("…the config stays private (0600)", "0o600", oct(os.stat(pp.CONF).st_mode & 0o777))

impostor = FakePlug("10.0.0.30", did="SOMEONE-ELSE", on=False)
eq("a different device at the saved IP is not driven", 1, run(impostor, (30, False)))
eq("…nothing was sent to it", [], impostor.sets)

print("\nthe plug is silent")
p = FakePlug("10.0.0.99")
pp.sweep = lambda did, subnet: None
eq("unreachable is a failure", 1, run(p, (30, False)))
eq("…logged once", 1, sum("cannot reach" in m for m in LOGS))
pp.auto(json.load(open(pp.CONF)))
eq("…not again on the next pass", 1, sum("cannot reach" in m for m in LOGS))
eq("…and at low battery the app is told", "unreachable", events()[0])

print(f"\n{PASS} passed, {FAIL} failed")
sys.exit(1 if FAIL else 0)
