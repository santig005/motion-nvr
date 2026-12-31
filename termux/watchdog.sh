#!/data/data/com.termux/files/usr/bin/bash
# watchdog.sh — Self-healing watchdog for the NVR. Keeps alive:
#   - the wake-lock (so the CPU doesn't sleep),
#   - sshd (so you can always administer the phone),
#   - the tmux sessions cam1 (record+detect) and cloud (upload to Drive).
# If anything dies (ffmpeg crash, a stuck camera that takes the script down, etc.) it brings it
# back on the next cycle. It does NOT depend on cron or termux-api: just a simple loop.
# The boot script launches it; running in its own tmux session, it survives SSH disconnects.
#
# SELF-HEAL A STUCK SEGMENTER (ffmpeg alive but producing nothing): besides reviving dead sessions,
# the watchdog watches SEGMENT FRESHNESS. A ch0 ffmpeg can stay ALIVE yet emit no video (the camera
# keeps the TCP socket open but stops sending frames after a blip → ffmpeg's -timeout never fires and
# it hangs indefinitely). "Process alive" != "producing". If cam1 is alive but the ring has had no
# new segment for > STALE_KICK, kill the segmenter ffmpeg so its loop reconnects fresh.
#
# RECOVER A BLIND DETECTOR (segments landing, but nothing detecting them): the checks above are all
# about the SEGMENTER. Nothing here ever looked at the detector, and "ring is fresh" is not the same
# as "clips are being produced" — clips are motion-triggered, so with the detector dead we record
# 24/7 and build NOTHING. On 2026-08-16 that ran for 13h40m: the NVR classified it correctly, wrote
# detector_ok:false, uploaded it, and the phone alerted the user — while this watchdog, on the same
# device, concluded "all good" and never attempted a single recovery. See kick_blind_detector.
set -u
[ -f "$HOME/watchdog.env" ] && . "$HOME/watchdog.env"   # per-install overrides, e.g. CAMS="cam1 cam2"
INTERVAL="${WATCH_INTERVAL:-120}"                 # how often (seconds) it checks
LOG="${WATCH_LOG:-$HOME/logs/watchdog.log}"
CAMS="${CAMS:-cam1}"                              # space-separated camera session names; each has ~/<cam>.env. Do NOT auto-discover cam*.env (cam360.env is a profile, not a camera)
RING_BASE="${RING_BASE:-/sdcard/Movies/.ring}"    # per-camera segmenter ring at $RING_BASE/<cam> (must match each cam's env; cam1 => /sdcard/Movies/.ring/cam1)
STALE_KICK="${STALE_KICK:-150}"                   # seconds without a new segment (session alive) before force-restarting ffmpeg
LOG_MAX_KB="${LOG_MAX_KB:-1024}"                  # cap on watchdog.log before it's trimmed to its newest half
DET_BLIND_KICK="${DET_BLIND_KICK:-300}"           # seconds with .det_state = DOWN before the first session restart
DET_KICK_MAX="${DET_KICK_MAX:-3}"                 # give up after this many restarts in one episode (see backoff note below)
DET_KICK_BACKOFF="${DET_KICK_BACKOFF:-3}"         # each further attempt waits DET_BLIND_KICK * this^n (300s, 900s, 2700s)
DET_RECOVER_SECS="${DET_RECOVER_SECS:-600}"       # detector must stay healthy this long before an episode counts as OVER (see kick_blind_detector)
declare -A DET_KICKS=() DET_LAST=() DET_WELL=()   # per-camera episode state: attempts made, epoch of the last one, epoch it started looking healthy
REGISTRY="${CAMERA_REGISTRY:-$HOME/.cameras.json}" # local cache of the app's cameras.json (enable/disable per camera)
REGISTRY_EVERY="${REGISTRY_EVERY:-60}"            # how often to re-read it from Drive (the loop itself runs every INTERVAL)
REGISTRY_REMOTE="${REGISTRY_REMOTE:-}"            # empty = <root of cloud.env's RCLONE_REMOTE>cameras.json, where the app writes it
declare -A CAM_OFF=()                             # per camera: 1 while it is disabled (so the stop is logged once)
LOCATE_PY="${LOCATE_PY:-$HOME/camera-locate.py}"  # finds a camera by its RTSP creds when its IP changed (see relocate_camera)
RELOCATE_EVERY="${RELOCATE_EVERY:-600}"           # min seconds between relocation attempts per camera (each is a /24 port sweep)
declare -A RELOC_LAST=()                          # per camera: epoch of the last relocation attempt
PHONE_POWER_PY="${PHONE_POWER_PY:-$HOME/phone-power.py}"     # charges THIS phone through its smart plug (see charger_tick)
PHONE_PLUG_CONF="${PHONE_PLUG_CONF:-$HOME/.phone-plug.json}" # opt-in: no config file => no charger control at all
PHONE_POWER_EVERY="${PHONE_POWER_EVERY:-300}"                # seconds between charge-control passes
WIFI_NUDGE_JAR="${WIFI_NUDGE_JAR:-$HOME/wifi-nudge.jar}"     # puts THIS phone back on Wi-Fi (see wifi_tick); no file => feature off
WIFI_DOWN_KICK="${WIFI_DOWN_KICK:-90}"                       # seconds off Wi-Fi before the first attempt (90 = seen down twice in a row)
WIFI_FAST_TRIES="${WIFI_FAST_TRIES:-5}"                      # attempts made on every cycle before slowing down
WIFI_SLOW_EVERY="${WIFI_SLOW_EVERY:-600}"                    # seconds between attempts after that, for as long as it takes
TUNNEL_PKG="${TUNNEL_PKG-com.tailscale.ipn}"                 # VPN app that carries the live view away from home (see tunnel_tick); empty = feature off
TUNNEL_DOWN_KICK="${TUNNEL_DOWN_KICK:-90}"                   # seconds without the tunnel before the first attempt
TUNNEL_FAST_TRIES="${TUNNEL_FAST_TRIES:-3}"                  # attempts TUNNEL_EVERY apart; after them, TUNNEL_SLOW_EVERY apart
TUNNEL_EVERY="${TUNNEL_EVERY:-600}"
TUNNEL_SLOW_EVERY="${TUNNEL_SLOW_EVERY:-3600}"
PHONE_EVENTS="${PHONE_EVENTS:-/sdcard/Movies/Camaras/events.jsonl}"  # events about the phone itself, not a camera
mkdir -p "$(dirname "$LOG")"
log(){ echo "$(date '+%F %T') $*" >> "$LOG"; }

# Nothing else rotates this log; cap it so a long uptime can't grow it unbounded (trim to newest half).
trim_log(){
  local sz
  sz=$(stat -c %s "$LOG" 2>/dev/null) || return 0
  [ "$sz" -gt $((LOG_MAX_KB * 1024)) ] || return 0
  tail -c $((LOG_MAX_KB * 1024 / 2)) "$LOG" > "$LOG.tmp" 2>/dev/null && mv -f "$LOG.tmp" "$LOG" 2>/dev/null
}

ensure_session(){ # $1=session name  $2=command to run
  if ! tmux has-session -t "$1" 2>/dev/null; then
    tmux new-session -d -s "$1" "$2" && log "▶ revived session '$1'"
  fi
}

# The command a camera session runs. Factored out because it is now needed in two places: the
# supervision loop, and kick_blind_detector, which must bring the session straight back up.
cam_cmd(){ printf 'cd ~ && CAM_ENV=$HOME/%s.env exec ./record-preroll.sh' "$1"; }

# If a camera session is alive but its segmenter stopped writing segments, kill that ffmpeg (it
# reconnects on its own). Only fires on real staleness: with a healthy camera the newest segment is
# <20s old and never crosses STALE_KICK. Killing ffmpeg during a genuine outage is harmless (it was
# going to retry anyway). Per camera: matches its own ring so a multi-cam setup kicks the right ffmpeg.
kick_stuck_segmenter(){ # $1=cam  $2=ring_dir
  local cam="$1" ring="$2" newest age
  tmux has-session -t "$cam" 2>/dev/null || return 0
  newest=$(ls -t "$ring"/seg_*.mp4 2>/dev/null | head -1)
  [ -z "$newest" ] && return 0                     # no segments yet (startup/long outage): the loop already retries
  age=$(( $(date +%s) - $(stat -c %Y "$newest" 2>/dev/null || echo 0) ))
  if [ "$age" -gt "$STALE_KICK" ]; then
    if pkill -f "$ring/seg_" 2>/dev/null; then
      log "🔧 segmenter stuck [$cam] (${age}s with no new segment): ch0 ffmpeg restarted"
    fi
  fi
}

# Read one variable out of a camera's env file, without polluting the watchdog's own environment
# (the envs set RTSP_MAIN, OUT_DIR, ... which must not leak between cameras). Subshell + `set +u`
# because those files are written for record-preroll.sh, not for us.
cam_env_var(){ # $1=cam  $2=var name
  ( set +u; . "$HOME/$1.env" 2>/dev/null; eval "printf '%s' \"\${$2:-}\"" )
}

# One short JSON line into THAT camera's event log, same shape and same file record-preroll.sh uses,
# so a recovery attempt is reconstructible afterwards instead of living only in this log. The whole
# reason the 2026-08-16 analysis had to be done by reading cam logs by hand is that nothing recorded WHY.
# The path and the "cam" id are resolved exactly as the keeper resolves them (env override, else
# OUT_DIR/events.jsonl and basename OUT_DIR): until 2026-09-26 this wrote "cam1" — the env name —
# while every other line said "Camara1", so the app would have shown them as two cameras.
wlog_event(){ # $1=cam (env name)  $2=ev  $3=msg
  local out ev_log label
  out=$(cam_env_var "$1" OUT_DIR); [ -n "$out" ] || return 0
  ev_log=$(cam_env_var "$1" EVENTS_LOG); [ -n "$ev_log" ] || ev_log="$out/events.jsonl"
  label=$(cam_env_var "$1" CAM_LABEL);   [ -n "$label" ]  || label=$(basename "$out")
  printf '{"ts":%d,"cam":"%s","svc":"watchdog","ev":"%s","msg":"%s"}\n' \
    "$(date +%s)" "$label" "$2" "$3" >> "$ev_log" 2>/dev/null || true
}

# CAMERA REGISTRY (multi-camera B2, 2026-09-26). The app writes cameras.json at the Drive root:
#   {"updated":..,"cameras":{"Camara1":{"enabled":true,"label":"Pasillo Interior"},...}}
# The NVR owns EXISTENCE (a camera exists when ~/<cam>.env exists and is in CAMS); the app owns
# ENABLED. A disabled camera gets no session at all: zero RTSP retries, zero power-cycles, zero alarms.
# FAIL-OPEN, always: no cache, an unreadable/malformed file, or a camera missing from it => ENABLED.
# A parse failure must never silently stop surveillance; disabling is an explicit, positive act.
# Drive unreachable => the last cached copy keeps applying (the cache is replaced only by a good read).
refresh_registry(){
  local remote="$REGISTRY_REMOTE" root tmp="$REGISTRY.tmp"
  if [ -z "$remote" ]; then
    root=$( ( set +u; . "$HOME/cloud.env" 2>/dev/null; printf '%s' "${RCLONE_REMOTE:-gdrive:Cameras}" ) )
    remote="${root%%:*}:cameras.json"
  fi
  # Generous low-level retries: rclone's own pacer backs off on Drive's rateLimitExceeded, which the
  # shared rclone client_id hits constantly while cloud-sync uploads (2026-09-27: 4 of 5 reads refused,
  # so re-enabling Camara2 took >5 min to be seen). Slow is fine: this runs in the background.
  if rclone cat "$remote" --contimeout 15s --timeout 30s --retries 3 --low-level-retries 10 \
       > "$tmp" 2>"$tmp.err" && grep -q '"cameras"' "$tmp"; then
    mv -f "$tmp" "$REGISTRY"
    [ -e "$REGISTRY.failing" ] && { rm -f "$REGISTRY.failing"; log "✅ registry: cameras.json readable again"; }
  else
    if [ ! -e "$REGISTRY.failing" ]; then
      : > "$REGISTRY.failing"
      log "⚠ registry: cannot read cameras.json ($(grep -oE 'rateLimitExceeded|not found|dial tcp|no such host' "$tmp.err" | head -n 1)); keeping the cached copy"
    fi
    rm -f "$tmp"
  fi
  rm -f "$tmp.err"
  return 0
}

# Never let Drive stall supervision: the fetch runs in the background (one at a time) and only swaps
# the cache file atomically; the loop reads whatever the cache says right now.
REG_PID=""
refresh_registry_async(){
  [ -n "$REG_PID" ] && kill -0 "$REG_PID" 2>/dev/null && return 0
  refresh_registry &
  REG_PID=$!
}

# 0 = enabled (the default for anything unclear); 1 ONLY when the registry explicitly says
# "enabled":false for this camera id.
cam_enabled(){ # $1 = camera id (folder name, e.g. Camara2)
  local obj
  [ -r "$REGISTRY" ] || return 0
  obj=$(tr -d '\n' < "$REGISTRY" | grep -oE "\"$1\"[[:space:]]*:[[:space:]]*\{[^{}]*\}" | head -n 1)
  printf '%s' "$obj" | grep -qE '"enabled"[[:space:]]*:[[:space:]]*false' && return 1
  return 0
}

cam_id(){ # $1 = env name -> canonical camera id (CAM_LABEL, else the OUT_DIR folder name)
  local id out
  id=$(cam_env_var "$1" CAM_LABEL); [ -n "$id" ] && { printf '%s' "$id"; return; }
  out=$(cam_env_var "$1" OUT_DIR); [ -n "$out" ] && basename "$out"
}

# The keeper is not running for a disabled camera, so the watchdog publishes its state: the app then
# shows it greyed out ("disabled") instead of "not reporting" / "no signal".
write_disabled_status(){ # $1 = env name
  local out f id now
  out=$(cam_env_var "$1" OUT_DIR); [ -n "$out" ] || return 0
  f=$(cam_env_var "$1" HEALTH_FILE); [ -n "$f" ] || f="$out/status.json"
  id=$(cam_id "$1"); now=$(date +%s)
  mkdir -p "$(dirname "$f")" 2>/dev/null
  printf '{"camera":"%s","disabled":true,"disabled_since":%d,"updated":%d}\n' "$id" "$now" "$now" \
    > "$f.tmp" 2>/dev/null && mv -f "$f.tmp" "$f" 2>/dev/null
  return 0
}

# One camera, one supervision pass. A disabled camera is stopped ONCE (session killed, event + status
# written) and then left alone; re-enabling brings it back through the normal ensure_session path.
supervise_cam(){ # $1 = env name
  local cam="$1" id
  id=$(cam_id "$cam")
  if [ -n "$id" ] && ! cam_enabled "$id"; then
    if [ "${CAM_OFF[$cam]:-0}" != 1 ]; then
      CAM_OFF[$cam]=1
      tmux kill-session -t "$cam" 2>/dev/null || true
      log "⏸ [$cam] $id disabled in the app: session stopped, no retries"
      wlog_event "$cam" disabled "disabled in the app: session stopped"
      write_disabled_status "$cam"
    fi
    return 0
  fi
  if [ "${CAM_OFF[$cam]:-0}" = 1 ]; then
    CAM_OFF[$cam]=0
    log "▶ [$cam] $id re-enabled in the app"
    wlog_event "$cam" enabled "re-enabled in the app"
  fi
  ensure_session "$cam" "$(cam_cmd "$cam")"
  kick_stuck_segmenter "$cam" "$RING_BASE/$cam"
  kick_blind_detector "$cam" "$RING_BASE/$cam"
}

# A detector that has been delivering NO frames for DET_BLIND_KICK seconds is not going to fix itself
# by retrying — that is the lesson of 2026-08-12 (978 reconnects) and 2026-08-16 (481). Restart the
# whole camera session, which is exactly the manual fix that ends these episodes: ensure_session
# revives it on the next cycle with fresh ffmpegs and clean state.
#
# The guards below are NOT optional. An eager watchdog is worse than a passive one: get this wrong
# and it restarts the NVR in a loop, so nothing is ever recorded at all.
#   1. PING FIRST — no ping means the camera is off/away, and no local restart can fix that. This is
#      the same split reboot_camera() already makes between "wedged" and "unreachable".
#   2. BACKOFF — the wait after attempt n is DET_BLIND_KICK * DET_KICK_BACKOFF^n, so attempts land
#      about 5, 20 and 65 minutes into an outage; not every INTERVAL for fourteen hours.
#   3. A CEILING — after DET_KICK_MAX we stop and just hold the alarm; power-cycling a dead camera
#      forever only burns the battery that the app is trying to preserve.
#   4. AUTO-RESET — a healthy detector closes the episode, so a later, unrelated failure starts from
#      attempt 1 rather than inheriting an exhausted counter.
# Does the host answer at all? Returns on the FIRST reply, so a healthy camera costs one packet.
host_pings(){ # $1=host  $2=attempts
  local i=0
  while [ "$i" -lt "${2:-3}" ]; do
    ping -c1 -W2 "$1" >/dev/null 2>&1 && return 0
    i=$((i+1))
  done
  return 1
}

url_host(){ sed -E 's#^[a-z]+://([^@]*@)?([^:/]+).*#\2#'; }
locate(){ [ -r "$LOCATE_PY" ] || { echo "no $LOCATE_PY"; return 9; }; timeout 120 python3 "$LOCATE_PY" "$@" 2>/dev/null; }

# THE CAMERA MOVED (2026-09-29). The router has no DHCP reservations and 24 h leases, so a camera that
# is off for a day comes back at a different IP -- Camara2 went .23 -> .19 after 40 h unplugged, and
# the NVR, which only knew ".23" from cam2.env, spent 8 h calling it "unreachable, external fault"
# while the camera sat healthy two doors down. Nothing else here can fix that: guard 1 below stands
# down on "no ping", and if some other device takes the old IP it DOES ping, which reads as a wedge.
# So before the ladder, ask "is my camera still at its address?" (camera-locate.py probe: an
# authenticated DESCRIBE -- the creds are unique per camera, so only it can say yes). If not, sweep the
# /24 for the host that accepts those creds; exactly one match => rewrite camN.env to the new IP and
# restart the session. Rate-limited per camera, and anything unclear (helper missing, ambiguous match)
# changes nothing -- the old address stays and the ladder carries on as before.
relocate_camera(){ # $1=cam ; 0 = it moved and the session was restarted at the new address
  local cam="$1" url old new env now v
  now=$(date +%s)
  [ "$(( now - ${RELOC_LAST[$cam]:-0} ))" -ge "$RELOCATE_EVERY" ] || return 1
  RELOC_LAST[$cam]="$now"
  url=$(cam_env_var "$cam" RTSP_DETECT); [ -n "$url" ] || url=$(cam_env_var "$cam" RTSP_MAIN)
  old=$(printf '%s' "$url" | url_host); [ -n "$old" ] || return 1
  v=$(locate probe "$url")
  [ "$v" = ok ] && return 1                                # it is right where we think: not a move
  # Not found / ambiguous / no helper: say WHY, once per attempt. The first live attempt (2026-09-30)
  # missed and left no trace of the reason, because this line used to discard it.
  if ! new=$(locate find "$url" --exclude "$old"); then
    log "📍 [$cam] not at $old ('$v'); search: $(printf '%s' "$new" | tail -n 1 | cut -c1-300)"
    return 1
  fi
  case "$new" in *[!0-9.]*|'') log "📍 [$cam] search returned '$(printf '%s' "$new" | cut -c1-80)' — ignored"; return 1;; esac
  [ "$new" != "$old" ] || return 1
  env="$HOME/$cam.env"
  cp -f "$env" "$env.bak-relocate" 2>/dev/null
  # Only the host part of the RTSP URLs (…@OLD:port / //OLD:port) and a literal CAM_HOST line.
  sed -E "s#([@/])${old//./\\.}:#\1${new}:#g; s#^(CAM_HOST=\"?)${old//./\\.}(\"?)\$#\1${new}\2#" "$env" > "$env.tmp" \
    && mv -f "$env.tmp" "$env" || { rm -f "$env.tmp"; return 1; }
  log "📍 [$cam] camera moved: $old answers '$v', found at $new by its RTSP credentials — $cam.env updated, restarting session"
  wlog_event "$cam" relocated "camera moved $old -> $new (DHCP)"
  DET_KICKS[$cam]=0; DET_LAST[$cam]=0; DET_WELL[$cam]=0
  tmux kill-session -t "$cam" 2>/dev/null || true
  sleep 1
  ensure_session "$cam" "$(cam_cmd "$cam")"
  return 0
}

kick_blind_detector(){ # $1=cam  $2=ring_dir
  local cam="$1" ring="$2" st since blind n last wait_s host now
  tmux has-session -t "$cam" 2>/dev/null || return 0
  [ -r "$ring/.det_state" ] || return 0
  read -r st since < "$ring/.det_state" 2>/dev/null || return 0
  now=$(date +%s)
  if [ "${st:-}" != "DOWN" ]; then                         # guard 4: is the episode over?
    if [ "${DET_KICKS[$cam]:-0}" -gt 0 ]; then
      # Recovery has to HOLD. Restarting the session makes the fresh process publish a non-DOWN state
      # within seconds, and the old code read that as success: it cleared the attempt counter, so the
      # next kick was "attempt 1" all over again and neither DET_KICK_MAX nor the exponential backoff
      # could ever engage. On 2026-08-26 that produced a kick -> "recovered" -> kick loop every ~368s
      # for ten hours against a camera that needed a power-cycle -- precisely the "restarts the NVR in
      # a loop, so nothing is ever recorded" outcome this function's guards exist to prevent. And the
      # restart cadence itself then kept resetting the segmenter's 360s wedge timer, so the one
      # classifier that could have named the real fault never got to finish counting.
      if [ "${st:-}" = "INIT" ]; then DET_WELL[$cam]=0; return 0; fi   # "no frames yet" is not recovery
      [ "${DET_WELL[$cam]:-0}" -eq 0 ] && DET_WELL[$cam]="$now"
      [ "$(( now - ${DET_WELL[$cam]} ))" -lt "$DET_RECOVER_SECS" ] && return 0
      log "✅ detector [$cam] healthy for $(( now - ${DET_WELL[$cam]} ))s after ${DET_KICKS[$cam]} restart(s)"
      wlog_event "$cam" recovered "detector ok after ${DET_KICKS[$cam]} restart(s)"
      DET_KICKS[$cam]=0; DET_LAST[$cam]=0; DET_WELL[$cam]=0
    fi
    return 0
  fi
  DET_WELL[$cam]=0                                        # still DOWN: any partial recovery streak is void
  blind=$(( now - ${since:-0} ))
  [ "$blind" -ge "$DET_BLIND_KICK" ] || return 0
  relocate_camera "$cam" && return 0                       # before every guard: a moved camera is none of them
  n="${DET_KICKS[$cam]:-0}"
  if [ "$n" -ge "$DET_KICK_MAX" ]; then                    # guard 3: ceiling
    [ "${DET_KICKS[$cam]:-0}" = "$DET_KICK_MAX" ] && {
      log "🛑 detector [$cam] still blind after $n restarts (${blind}s) — standing down, alarm holds"
      wlog_event "$cam" giveup "blind ${blind}s after $n restarts"
      DET_KICKS[$cam]=$((DET_KICK_MAX + 1))                # log the give-up once, not every cycle
    }
    return 0
  fi
  last="${DET_LAST[$cam]:-0}"                              # guard 2: backoff
  if [ "$last" -gt 0 ]; then
    wait_s=$(( DET_BLIND_KICK * (DET_KICK_BACKOFF ** n) ))
    [ "$(( now - last ))" -lt "$wait_s" ] && return 0
  fi
  host=$(cam_env_var "$cam" RTSP_MAIN | sed -E 's#^[a-z]+://([^@]*@)?([^:/]+).*#\2#')
  # Several pings, not one: a single dropped ICMP on this -71 dBm link would otherwise stand the
  # watchdog down for a full cycle on a camera that is actually answering (observed 2026-08-26, when
  # the camera replied 12/12 from a shell moments after being declared unreachable).
  if [ -n "$host" ] && ! host_pings "$host" 5; then                  # guard 1: ping
    log "🔌 detector [$cam] blind ${blind}s but camera $host does not ping — external fault, not restarting"
    wlog_event "$cam" skipped "blind ${blind}s, camera unreachable"
    return 0
  fi
  DET_KICKS[$cam]=$((n + 1)); DET_LAST[$cam]="$now"
  log "🔄 detector [$cam] blind ${blind}s — restarting session (attempt ${DET_KICKS[$cam]}/${DET_KICK_MAX})"
  wlog_event "$cam" restart "detector blind ${blind}s, attempt ${DET_KICKS[$cam]}"
  # Kill AND revive in the same pass. Leaving the revival to the next cycle costs a full INTERVAL of
  # not recording — measured live on 2026-08-16: killed at 20:58:26, still gone at 21:00:23. The
  # whole point is to restore detection, so opening a two-minute recording hole to do it is a poor
  # trade, and a watchdog that stops recording is exactly the failure mode to avoid.
  tmux kill-session -t "$cam" 2>/dev/null || true
  sleep 1
  ensure_session "$cam" "$(cam_cmd "$cam")"
}

# CHARGER (2026-10-21). The phone asks its own smart plug for power: on at <= PHONE_CHARGE_LOW %, off at
# >= PHONE_CHARGE_HIGH % (phone-power.py auto; thresholds read from the environment, so they can live in
# watchdog.env). It replaces a fixed plug schedule that was found OFF, with the phone discharging, in
# the middle of its own charging window. Runs in the background, one pass at a time, so a slow
# termux-api or a LAN sweep for a moved plug never delays camera supervision.
CHG_PID=""
charger_tick(){
  [ -r "$PHONE_PLUG_CONF" ] && [ -r "$PHONE_POWER_PY" ] || return 0
  [ -n "$CHG_PID" ] && kill -0 "$CHG_PID" 2>/dev/null && return 0
  ( PHONE_CHARGE_LOW="${PHONE_CHARGE_LOW:-35}" PHONE_CHARGE_HIGH="${PHONE_CHARGE_HIGH:-85}" \
      timeout 180 python3 "$PHONE_POWER_PY" auto >> "$LOG" 2>&1 ) &
  CHG_PID=$!
}

# THE PHONE FELL OFF WI-FI (2026-12-23, 18 h 45 min). The router was fine and the phone was on, even
# charging, but Android stops looking for networks while the screen is off: it rejoined the second a
# person woke it. Same signature as 2026-08-14. So do what that person did -- light the screen
# (WifiNudge.java) -- while asking for the saved network, and if that is not enough, switch the radio
# off and on. The first live test (2026-12-24) needed 4 attempts: the screen was going dark every 3 s.
#
# There is no ceiling on purpose, unlike the camera ladder: an attempt restarts nothing and records
# nothing less, it only lights the screen for a few seconds, and giving up means staying offline until
# somebody walks over. Attempts just get spaced out (a router that is off all night is not hammered).
# "Cannot tell" (termux-api hung or missing) is not "down": it changes nothing.
WIFI_SINCE=0; WIFI_TRIES=0; WIFI_LAST=0; WIFI_NET=-1        # WIFI_NET: Android's id of the network we were last on
wifi_state(){ # prints "up <network id>" | down | unknown
  local j
  j=$(timeout 8 termux-wifi-connectioninfo 2>/dev/null </dev/null) || { echo unknown; return; }
  case "$j" in
    *'"supplicant_state": "COMPLETED"'*) echo "up $(printf '%s' "$j" | grep -o '"network_id": *[0-9]*' | grep -o '[0-9]*$')" ;;
    *'"supplicant_state"'*)              echo down ;;
    *)                                   echo unknown ;;
  esac
}
wifi_nudge(){ # $1 = heal|cycle  $2 = network id (-1 = unknown)
  ( unset LD_LIBRARY_PATH LD_PRELOAD; export CLASSPATH="$WIFI_NUDGE_JAR"
    timeout 60 /system/bin/app_process / WifiNudge "$1" 30 "$2" 2>&1 </dev/null | head -n 1 | cut -c1-300 )
}
phone_event(){ # $1=ev  $2=msg  [$3=svc, default wifi]
  printf '{"ts":%d,"cam":null,"svc":"%s","ev":"%s","msg":"%s"}\n' "$(date +%s)" "${3:-wifi}" "$1" "$2" >> "$PHONE_EVENTS" 2>/dev/null || true
}
wifi_tick(){
  [ -r "$WIFI_NUDGE_JAR" ] || return 0
  local now how out st net
  now=$(date +%s)
  read -r st net <<< "$(wifi_state)"
  case "$st" in
    up)
      WIFI_NET="${net:--1}"
      if [ "$WIFI_TRIES" -gt 0 ]; then
        log "✅ Wi-Fi back after $(( now - WIFI_SINCE ))s and $WIFI_TRIES attempt(s)"
        phone_event up "back after $(( now - WIFI_SINCE ))s, $WIFI_TRIES attempts"
        RELOC_LAST=()                                      # leases may have moved meanwhile: look for the cameras now
      fi
      WIFI_SINCE=0; WIFI_TRIES=0; WIFI_LAST=0
      return 0 ;;
    down) ;;
    *) return 0 ;;
  esac
  [ "$WIFI_SINCE" -gt 0 ] || WIFI_SINCE="$now"
  [ "$(( now - WIFI_SINCE ))" -ge "$WIFI_DOWN_KICK" ] || return 0
  if [ "$WIFI_TRIES" -ge "$WIFI_FAST_TRIES" ] && [ "$(( now - WIFI_LAST ))" -lt "$WIFI_SLOW_EVERY" ]; then return 0; fi
  WIFI_TRIES=$((WIFI_TRIES + 1)); WIFI_LAST="$now"
  how=heal; [ "$WIFI_TRIES" -ge 3 ] && [ "$(( WIFI_TRIES % 2 ))" = 1 ] && how=cycle   # 3rd, 5th, 7th...
  [ "$WIFI_TRIES" = 1 ] && phone_event down "phone off Wi-Fi, trying to reconnect"
  out=$(wifi_nudge "$how" "$WIFI_NET")
  log "📶 phone off Wi-Fi for $(( now - WIFI_SINCE ))s: attempt $WIFI_TRIES ($how): $out"
}

# --- The Tailscale tunnel -------------------------------------------------------------------------
# Away from home the app reaches the cameras THROUGH this phone, which is the tailnet's router to the
# LAN. Android does not bring that VPN back after a reboot unless it is set as always-on, and nothing
# here noticed: recording and uploads do not use it. On 2026-12-31 it was found down on a phone that
# had been up for 40 days. The app takes a public "connect" broadcast, so no screen is needed.
# Coming up resets the open connections (~8 s of recording), hence the spacing between attempts: a
# tunnel that cannot come up (login expired, switched off for good) must not cost footage all day.
TUNNEL_SINCE=0; TUNNEL_TRIES=0; TUNNEL_LAST=0
tunnel_state(){ # prints up | down | unknown
  local i
  i=$(timeout 8 ifconfig 2>/dev/null </dev/null)
  case "$i" in
    tun[0-9]*|*$'\n'tun[0-9]*) echo up ;;
    *lo:*|*wlan*)              echo down ;;
    *)                         echo unknown ;;
  esac
}
tunnel_connect(){ timeout 20 am broadcast -a "$TUNNEL_PKG.CONNECT_VPN" -n "$TUNNEL_PKG/.IPNReceiver" >/dev/null 2>&1 </dev/null; }
tunnel_installed(){ timeout 10 pm path "$TUNNEL_PKG" 2>/dev/null </dev/null | grep -q '^package:'; }
tunnel_tick(){
  [ -n "$TUNNEL_PKG" ] || return 0
  [ "$WIFI_SINCE" = 0 ] || return 0                          # no network, no tunnel: wifi_tick goes first
  local now gap
  now=$(date +%s)
  case "$(tunnel_state)" in
    up)
      if [ "$TUNNEL_TRIES" -gt 0 ]; then
        log "✅ remote tunnel back after $(( now - TUNNEL_SINCE ))s and $TUNNEL_TRIES attempt(s)"
        phone_event up "back after $(( now - TUNNEL_SINCE ))s, $TUNNEL_TRIES attempts" tunnel
      fi
      TUNNEL_SINCE=0; TUNNEL_TRIES=0; TUNNEL_LAST=0
      return 0 ;;
    down) ;;
    *) return 0 ;;
  esac
  [ "$TUNNEL_SINCE" -gt 0 ] || TUNNEL_SINCE="$now"
  [ "$(( now - TUNNEL_SINCE ))" -ge "$TUNNEL_DOWN_KICK" ] || return 0
  gap="$TUNNEL_EVERY"; [ "$TUNNEL_TRIES" -lt "$TUNNEL_FAST_TRIES" ] || gap="$TUNNEL_SLOW_EVERY"
  [ "$(( now - TUNNEL_LAST ))" -ge "$gap" ] || return 0
  tunnel_installed || return 0
  TUNNEL_TRIES=$((TUNNEL_TRIES + 1)); TUNNEL_LAST="$now"
  [ "$TUNNEL_TRIES" = 1 ] && phone_event down "remote live view unreachable, reconnecting" tunnel
  log "🛰 remote tunnel down for $(( now - TUNNEL_SINCE ))s: asking $TUNNEL_PKG to connect (attempt $TUNNEL_TRIES)"
  tunnel_connect || true
}

# Test hook: `WATCHDOG_LIB=1 . watchdog.sh` loads the functions without entering the supervision
# loop, so the recovery ladder above can be unit-tested. Must stay the last line before the loop.
[ "${WATCHDOG_LIB:-0}" = 1 ] && return 0

log "=== watchdog starts (checks every ${INTERVAL}s; segmenter kick at ${STALE_KICK}s; detector kick at ${DET_BLIND_KICK}s; cams: ${CAMS}) ==="
last_registry=0; last_charger=0
while true; do
  termux-wake-lock 2>/dev/null || true                      # idempotent: keeps the lock
  pgrep -x sshd >/dev/null 2>&1 || { sshd 2>/dev/null && log "▶ revived sshd"; }
  if [ "$(( $(date +%s) - last_registry ))" -ge "$REGISTRY_EVERY" ]; then
    refresh_registry_async; last_registry=$(date +%s)
  fi
  wifi_tick                                                 # before the cameras: without Wi-Fi none of them can be reached
  tunnel_tick
  for cam in $CAMS; do
    supervise_cam "$cam"
  done
  ensure_session cloud "cd ~ && exec ./cloud-sync.sh"
  if [ "$(( $(date +%s) - last_charger ))" -ge "$PHONE_POWER_EVERY" ]; then
    charger_tick; last_charger=$(date +%s)
  fi
  trim_log
  sleep "$INTERVAL"
done
