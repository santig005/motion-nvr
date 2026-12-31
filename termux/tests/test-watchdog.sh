#!/usr/bin/env bash
# Unit tests for the watchdog's blind-detector recovery ladder (termux/watchdog.sh).
#
# This is the one piece of the system that can make things WORSE. Every other component, when it
# gets confused, records too much or reports the wrong number; this one restarts the NVR. A bug here
# means a restart loop in which nothing is ever recorded — strictly worse than the passive watchdog
# it replaces. So the guards (ping, backoff, ceiling, auto-reset) are tested as carefully as the
# happy path, and "does not restart" is asserted at least as often as "does".
#
# Run: bash termux/tests/test-watchdog.sh
set -u

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SUT="${SUT_OVERRIDE:-$HERE/../watchdog.sh}"
PASS=0; FAIL=0

ok(){ PASS=$((PASS+1)); printf '  \033[32m✓\033[0m %s\n' "$1"; }
no(){ FAIL=$((FAIL+1)); printf '  \033[31m✗\033[0m %s\n' "$1"; printf '      expected: %s\n      actual:   %s\n' "$2" "$3"; }
eq(){ if [ "$2" = "$3" ]; then ok "$1"; else no "$1" "$2" "$3"; fi; }
describe(){ printf '\n\033[1m%s\033[0m\n' "$1"; }

SANDBOX="$(mktemp -d 2>/dev/null || mktemp -d -t wdtest)"
trap 'rm -rf "$SANDBOX"' EXIT
export HOME="$SANDBOX"
mkdir -p "$SANDBOX/logs" "$SANDBOX/ring/cam1"
cat > "$SANDBOX/cam1.env" <<'ENV'
RTSP_MAIN="rtsp://user:pass@192.168.101.3:554/live/ch0"
OUT_DIR="/sdcard/Movies/Camaras/Camara1"
ENV

export WATCH_LOG="$SANDBOX/logs/watchdog.log" RING_BASE="$SANDBOX/ring"
export DET_BLIND_KICK=300 DET_KICK_MAX=3 DET_KICK_BACKOFF=3 DET_RECOVER_SECS=600
# shellcheck source=../watchdog.sh
WATCHDOG_LIB=1 . "$SUT" || { echo "FATAL: could not source $SUT"; exit 1; }

# --- controllable world --------------------------------------------------------------------------
NOW=1786900000; SESSION_ALIVE=1; PING_OK=0; KILLED=0; REVIVED=0; EVENTS=""
log(){ :; }
sleep(){ :; }   # the ladder sleeps 1s before reviving; tests must not pay for it 720 times
date(){ if [ "${1:-}" = "+%s" ]; then echo "$NOW"; else command date "$@"; fi; }
# Models a real tmux closely enough to matter: killing a session makes it STOP EXISTING, so a test
# can tell "killed and revived" apart from "killed and left down" — the distinction that the live
# run on 2026-08-16 exposed and the original stub could not express.
tmux(){
  case "${1:-}" in
    has-session)  [ "$SESSION_ALIVE" = 1 ] && return 0 || return 1 ;;
    kill-session) KILLED=$((KILLED+1)); SESSION_ALIVE=0; return 0 ;;
    new-session)  REVIVED=$((REVIVED+1)); SESSION_ALIVE=1; return 0 ;;
  esac
  return 0
}
ping(){ return "$PING_OK"; }   # 0 = reachable
wlog_event(){ EVENTS="${EVENTS}${EVENTS:+,}$2"; }
# Stubbed so a cycle costs no forks: the real one sources an env file and pipes through sed, and the
# ceiling test runs 720 cycles. Keeping it real made the suite take minutes and hid a hang.
cam_env_var(){ case "$2" in RTSP_MAIN) echo "rtsp://u:p@192.168.101.3:554/live/ch0";; *) echo "";; esac; }

set_det(){ printf '%s %s\n' "$1" "${2:-0}" > "$SANDBOX/ring/cam1/.det_state"; }
reset_world(){
  KILLED=0; REVIVED=0; EVENTS=""; PING_OK=0; SESSION_ALIVE=1; NOW=1786900000
  DET_KICKS=(); DET_LAST=(); DET_WELL=()
}
le(){ if [ "$3" -le "$2" ]; then ok "$1"; else no "$1" "<= $2" "$3"; fi; }
kick(){ kick_blind_detector cam1 "$SANDBOX/ring/cam1"; }

# =================================================================================================
describe "the ladder does nothing when it should do nothing"
# =================================================================================================
reset_world; set_det OK 0; kick
eq "healthy detector → no restart"            "0" "$KILLED"

reset_world; set_det DOWN $((NOW - 120)); kick
eq "blind 120s (< 300s threshold) → no restart" "0" "$KILLED"

reset_world; set_det DOWN $((NOW - 600)); SESSION_ALIVE=0; kick
eq "session already dead → no restart"        "0" "$KILLED"

reset_world; rm -f "$SANDBOX/ring/cam1/.det_state"; kick
eq "no .det_state at all → no restart"        "0" "$KILLED"
set_det OK 0

# =================================================================================================
describe "guard 1 — an unreachable camera is not a local fault"
# =================================================================================================
reset_world; set_det DOWN $((NOW - 600)); PING_OK=1; kick
eq "blind + camera does not ping → no restart" "0" "$KILLED"
eq "…and it is recorded as skipped"            "skipped" "$EVENTS"

reset_world; set_det DOWN $((NOW - 600)); kick
eq "blind + camera pings → restarts"           "1" "$KILLED"
eq "…and it is recorded as a restart"          "restart" "$EVENTS"

# =================================================================================================
describe "the restart must not leave a recording hole"
# =================================================================================================
# Found in production, not here: the first version killed the session and left the revival to the
# next supervision cycle, so the camera stopped recording for a full INTERVAL (killed 20:58:26,
# still down at 21:00:23). A watchdog that stops recording in order to fix detection is a bad trade.
reset_world; set_det DOWN $((NOW - 600)); kick
eq "session is revived in the SAME pass"        "1" "$REVIVED"
eq "…and is alive when the pass ends"           "1" "$SESSION_ALIVE"

# =================================================================================================
describe "guard 2 — backoff grows as 300s x 3^n between attempts"
# =================================================================================================
# The wait AFTER attempt n is DET_BLIND_KICK * DET_KICK_BACKOFF^n, so attempts land at roughly
# 5 min, 20 min and 65 min into an outage: three tries spread over about an hour, then the ceiling.
reset_world; set_det DOWN $((NOW - 600))
kick                                    # attempt 1 at t=0
NOW=$((NOW + 60));  kick                # 60s later — far too soon
eq "second attempt 60s later is suppressed"   "1" "$KILLED"
NOW=$((NOW + 500)); kick                # 560s since attempt 1; the wait is 900
eq "second attempt still waiting at 560s"     "1" "$KILLED"
NOW=$((NOW + 400)); kick                # 960s since attempt 1 (>= 900)
eq "second attempt after the 900s wait"       "2" "$KILLED"
NOW=$((NOW + 400)); kick                # 400s since attempt 2; the wait is now 2700
eq "third attempt still waiting at 400s"      "2" "$KILLED"
NOW=$((NOW + 2400)); kick               # 2800s since attempt 2 (>= 2700)
eq "third attempt after the 2700s wait"       "3" "$KILLED"

# =================================================================================================
describe "guard 3 — the ceiling (this is the restart-loop test)"
# =================================================================================================
# A camera that is dead but still pinging is the exact shape of 2026-08-16. Left unguarded, the
# ladder would restart the NVR every INTERVAL for as long as the fault lasts. Simulate a full day.
reset_world; set_det DOWN $((NOW - 600))
for _ in $(seq 1 720); do kick; NOW=$((NOW + 120)); done   # 720 cycles x 120s = 24 hours
eq "24h of a blind, pinging camera → at most DET_KICK_MAX restarts" "3" "$KILLED"
case "$EVENTS" in *giveup*) ok "…and it stands down explicitly";; *) no "…and it stands down explicitly" "contains giveup" "$EVENTS";; esac
eq "give-up is logged once, not every cycle" "1" "$(printf '%s' "$EVENTS" | tr ',' '\n' | grep -c giveup)"

# =================================================================================================
describe "guard 4 — recovery closes the episode"
# =================================================================================================
# Recovery must HOLD before it closes the episode. Restarting the session makes the fresh process
# publish a non-DOWN state within seconds, so treating the first healthy reading as success let the
# 2026-08-26 wedge run a kick -> "recovered" -> kick loop for ten hours at a permanent "attempt 1".
reset_world; set_det DOWN $((NOW - 600))
kick; NOW=$((NOW + 950)); kick                # past the 900s wait, so two attempts are used
eq "two restarts used"                        "2" "$KILLED"
set_det OK 0; kick                            # detector LOOKS healthy...
eq "a brief healthy blip does not close it"   "restart,restart" "$EVENTS"
NOW=$((NOW + DET_RECOVER_SECS + 10)); kick    # ...and has now held long enough to mean something
eq "recovery closes the episode once it holds" "restart,restart,recovered" "$EVENTS"

reset_world; set_det DOWN $((NOW - 600)); kick
set_det INIT "$NOW"; NOW=$((NOW + DET_RECOVER_SECS + 10)); kick
eq "INIT is never mistaken for recovery"      "restart" "$EVENTS"

# The reset must restore the whole BUDGET, not merely allow one more try. Asserting "a new episode
# restarts at least once" is too weak: the backoff alone permits that even with the counter left
# exhausted, so such a test passes with the reset deleted (caught by mutation-check). Exhaust all
# three attempts, recover, then assert a later outage gets three FRESH ones.
reset_world; set_det DOWN $((NOW - 600))
kick; NOW=$((NOW + 950)); kick; NOW=$((NOW + 2750)); kick
eq "first episode spends its full budget"     "3" "$KILLED"
set_det OK 0; kick                                         # starts the healthy streak...
NOW=$((NOW + DET_RECOVER_SECS + 10)); kick                 # ...a SUSTAINED recovery closes the episode
NOW=$((NOW + 100000)); set_det DOWN $((NOW - 600)); KILLED=0
kick; NOW=$((NOW + 950)); kick; NOW=$((NOW + 2750)); kick
eq "a NEW episode gets a full budget again"   "3" "$KILLED"

# =================================================================================================
describe "the 2026-08-16 timeline, replayed"
# =================================================================================================
# Detector went blind at 01:25 and stayed blind until ~15:03 — 13h40m in which the old watchdog did
# nothing at all. Assert the ladder intervenes early, and how much of that outage it would cover.
reset_world; set_det DOWN "$NOW"
BLIND_START=$NOW; FIRST_KICK=0
for _ in $(seq 1 410); do                       # 410 cycles x 120s ≈ 13h40m
  kick
  [ "$KILLED" -ge 1 ] && [ "$FIRST_KICK" = 0 ] && FIRST_KICK=$(( NOW - BLIND_START ))
  NOW=$((NOW + 120))
done
eq "first intervention within ~6 min (was: never)" "360" "$FIRST_KICK"
eq "total restarts over the whole 13h40m outage"   "3"   "$KILLED"

# =================================================================================================
describe "the 2026-08-26 restart loop — a wedged camera must not refill the budget"
# =================================================================================================
# The camera pinged perfectly (12/12) but served no video on EITHER channel. Every kick brought up a
# fresh session that published a non-DOWN .det_state within seconds; the old guard 4 read that as
# recovery and zeroed the counter, so the ladder began again at "attempt 1" — ~100 restarts over 10h.
# The ceiling and the backoff were both effectively dead code. Worse, that same cadence (~368s) kept
# resetting the segmenter's 360s wedge timer, so the one classifier that could have said "power-cycle
# the camera" never finished counting even once.
reset_world; set_det DOWN $((NOW - 600))
for _ in $(seq 1 60); do
  kick                                             # restarts only while the budget allows
  set_det INIT "$NOW";  NOW=$((NOW + 60));  kick   # fresh session, no frames yet
  set_det OK 0;         NOW=$((NOW + 60));  kick   # a healthy blip, far shorter than DET_RECOVER_SECS
  set_det DOWN "$NOW";  NOW=$((NOW + 400))         # blind again, and this time it stays blind
done
le "blip 'recovery' cannot refill the budget" "$DET_KICK_MAX" "$KILLED"
case "$EVENTS" in *giveup*) ok "it still stands down explicitly" ;;
                  *) no "it still stands down explicitly" "…,giveup" "$EVENTS" ;; esac

# =================================================================================================
describe "wlog_event writes where the camera's keeper writes, with the same camera id"
# =================================================================================================
# The ladder tests above stub wlog_event and cam_env_var; this re-sources the REAL ones in a subshell.
# Before 2026-09-26 it wrote "cam1" (the env name) into the ROOT log while the keeper wrote "Camara1".
mkdir -p "$SANDBOX/Camaras/Camara3"
cat > "$SANDBOX/cam3.env" <<ENV
OUT_DIR="$SANDBOX/Camaras/Camara3"
ENV
cat > "$SANDBOX/cam4.env" <<ENV
OUT_DIR="$SANDBOX/Camaras/Camara4"
EVENTS_LOG="$SANDBOX/Camaras/events_cam4.jsonl"
CAM_LABEL="Patio"
ENV
( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1
  date(){ command date "$@"; }
  wlog_event cam3 restart "detector blind 400s, attempt 1"
  wlog_event cam4 giveup "blind 9000s after 3 restarts" )
line3=$(cat "$SANDBOX/Camaras/Camara3/events.jsonl" 2>/dev/null)
eq "a camera's watchdog event lands in <cam>/events.jsonl" \
   '{"ts":TS,"cam":"Camara3","svc":"watchdog","ev":"restart","msg":"detector blind 400s, attempt 1"}' \
   "$(printf '%s' "$line3" | sed -E 's/"ts":[0-9]+/"ts":TS/')"
eq "nothing is written to the shared root log" "absent" \
   "$([ -e "$SANDBOX/Camaras/events.jsonl" ] && echo present || echo absent)"
line4=$(cat "$SANDBOX/Camaras/events_cam4.jsonl" 2>/dev/null)
case "$line4" in *'"cam":"Patio"'*'"ev":"giveup"'*) ok "env EVENTS_LOG / CAM_LABEL overrides are honoured" ;;
                 *) no "env EVENTS_LOG / CAM_LABEL overrides are honoured" '…"cam":"Patio"…giveup…' "$line4" ;; esac

# =================================================================================================
describe "camera registry — the app's enable/disable switch, fail-open (multi-camera B2)"
# =================================================================================================
REG="$SANDBOX/cameras.json"
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; export CAMERA_REGISTRY="$REG"; REGISTRY="$REG"
  chk(){ if cam_enabled "$1"; then printf 'on '; else printf 'off '; fi; }
  rm -f "$REG";                                                   chk Camara2   # no registry at all
  echo 'garbage {' > "$REG";                                       chk Camara2   # unreadable
  echo '{"cameras":{"Camara1":{"enabled":true,"label":"Pasillo Interior"}}}' > "$REG"; chk Camara2   # not listed
  echo '{"cameras":{"Camara2":{"enabled":false,"label":"Habitación"}}}' > "$REG";      chk Camara2
  chk Camara1                                                                        # another camera's switch
  printf '{\n  "cameras": {\n    "Camara2": { "label": "Habitación",\n      "enabled" : false }\n  }\n}\n' > "$REG"; chk Camara2   # pretty-printed
  echo '{"cameras":{"Camara2":{"enabled":true}}}' > "$REG";        chk Camara2 )
eq "missing / unreadable / unlisted => enabled; only an explicit false disables" \
   "on on on off on off on " "$res"

# The cache is replaced only by a good read: an outage or a bad file never changes behaviour.
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; REGISTRY="$REG"; REGISTRY_REMOTE="gdrive:cameras.json"
  echo '{"cameras":{"Camara2":{"enabled":false}}}' > "$REG"
  rclone(){ return 1; };                         refresh_registry; grep -c enabled "$REG"
  rclone(){ echo 'not json'; };                  refresh_registry; grep -c false "$REG"
  rclone(){ echo '{"cameras":{"Camara2":{"enabled":true}}}'; }; refresh_registry; grep -c true "$REG" )
eq "Drive down or a bad file keeps the cache; a good read replaces it" "1 1 1" "$(echo $res)"

# Drive refusing (rate limit) is logged once when it starts and once when it ends, never per cycle.
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; REGISTRY="$REG"; REGISTRY_REMOTE="gdrive:cameras.json"
  LOGGED=0; log(){ LOGGED=$((LOGGED+1)); }; rm -f "$REG.failing"
  rclone(){ echo 'rateLimitExceeded' >&2; return 1; }
  refresh_registry; refresh_registry; refresh_registry; printf '%s ' "$LOGGED"
  rclone(){ echo '{"cameras":{}}'; }; refresh_registry; refresh_registry; printf '%s' "$LOGGED" )
eq "a failing read is logged once, its recovery once" "1 2" "$res"

# The fetch never blocks the loop, and never runs twice at once.
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; REGISTRY="$REG"
  STARTS="$SANDBOX/starts"; : > "$STARTS"
  refresh_registry(){ echo x >> "$STARTS"; command sleep 2; }
  t0=$SECONDS; refresh_registry_async; refresh_registry_async; refresh_registry_async; t1=$SECONDS
  wait; printf '%s %s' "$(( t1 - t0 ))" "$(wc -l < "$STARTS" | tr -d ' ')" )
eq "background fetch: returns at once, one at a time" "0 1" "$res"

# supervise_cam, with the real functions and a sandboxed camera.
mkdir -p "$SANDBOX/Camaras/Camara5"
cat > "$SANDBOX/cam5.env" <<ENV
OUT_DIR="$SANDBOX/Camaras/Camara5"
RTSP_MAIN="rtsp://u:p@192.168.101.99:554/live/ch0"
ENV
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; REGISTRY="$REG"; RING_BASE="$SANDBOX/ring"
  KILLS=0; NEWS=0; ALIVE=1
  tmux(){ case "$1" in has-session) [ "$ALIVE" = 1 ];; kill-session) KILLS=$((KILLS+1)); ALIVE=0;; new-session) NEWS=$((NEWS+1)); ALIVE=1;; esac; }
  echo '{"cameras":{"Camara5":{"enabled":false}}}' > "$REG"
  supervise_cam cam5; supervise_cam cam5; supervise_cam cam5
  printf 'kills=%s news=%s %s %s ' "$KILLS" "$NEWS"     "$(grep -o '"disabled":true' "$SANDBOX/Camaras/Camara5/status.json")"     "$(grep -c '"ev":"disabled"' "$SANDBOX/Camaras/Camara5/events.jsonl")"
  echo '{"cameras":{"Camara5":{"enabled":true}}}' > "$REG"
  supervise_cam cam5
  printf 'news=%s %s' "$NEWS" "$(grep -c '"ev":"enabled"' "$SANDBOX/Camaras/Camara5/events.jsonl")" )
eq "disable: stopped once, no revival, status + one event; enable: revived + one event" \
   'kills=1 news=0 "disabled":true 1 news=1 1' "$res"

# =================================================================================================
describe "a camera that changed IP is found by its credentials (2026-09-29: Camara2 .23 -> .19)"
# =================================================================================================
# Real relocate_camera + real env rewrite; only camera-locate.py (the network) is stubbed.
# PROBE = what the camera's CONFIGURED address answers; FOUND/FIND_RC = what the /24 sweep returns.
reloc(){ # $1=PROBE $2=FIND_RC $3=FOUND -> "moved=<0|1> kills=N news=N probes=N finds=N events" and the env file
  WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1
  cat > "$SANDBOX/cam6.env" <<'ENV'
RTSP_MAIN="rtsp://u:p%40x@192.168.101.23:554/live/ch0"
RTSP_DETECT="rtsp://u:p%40x@192.168.101.23:554/live/ch1"
OUT_DIR="/x/Camaras/Camara6"
CAM_HOST="192.168.101.23"
NOTE="keep 192.168.101.230 and 192.168.101.23x untouched"
ENV
  PROBE="$1"; FIND_RC="$2"; FOUND="$3"; KILLS=0; NEWS=0; EV=""; CALLS="$SANDBOX/locate.calls"; : > "$CALLS"
  # locate runs inside $(...), so its calls are counted in a file, not in a variable.
  locate(){ echo "$1" >> "$CALLS"
            case "$1" in probe) echo "$PROBE"; [ "$PROBE" = ok ];;
                         find)  echo "$FOUND"; return "$FIND_RC";; esac; }
  tmux(){ case "$1" in kill-session) KILLS=$((KILLS+1));; new-session) NEWS=$((NEWS+1));; has-session) return 1;; esac; }
  wlog_event(){ EV="${EV}${EV:+,}$2"; }; log(){ :; }; sleep(){ :; }
  relocate_camera cam6 && m=1 || m=0
  printf 'moved=%s kills=%s news=%s probes=%s finds=%s %s' "$m" "$KILLS" "$NEWS"     "$(grep -c probe "$CALLS")" "$(grep -c find "$CALLS")" "$EV"
}
res=$( reloc unreachable 0 192.168.101.19 )
eq "camera gone from its IP, found elsewhere → env rewritten, session restarted once" \
   "moved=1 kills=1 news=1 probes=1 finds=1 relocated" "$res"
eq "…both RTSP URLs and CAM_HOST now point at the new IP, creds/paths intact" \
   'RTSP_MAIN="rtsp://u:p%40x@192.168.101.19:554/live/ch0"|RTSP_DETECT="rtsp://u:p%40x@192.168.101.19:554/live/ch1"|CAM_HOST="192.168.101.19"' \
   "$(grep -E '^(RTSP_|CAM_HOST)' "$SANDBOX/cam6.env" | paste -sd'|' -)"
eq "…and nothing that merely starts with the old IP is touched" \
   'NOTE="keep 192.168.101.230 and 192.168.101.23x untouched"' "$(grep ^NOTE "$SANDBOX/cam6.env")"
eq "…with a backup of the previous env" "1" "$(grep -c '101.23:554/live/ch0' "$SANDBOX/cam6.env.bak-relocate")"

res=$( reloc denied 0 192.168.101.19 )
eq "ANOTHER device holds the old IP (it pings, answers 401) → still relocated" \
   "moved=1 kills=1 news=1 probes=1 finds=1 relocated" "$res"

res=$( reloc ok 0 192.168.101.19 )
eq "camera answers at its address → no sweep, no rewrite, no restart" \
   "moved=0 kills=0 news=0 probes=1 finds=0 " "$res"
eq "…env untouched" "1" "$(grep -c '101.23:554/live/ch1' "$SANDBOX/cam6.env")"

res=$( reloc silent 1 "not found" )
eq "wedged in place (TCP open, silent) and nowhere else → nothing changes" \
   "moved=0 kills=0 news=0 probes=1 finds=1 " "$res"

res=$( reloc unreachable 3 "ambiguous: 192.168.101.19 192.168.101.40" )
eq "two hosts accept the same creds → never guess" "moved=0 kills=0 news=0 probes=1 finds=1 " "$res"
eq "…env untouched" "1" "$(grep -c '101.23:554/live/ch1' "$SANDBOX/cam6.env")"

res=$( reloc unreachable 0 "garbage; rm -rf /" )
eq "a non-IP answer from the helper is rejected" "moved=0 kills=0 news=0 probes=1 finds=1 " "$res"

# A moved camera starts the recovery ladder from scratch: restarts spent while it was "blind" at the old
# IP must not count against it at the new one, or it could arrive already at the DET_KICK_MAX ceiling.
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1
  printf 'RTSP_DETECT="rtsp://u:p@192.168.101.23:554/live/ch1"\n' > "$SANDBOX/cam8.env"
  locate(){ case "$1" in probe) echo unreachable; return 1;; find) echo 192.168.101.19;; esac; }
  tmux(){ [ "$1" = has-session ] && return 1; return 0; }; wlog_event(){ :; }; log(){ :; }; sleep(){ :; }
  DET_KICKS[cam8]=3; DET_LAST[cam8]=1786900000; DET_WELL[cam8]=1786900100
  relocate_camera cam8 >/dev/null
  echo "${DET_KICKS[cam8]}|${DET_LAST[cam8]}|${DET_WELL[cam8]}" )
eq "a relocation resets the recovery ladder (attempts, last attempt, recovery streak)" "0|0|0" "$res"

# Rate limit: a camera that is simply unplugged all night must not be swept every 2-minute cycle.
res=$( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1
  printf 'RTSP_DETECT="rtsp://u:p@192.168.101.23:554/live/ch1"\n' > "$SANDBOX/cam7.env"
  CALLS="$SANDBOX/locate7.calls"; : > "$CALLS"; T=1786900000; date(){ echo "$T"; }; log(){ :; }
  locate(){ echo "$1" >> "$CALLS"; echo unreachable; return 1; }
  for _ in $(seq 1 30); do relocate_camera cam7; T=$((T + 120)); done   # one hour of cycles
  grep -c find "$CALLS" )
eq "unplugged for an hour → one sweep per RELOCATE_EVERY (600s), not per cycle" "6" "$res"

# Wiring: the relocation runs BEFORE guard 1, so an unreachable camera is looked for, not written off.
reset_world; set_det DOWN $((NOW - 600)); PING_OK=1
relocate_camera(){ EVENTS="${EVENTS}${EVENTS:+,}relocate?"; return 1; }
kick
eq "blind + no ping → it first tries to relocate, then stands down" "relocate?,skipped" "$EVENTS"
relocate_camera(){ EVENTS="${EVENTS}${EVENTS:+,}relocated"; return 0; }
reset_world; set_det DOWN $((NOW - 600)); kick
eq "a successful relocation ends the pass (no extra ladder restart)" "relocated|0" "$EVENTS|$KILLED"
reset_world; set_det DOWN $((NOW - 120)); kick
eq "not blind long enough → no relocation attempt" "" "$EVENTS"

# =================================================================================================
describe "the phone itself fell off Wi-Fi (2026-12-23, 18 h 45 min until somebody woke the screen)"
# =================================================================================================
# $1 = states seen on consecutive 120s cycles, as "state*count" words. Prints the nudges made, in order.
wifi_run(){ ( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1
  T=1786900000; date(){ echo "$T"; }; log(){ :; }
  WIFI_NUDGE_JAR="${JAR-$SANDBOX/cam1.env}"; PHONE_EVENTS="$SANDBOX/phone.events"; : > "$PHONE_EVENTS"; : > "$SANDBOX/nudges"
  wifi_nudge(){ echo "$1${NET:+:$2}" >> "$SANDBOX/nudges"; echo done; }
  RELOC_LAST[cam1]=$T
  for w in $1; do
    S="${w%\**}"; wifi_state(){ echo "${S/:/ }"; }
    for _ in $(seq 1 "${w#*\*}"); do wifi_tick; T=$((T + 120)); done
  done
  printf '%s|%s|reloc=%s' "$(tr '\n' ' ' < "$SANDBOX/nudges")" \
    "$(grep -o '"ev":"[a-z]*"' "$PHONE_EVENTS" | cut -d'"' -f4 | tr '\n' ' ')" "${RELOC_LAST[cam1]:-cleared}" ); }

eq "connected all along → nothing happens"            "||reloc=1786900000" "$(wifi_run 'up*30')"
eq "one bad reading → no attempt, no event"           "||reloc=1786900000" "$(wifi_run 'up*2 down*1 up*5')"
eq "state unreadable → never treated as offline"      "||reloc=1786900000" "$(wifi_run 'unknown*30')"
eq "down twice → lights the screen, reports it once"  "heal |down |reloc=1786900000" "$(wifi_run 'down*2')"
eq "back online → reports it and looks for the cameras at once" \
   "heal |down up |reloc=cleared" "$(wifi_run 'down*2 up*3')"
eq "still down → from the 3rd attempt it alternates with a radio off/on" \
   "heal heal cycle heal cycle |down |reloc=1786900000" "$(wifi_run 'down*6')"
eq "all night offline (18 h) → never gives up, but slows to one attempt per 10 min" \
   "111" "$(wifi_run 'down*540' | cut -d'|' -f1 | wc -w | tr -d ' ')"
eq "a second outage starts over, with the gentle attempt" \
   "heal heal cycle heal |down up down |reloc=cleared" "$(wifi_run 'down*4 up*1 down*2')"
eq "helper not installed → feature off"               "||reloc=1786900000" "$(JAR=/nonexistent wifi_run 'down*30')"

# Parsing, against real termux-wifi-connectioninfo output.
wstate(){ ( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; timeout(){ shift; "$@"; }
  termux-wifi-connectioninfo(){ printf '%s' "$OUT"; return "${RC:-0}"; }; wifi_state ); }
eq "asks for the network it was last on"              "heal:7 " "$(NET=1 wifi_run 'up:7*1 down*2' | cut -d'|' -f1)"
eq "never saw a network → says so (-1)"               "heal:-1 " "$(NET=1 wifi_run 'down*2' | cut -d'|' -f1)"
eq "associated → up, with the network id" "up 4"      "$(OUT='{ "rssi": -70, "network_id": 4, "supplicant_state": "COMPLETED" }' wstate)"
eq "disassociated → down"   "down"    "$(OUT='{ "rssi": -127, "supplicant_state": "DISCONNECTED" }' wstate)"
eq "termux-api hung → unknown" "unknown" "$(OUT='' RC=124 wstate)"
eq "termux-api error text → unknown" "unknown" "$(OUT='{ "API_ERROR": "x" }' wstate)"

# =================================================================================================
describe "the remote tunnel stayed down (2026-12-31, no live view away from home)"
# =================================================================================================
# Same notation as wifi_run. Prints the minute of each attempt | the events reported.
tun_run(){ ( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1
  T=1786900000; date(){ echo "$T"; }; log(){ :; }; WIFI_SINCE="${OFFLINE:-0}"; TUNNEL_PKG="${PKG-com.tailscale.ipn}"
  PHONE_EVENTS="$SANDBOX/phone.events"; : > "$PHONE_EVENTS"; : > "$SANDBOX/tun"
  tunnel_installed(){ [ -z "${ABSENT:-}" ]; }; tunnel_connect(){ echo $(( (T - 1786900000) / 60 )) >> "$SANDBOX/tun"; }
  for w in $1; do
    S="${w%\**}"; tunnel_state(){ echo "$S"; }
    for _ in $(seq 1 "${w#*\*}"); do tunnel_tick; T=$((T + 120)); done
  done
  printf '%s|%s' "$(tr '\n' ' ' < "$SANDBOX/tun")" \
    "$(grep -o '"svc":"tunnel","ev":"[a-z]*"' "$PHONE_EVENTS" | cut -d'"' -f8 | tr '\n' ' ')" ); }

eq "tunnel up all along → nothing happens"         "|"               "$(tun_run 'up*30')"
eq "one bad reading → no attempt"                  "|"               "$(tun_run 'up*2 down*1 up*5')"
eq "state unreadable → never treated as down"      "|"               "$(tun_run 'unknown*30')"
eq "down twice → asks once, and reports it"        "2 |down "        "$(tun_run 'down*5')"
eq "back up → reports it"                          "2 |down up "     "$(tun_run 'down*2 up*3')"
eq "cannot come up → 3 tries 10 min apart, then hourly (each may cost seconds of footage)" \
   "2 12 22 82 142 202 |down " "$(tun_run 'down*120')"
eq "phone off Wi-Fi → waits for the Wi-Fi"         "|"               "$(OFFLINE=1786890000 tun_run 'down*30')"
eq "VPN app not installed → feature off"           "|"               "$(ABSENT=1 tun_run 'down*30')"
eq "switched off in the config → feature off"      "|"               "$(PKG= tun_run 'down*30')"

# Parsing, against real ifconfig output from the phone.
tstate(){ ( WATCHDOG_LIB=1 . "$SUT" >/dev/null 2>&1; timeout(){ shift; "$@"; }; ifconfig(){ printf '%s' "$OUT"; }; tunnel_state ); }
LO=$'lo: flags=73<UP,LOOPBACK,RUNNING>  mtu 65536\n        inet 127.0.0.1  netmask 255.0.0.0\n'
WL=$'wlan0: flags=4163<UP,BROADCAST,RUNNING,MULTICAST>  mtu 1500\n        inet 192.0.2.11  netmask 255.255.255.0\n'
eq "a tun interface → up"          "up"      "$(OUT="$LO"$'tun0: flags=81<UP,POINTOPOINT,RUNNING>  mtu 1280\n'"$WL" tstate)"
eq "tun listed first → up"         "up"      "$(OUT=$'tun0: flags=81<UP,POINTOPOINT,RUNNING>  mtu 1280\n'"$WL" tstate)"
eq "no tun interface → down"       "down"    "$(OUT="$LO$WL" tstate)"
eq "ifconfig printed nothing → unknown" "unknown" "$(OUT='' tstate)"

printf '\n\033[1m%d passed, %d failed\033[0m\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
