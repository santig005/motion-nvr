#!/data/data/com.termux/files/usr/bin/bash
# record-preroll.sh — Continuous recording with PRE-ROLL (mini-NVR) for one camera.
#
# Three pieces, one session:
#   1) SEGMENTER: a permanent ffmpeg records the 2K stream (ch0) into fixed segments in a ring
#      buffer (RING_DIR), outside the folder that gets uploaded. With a long GOP each segment lasts
#      about as long as the GOP (~12s).
#   2) DETECTOR: detects motion on the cheap 360p sub-stream (ch1) and writes the motion WINDOWS
#      (start end, epoch) to a file. Same debounce/threshold as a plain motion recorder.
#   3) KEEPER: moves to OUT_DIR the segments that overlap a motion window (with their pre-roll
#      already inside the segment) + metrics + notifies the gallery; deletes idle ring segments.
#
# Why pre-roll over record-on-trigger: latency ~0 (always recording) and it captures the moment
# BEFORE the trigger; it never misses short events (detection only decides what to keep).
# Uses 2 RTSP connections (record on ch0, detect on ch1).
#
# Config (from ~/cam.env or $CAM_ENV). Reuses the detector vars and adds:
#   RING_DIR        ring buffer of segments (default: /sdcard/Movies/.ring/cam1; MUST be OUTSIDE Cameras)
#   SEG_TIME        target segment duration in s (real ~GOP; default: 4)
#   PREROLL         seconds before motion to keep (default: 3) [slack for neighbouring segments]
#   POSTROLL        seconds after the DETECTOR's last motion (default: 5). Two jobs: (a) gap to MERGE
#                   motions into one event/clip, (b) segment slack. NOT the final clip tail: the real
#                   tail is set by TAIL_PAD (content-based trimming).
#   TAIL_PAD        seconds of tail after the last REAL motion measured on the 2K (default: 2.5). The
#                   keeper profiles each clip and trims the dead tail to last_motion + TAIL_PAD
#                   (immune to the 360<->2K skew). Raising POSTROLL to merge long pauses does NOT
#                   lengthen the clip tail.
#   RING_KEEP_MIN   minutes an idle segment lives in the ring before being deleted (default: 5)
#   BATTERY_HIST            local file with recent (epoch,pct) discharge samples (default:
#                           ~/.battery_hist_<cam>; NOT uploaded). Reset whenever charging=true.
#   BATTERY_HIST_WINDOW_SECS regression window for the discharge-rate estimate (default: 14400 = 4h)
#   BATTERY_FLOOR_PCT       battery % the ETA extrapolates to (default: 5)
#   LOG_MAX_KB              cap on the cam log before it's trimmed to its newest half (default: 2048)
#   DISK_FREE_MIN_MB        free-space floor; below it the oldest clips are pruned so a full disk
#                           can't silently stop recording, and disk_free_mb is emitted to status.json
#                           (default: 500)
set -u
ENV_FILE="${CAM_ENV:-$HOME/cam.env}"
if [ -f "$ENV_FILE" ]; then . "$ENV_FILE"; fi

: "${RTSP_MAIN:?Missing RTSP_MAIN}"               # 2K stream that gets recorded (segmenter)
RTSP_DETECT="${RTSP_DETECT:-$RTSP_MAIN}"          # detection stream (360p)
RTSP_TIMEOUT="${RTSP_TIMEOUT:-10000000}"
OUT_DIR="${OUT_DIR:-$HOME/recordings}"            # final clips (these get uploaded)
RING_DIR="${RING_DIR:-/sdcard/Movies/.ring/cam1}"
SEG_TIME="${SEG_TIME:-4}"
PREROLL="${PREROLL:-3}"
POSTROLL="${POSTROLL:-5}"
TAIL_PAD="${TAIL_PAD:-2.5}"
RING_KEEP_MIN="${RING_KEEP_MIN:-5}"
FAIL_THRESHOLD="${FAIL_THRESHOLD:-5}"           # consecutive connection failures before flagging the camera down
HEALTHY_SECS="${HEALTHY_SECS:-8}"               # if a connection lasted >= this, count it as healthy (reset failures)
RETRY_MAX="${RETRY_MAX:-60}"                     # cap of the retry backoff (s); avoids hammering the camera
DET_RETRY_MAX="${DET_RETRY_MAX:-20}"             # the DETECTOR's own, lower cap (see the note at its backoff): no detector = no clips at all, so it must not be the one that waits longest
FALLBACK_AFTER="${FALLBACK_AFTER:-3}"           # consecutive short (<HEALTHY_SECS) 2K runs before dropping to the sub-stream
RETRY_2K_SECS="${RETRY_2K_SECS:-180}"           # while on the sub-stream, re-probe the 2K this often to switch back
# Flapping guard: the FALLBACK_AFTER path only catches runs that can't even hold HEALTHY_SECS. A
# camera whose 2K link "connects, holds ~10s, drops, repeats" clears HEALTHY_SECS every time, so
# sfails keeps resetting and it hammers the 2K forever (hundreds of drops/hour) instead of recording
# a stable sub-stream. These vars add a rolling-window count so that pattern also falls back to SUB.
SUSTAINED_2K_SECS="${SUSTAINED_2K_SECS:-90}"    # a 2K run lasting >= this = genuinely stable -> clears the flap history
SEG_STALL_SECS="${SEG_STALL_SECS:-45}"          # a live capture that lands no segment this long is stalled -> kill it (healthy: one every <=~12s)
FLAP_WINDOW_SECS="${FLAP_WINDOW_SECS:-180}"     # rolling window (s) over which short-lived 2K drops are counted
FLAP_MAX_DROPS="${FLAP_MAX_DROPS:-4}"           # that many 2K drops within FLAP_WINDOW_SECS -> fall back to the sub-stream
DET_FPS="${DET_FPS:-6}"
DET_CROP="${DET_CROP:-210:360:226:0}"
DIFF_TH="${DIFF_TH:-20}"
YAVG_TH="${YAVG_TH:-0.4}"
DEBOUNCE="${DEBOUNCE:-2}"
DET_GRACE="${DET_GRACE:-3}"                     # after a detector (re)connect, ignore motion triggers for this many s (reconnect frames glitch -> false events)
MIN_CLIP="${MIN_CLIP:-1.5}"
METRIC_CROP="${METRIC_CROP:-760:1296:818:0}"
LOG="${LOG:-$HOME/logs/cam1.motion.log}"
METRICS="${METRICS:-$OUT_DIR/metrics.csv}"
MWIN="$RING_DIR/.motion_windows"                  # motion windows (epoch): "start end"
BUILD_DIR="$RING_DIR/.building"                   # one empty file "start_end" per window whose clip is being built right now
REC_STATE="$RING_DIR/.rec_state"                  # segmenter -> keeper: "MODE DROPS1H" (recording-quality signal for status.json)
# Detector health, published separately from recording health. These are DIFFERENT failures and only
# one of them was ever surfaced: the segmenter can hold a perfect 2K while the detector is locked out
# of the sub-stream, and then we record continuously into the ring and build NOTHING, because clips
# are motion-triggered. That is exactly the 2026-08-12 outage: 4h20m of healthy 2K, 978 detector
# reconnects, zero motion events, zero clips — with status.json reporting ok:true the whole time.
DET_STATE="$RING_DIR/.det_state"                  # detector -> keeper: "OK 0" | "DOWN <since_epoch>"
DET_DOWN_SECS="${DET_DOWN_SECS:-180}"             # detector delivering no frames this long => report detector_ok:false
# --- Fallback detector over the RING (see ring_detector_loop) --------------------------------------
# The RTSP detector is a single point of failure that has now caused two total outages (2026-08-12,
# 4h20m; 2026-08-16, 13h40m). In both, the ring was filling perfectly with the very footage we needed
# — we simply had no one looking at it, because detection only ever ran over a second RTSP session.
# This scans the segments already on disk instead, so a dead detector degrades to "clips arrive ~15s
# late" rather than "no clips at all". Measured on the phone (12s 2K segment, 8 cores): 1.33s scaled
# to 360p vs 3.39s at full 2K vs 1.03s to merely decode — i.e. ~11% of ONE core, and it only ever runs
# while the RTSP detector is down, so steady-state cost is exactly zero.
RING_DET="${RING_DET:-1}"                         # 0 disables the fallback entirely
RING_DET_POLL="${RING_DET_POLL:-10}"              # how often to look for new segments to scan (s)
RING_DET_SCALE="${RING_DET_SCALE:-640:360}"       # downscale before analysis: 2.5x cheaper, same crop/threshold as the RTSP detector
RING_DET_STATE="$RING_DIR/.ring_det"              # ring detector -> log/status: "1 <since>" while it is the one detecting
WEDGE_STATE="$RING_DIR/.wedge_state"              # segmenter -> keeper: "1 <since_epoch>" while the camera is classified WEDGED
NOPING_STATE="$RING_DIR/.noping_state"            # segmenter: epoch when the camera last failed to answer ping (see wedge_due)
NET_STATE="$RING_DIR/.net_state"                  # keeper: "1 <since_epoch>" while classify_net calls the link DEGRADED (see classify_net)
NET_DEGRADED_LOSS_PCT="${NET_DEGRADED_LOSS_PCT:-15}"  # a wifi.jsonl sample counts BAD at/above this link_loss_pct
NET_DEGRADED_P90_MS="${NET_DEGRADED_P90_MS:-150}"     # ...or at/above this link_p90_ms. 100% loss omits p90 entirely (link_json) and always counts BAD
NET_DEGRADED_SAMPLES="${NET_DEGRADED_SAMPLES:-3}"     # this many consecutive BAD samples (~WIFI_SAMPLE_SECS apart) -> DEGRADED
NET_RECOVERED_SAMPLES="${NET_RECOVERED_SAMPLES:-2}"   # this many consecutive clean samples -> clears it
# Segmenter capture health, PERSISTED so it survives a watchdog restart: "<UP|DOWN|INIT> <since> <firstfail>".
# Two jobs in one file. (a) It gives the keeper a real up/down signal for the segmenter lane, distinct
# from `recording` (which measures the ring's OUTPUT; this measures whether the capture session itself
# is producing). (b) `firstfail` -- how long we have gone with produced=0 -- used to live in a local of
# segmenter_loop, so the watchdog's ~368s restart cadence reset it before WEDGE_AFTER_SECS=360 could
# ever elapse: on 2026-08-26 a 10h camera wedge was never once classified, losing the race by ~9s every
# cycle. Persisting it is what makes the wedge classifier able to fire at all.
SEG_STATE="$RING_DIR/.seg_state"
HEALTH_FILE="${HEALTH_FILE:-$OUT_DIR/status.json}"          # camera health (uploaded to Drive; read by the app)
# Telemetry lives in the CAMERA's folder, not at CAMERAS_DIR root (2026-09-26, multi-camera step 1).
# wifi.jsonl and daily_health.jsonl are REWRITTEN by their keeper (cap trim, per-day upsert); with two
# keepers sharing one root file, one camera's rewrite could drop the other's lines. One folder per
# camera = one rewriter per file. The app finds them by name anywhere on Drive and merges.
EVENTS_LOG="${EVENTS_LOG:-$OUT_DIR/events.jsonl}"                # THIS camera's event log (depth 2, next to status.json); keeper + watchdog append, cloud-sync uploads it and is its ONLY trimmer
CAM_LABEL="${CAM_LABEL:-$(basename "$OUT_DIR")}"             # canonical camera id, e.g. "Camara1" (OUT_DIR = camera root)
# Suffix on every clip name (mt_YYYYMMDD_HHMMSS_<tag>.mp4). With several cameras, two clips can start in
# the same second; the app keys favourites, labels, its catalog and offline files by clip NAME, so a
# bare timestamp would make them collide. Filename-safe form of CAM_LABEL. Clips from before 2026-09-26
# have no suffix; every parser (app, cloud-sync favourites) reads only the leading mt_<date>_<time>.
CLIP_TAG="${CLIP_TAG:-$(printf '%s' "$CAM_LABEL" | tr -c 'A-Za-z0-9-' '_')}"
UPLOAD_QUEUE="${UPLOAD_QUEUE:-$HOME/.upload_queue}"          # shared FIFO of finalized clips, drained by cloud-sync (all cameras)
STALE_SECS="${STALE_SECS:-75}"                   # no new segment for > this => recording down (segments ~12s)
# Camera-level recovery. The segmenter can reconnect ffmpeg forever, but if the CAMERA's own RTSP
# service is wedged (accepts TCP yet returns "Invalid data" on BOTH channels) no reconnect helps —
# only a camera reboot clears it (verified 2026-07-27: a ~12h wedge, HTTP/ping alive, RTSP dead;
# hammering the HTTP snapshot did NOT un-stick it; it cleared only on a real reboot). These gate the
# wedged-camera classifier + reboot hook in the segmenter.
# 240, not the original 360 (2026-10-22): over 26 days of events.jsonl, every capture outage that
# cleared on its own was over in < 200 s (36 under 150 s, three of 152/156/198 s, none at 240-360 s),
# while all 7 real wedges sat dead until power-cycled. The extra two minutes bought no safety -- they
# were just two more minutes of not recording, on every wedge. 240 also lands before the watchdog's
# 300 s detector-blind restart, so a wedge is power-cycled instead of first being restarted uselessly.
WEDGE_AFTER_SECS="${WEDGE_AFTER_SECS:-240}"      # continuous produced=0 this long while the camera still pings => RTSP wedged (reboot candidate)
REBOOT_EVERY_SECS="${REBOOT_EVERY_SECS:-600}"    # min gap between camera-reboot attempts (avoid reboot loops)
WEDGE_RETRY_SECS="${WEDGE_RETRY_SECS:-60}"       # once classified wedged, retry at this slow cadence (the 5s dance changes nothing and costs battery)
# Power-cycle lever for a wedged camera (e.g. a smart plug). Empty = alert only, as before. The command
# must cut power, wait, and restore it; it runs under `timeout`. Guarded by a PERSISTED, growing gap:
# `last_reboot` in segmenter_loop is process RAM, which the watchdog's restarts wipe -- the same trap as
# 2026-08-26 -- and a guard that resets is how a flaky camera turns into a power-cycling loop.
CAM_POWER_CMD="${CAM_POWER_CMD:-}"
# After this many in a day the gap grows (30 min, then 60), but it never stops trying. It used to stop:
# on 2026-12-22 the 6th was spent by 04:20, the camera wedged again at 04:42 and stayed dead until the
# counter reset at midnight, ~19 h; that first cycle brought it back in one minute. So had all the other
# 44 on record since 11-22 (1-11 min each): the cap was not preventing anything, only the recovery.
REBOOT_FAST_PER_DAY="${REBOOT_FAST_PER_DAY:-6}"
REBOOT_SLOW_MAX_SECS="${REBOOT_SLOW_MAX_SECS:-3600}"          # the gap never grows past this
REBOOT_STATE="$RING_DIR/.reboots"                 # "<YYYYMMDD> <count today> <last attempt epoch>"
CAM_HOST="${CAM_HOST:-$(printf '%s' "$RTSP_MAIN" | sed -E 's#^[a-z]+://([^@]*@)?([^:/]+).*#\2#')}"  # camera IP/host for ping + control
LOCATE_PY="${LOCATE_PY:-$HOME/camera-locate.py}" # "is the device at CAM_HOST really this camera?" (RTSP creds); see reboot_camera
# Who's on the LAN at the moment a wedge is classified (2026-11-23): a congestion investigation found
# the culprit for one outage only because someone was awake to check the router; a second, earlier
# outage the same morning went unexplained. ROUTER_SNAPSHOT_PY empty = feature off (no router creds
# configured). Fire-and-forget: backgrounded + time-limited so a slow/unreachable router (plausibly
# the very thing causing the wedge) can never stall recovery.
ROUTER_SNAPSHOT_PY="${ROUTER_SNAPSHOT_PY:-$HOME/router-snapshot.py}"
ROUTER_SNAPSHOT_LOG="${ROUTER_SNAPSHOT_LOG:-$OUT_DIR/wedge_snapshots.jsonl}"
snapshot_lan(){ # $1=reason (e.g. "wedged", "network_degraded")
  [ -n "$ROUTER_SNAPSHOT_PY" ] && [ -r "$ROUTER_SNAPSHOT_PY" ] || return 0
  ( timeout 15 python3 "$ROUTER_SNAPSHOT_PY" "$1" "$ROUTER_SNAPSHOT_LOG" >>"$LOG" 2>&1 & )
}
HEARTBEAT_SECS="${HEARTBEAT_SECS:-1200}"         # periodic status.json refresh (heartbeat + battery), ~20min
WIFI_LOG="${WIFI_LOG:-$OUT_DIR/wifi.jsonl}"                     # dense Wi-Fi time series, per camera (depth 2); rides cloud-sync's *.jsonl lane; keeper is its ONLY writer
WIFI_SAMPLE_SECS="${WIFI_SAMPLE_SECS:-120}"                      # how often to sample the Wi-Fi radio. Fine enough to correlate an RTSP wedge with RF (20min was useless for that); cheap on a charging phone
WIFI_MAX_LINES="${WIFI_MAX_LINES:-43200}"                        # line cap on wifi.jsonl (~60 days at 120s, more in practice -- gaps during outages stretch a line's real coverage past the nominal interval, same reason the old 2000-line cap actually held ~5-6 days, not the 2.8 its comment claimed). 2026-11-23: a wedge-pattern investigation needed Wi-Fi context from weeks back and the old cap had already thrown it away
LINK_PINGS="${LINK_PINGS:-20}"                                   # pings to the camera per Wi-Fi sample (0.2s apart -> ~4s); 20 gives 5% loss resolution. 0 disables the link probe
BATTERY_HIST="${BATTERY_HIST:-$HOME/.battery_hist_$CAM_LABEL}"   # local-only (NOT uploaded): recent (epoch,pct) while discharging
BATTERY_LOG="${BATTERY_LOG:-$OUT_DIR/battery.jsonl}"             # UPLOADED battery series, one line per heartbeat (depth 2, rides cloud-sync's *.jsonl lane); the app backfills its graph from it
BATTERY_LOG_MAX_LINES="${BATTERY_LOG_MAX_LINES:-1100}"            # ~15 days at the 20-min heartbeat; a few KB per re-upload
FULL_SINCE=0          # epoch when battery first reached 100 % while charging; 0 = not tracking
BATTERY_HIST_WINDOW_SECS="${BATTERY_HIST_WINDOW_SECS:-14400}"    # regression window for the discharge rate (~4h)
BATTERY_FLOOR_PCT="${BATTERY_FLOOR_PCT:-5}"                      # % the ETA extrapolates to (phone effectively dead)
LOG_MAX_KB="${LOG_MAX_KB:-2048}"                                # cap on the cam log before it's trimmed to its newest half
DISK_FREE_MIN_MB="${DISK_FREE_MIN_MB:-500}"                     # emergency floor: below this, prune oldest clips so recording never dies on a full disk
DAILY_HEALTH="${DAILY_HEALTH:-$OUT_DIR/daily_health.jsonl}"                    # long-horizon rollup, per camera (depth 2); rides cloud-sync's *.jsonl refresh lane; keeper is its ONLY writer
HEALTH_ACC="${HEALTH_ACC:-$HOME/.health_acc_$CAM_LABEL}"                        # local-only (NOT uploaded) running per-day accumulator; single writer = keeper, no concurrency
SYNC_STATUS_FILE="${SYNC_STATUS_FILE:-$(dirname "$OUT_DIR")/sync_status.json}"  # cloud-sync's health file; keeper READS it to fold sync failures in (never shared-write)
SYNC_STALE_SECS="${SYNC_STALE_SECS:-900}"                       # cloud-sync's fast lane not completing for this long => sync is DOWN (it runs every ~60s)
QUAL_STATE="$RING_DIR/.qual_state"                              # last recording quality PUBLISHED to the app ("2K"|"SUB"); persisted so a `degraded` is always closed by exactly one `restored`
DAILY_REFRESH_SECS="${DAILY_REFRESH_SECS:-300}"                 # how often today's partial daily_health line is rewritten
ACC_SAVE_SECS="${ACC_SAVE_SECS:-60}"                            # how often the accumulator itself is flushed; bounds what a restart can lose to this many seconds
DAILY_HEALTH_MAX_LINES="${DAILY_HEALTH_MAX_LINES:-800}"         # line cap on daily_health.jsonl (~365 lines/cam/year; keeps it from growing forever)

mkdir -p "$OUT_DIR" "$RING_DIR" "$(dirname "$LOG")"
# Clips still owed when the previous process died. This used to be a plain `: > "$MWIN"`, so every
# restart (a relocation, a blind detector, a deploy) threw away the events not yet turned into clips,
# with their footage still in the ring. BUILD_DIR covers the ones that had already left the list and
# were being built. Anything too old for the ring is dropped by the keeper, as always.
mkdir -p "$BUILD_DIR" 2>/dev/null || true
restore_windows(){
  local f n
  for f in "$BUILD_DIR"/*_*; do
    [ -e "$f" ] || continue
    n=$(basename "$f"); echo "${n%_*} ${n#*_}" >> "$MWIN"; rm -f "$f"
  done
  if [ -s "$MWIN" ]; then
    grep -E '^[0-9]+ [0-9]+$' "$MWIN" | sort -u > "$MWIN.tmp"; mv -f "$MWIN.tmp" "$MWIN"
  else
    : > "$MWIN" 2>/dev/null || true
  fi
}
restore_windows
# Startup state. These three lines used to assert "2K, detector fine, not wedged" on EVERY process
# start -- and the watchdog restarts this process every ~6 min during an incident, so the restart
# itself manufactured a clean bill of health. On 2026-08-26 that painted ~65s of fake "recording in
# 2K" into the app once per cycle for 10h while the ring stayed empty. Health is now only ever
# asserted from observed evidence: INIT means "nothing seen yet", which counts as neither up nor
# down, and the wedge verdict is INHERITED (the classifier needs 360s of continuous failure and
# never once got that from scratch between restarts).
printf 'INIT 0\n' > "$REC_STATE" 2>/dev/null || true                  # mode unknown until a run actually produces
printf 'INIT %s\n' "$(date +%s)" > "$DET_STATE" 2>/dev/null || true   # no frames seen yet != detector healthy
[ -s "$WEDGE_STATE" ] || printf '0 0\n' > "$WEDGE_STATE" 2>/dev/null || true   # inherit; a produced segment is what clears it
[ -s "$SEG_STATE" ]   || printf 'INIT %s 0\n' "$(date +%s)" > "$SEG_STATE" 2>/dev/null || true
touch "$RING_DIR/.nomedia" 2>/dev/null            # keep the gallery from indexing the ring
# (Recording's "down since" used to be this in-RAM global. It now lives in the persisted accumulator
# as ACC_rec_SINCE -- a process-local watermark is exactly what the watchdog restart kept erasing.)
LAST_RSSI=""; LAST_WIFI_FREQ=""; LAST_RSSI_TS=0    # cached Wi-Fi sample (set by sample_wifi); write_status emits it WITHOUT its own termux-api call
LAST_LINK_LOSS=""; LAST_LINK_MED="-"; LAST_LINK_P90="-"; LAST_LINK_TS=0   # cached phone->camera ping sample (set by sample_wifi), same contract
log(){ echo "$(date '+%F %T') $*" | tee -a "$LOG"; }

# Global event log (one short JSON object per line) at the CAMERAS_DIR root. cloud-sync uploads it
# (via its *.jsonl refresh include) and is the ONLY writer that trims it. Never log URLs/creds. The
# append is a single small line via >> (atomic), so it stays safe next to cloud-sync's appends.
log_event(){ # $1=svc  $2=ev  $3=msg  $4=dur_s (optional)
  local d=""
  [ -n "${4:-}" ] && d=",\"dur_s\":$4"
  printf '{"ts":%d,"cam":"%s","svc":"%s","ev":"%s"%s,"msg":"%s"}\n' \
    "$(date +%s)" "$CAM_LABEL" "$1" "$2" "$d" "$3" >> "$EVENTS_LOG" 2>/dev/null || true
}

# Cap the (verbose, ffmpeg-fed) cam log so a long run can't fill the disk on its own — trims to the
# newest half once it passes LOG_MAX_KB. Ported from cloud-sync.sh, which was the only log rotator.
trim_log(){
  local sz
  sz=$(stat -c %s "$LOG" 2>/dev/null) || return 0
  [ "$sz" -gt $((LOG_MAX_KB * 1024)) ] || return 0
  tail -c $((LOG_MAX_KB * 1024 / 2)) "$LOG" > "$LOG.tmp" 2>/dev/null && mv -f "$LOG.tmp" "$LOG" 2>/dev/null
}

# Free space (MB) on the filesystem that holds the recordings. -Pk (POSIX, KiB) is the most portable
# df form; convert to MB ourselves rather than rely on a -m flag that busybox df may not have.
disk_free_mb(){ df -Pk "$OUT_DIR" 2>/dev/null | awk 'NR==2{print int($4/1024); exit}'; }

# Last-resort space reclaim: if free space drops below DISK_FREE_MIN_MB, delete the OLDEST final
# clips (mp4 + their jpg) until back above the floor, so a full disk never silently kills recording
# (cloud-sync only purges local AFTER a confirmed upload; if Drive is down/full for days, OUT_DIR
# grows unbounded). This can drop clips that haven't uploaded yet — a deliberate trade: losing the
# oldest footage beats recording stopping entirely. Favourites are safe: cloud-sync keeps their Drive
# original, so they're re-downloadable even if their local copy here is reclaimed.
emergency_prune(){
  local free removed=0 oldest
  free=$(disk_free_mb); [ -z "$free" ] && return 0
  [ "$free" -ge "$DISK_FREE_MIN_MB" ] && return 0
  while [ -n "$free" ] && [ "$free" -lt "$DISK_FREE_MIN_MB" ]; do
    oldest=$(ls -1tr "$OUT_DIR"/*/*/*/mt_*.mp4 2>/dev/null | head -n1)
    [ -z "$oldest" ] && break
    rm -f "$oldest" "${oldest%.mp4}.jpg"
    removed=$((removed+1))
    free=$(disk_free_mb)
  done
  [ "$removed" -gt 0 ] && log "🧯 disk low (<${DISK_FREE_MIN_MB}MB): emergency-pruned $removed oldest clip(s); free now ${free:-?}MB"
}

# NVR health -> status.json (cloud-sync uploads it; the app reads it). The recording signal is
# SEGMENT FRESHNESS (are new seg_*.mp4 files appearing?), which is what actually matters. The keeper
# writes it: on transitions (ok<->down) and as a heartbeat every HEARTBEAT_SECS (for battery and so
# the app can detect "NVR not reporting" if the updated field goes stale).

# Reads the battery via termux-api (if installed + Termux:API app). Prints "PCT true|false" or fails.
read_battery(){
  command -v termux-battery-status >/dev/null 2>&1 || return 1
  local j pct st chg=false
  j=$(timeout 8 termux-battery-status 2>/dev/null) || return 1
  pct=$(printf '%s' "$j" | grep -o '"percentage"[^,}]*' | grep -o '[0-9]\+' | head -1)
  st=$(printf '%s' "$j" | grep -o '"status"[^,}]*' | sed 's/.*: *"//; s/".*//')
  [ -z "$pct" ] && return 1
  case "$st" in CHARGING|FULL) chg=true;; esac
  echo "$pct $chg"
}

# Battery autonomy estimate. Piggybacks on the existing heartbeat (no new wakeups). While
# discharging, appends (epoch,pct) to a small local history file and fits a simple linear
# regression over the recent window to get a %/h rate, extrapolated to BATTERY_FLOOR_PCT for an
# ETA in minutes. Charging resets the history (the slope changes sign, old points are meaningless).
# Not uploaded: it's phone-local state, not something the app needs to see directly.
update_battery_history(){ # $1=pct  $2=charging(true/false)
  local pct="$1" chg="$2" now
  now=$(date +%s)
  if [ "$chg" = "true" ]; then
    : > "$BATTERY_HIST" 2>/dev/null
    return
  fi
  echo "$now $pct" >> "$BATTERY_HIST" 2>/dev/null
  awk -v cutoff="$((now - BATTERY_HIST_WINDOW_SECS))" '$1>=cutoff' "$BATTERY_HIST" > "$BATTERY_HIST.tmp" 2>/dev/null \
    && mv -f "$BATTERY_HIST.tmp" "$BATTERY_HIST" 2>/dev/null
}

# Prints "pct_per_h eta_minutes" or fails (nothing printed) if there isn't enough signal yet.
# NOTE the "$BATTERY_HIST" argument and the </dev/null on the awk below — BOTH matter. This awk was
# written without an input file, so it read STDIN and never once looked at the history it exists to
# regress: every call fell straight through `if (n < 2) exit 1`, and `eta_minutes` has silently
# never appeared in status.json since the feature shipped (2026-07-04). Worse, that only stayed
# harmless because the NVR is started with its stdin already at EOF; from an interactive shell the
# same awk BLOCKS on the terminal, and since write_status() calls this on every heartbeat, it would
# wedge the keeper — and with it the whole health/status path — forever. The redirect makes that
# failure mode impossible regardless of how the script is launched. Found by termux/tests/.
compute_battery_eta(){ # $1=current pct
  [ -s "$BATTERY_HIST" ] || return 1
  awk -v cur="$1" -v floor="$BATTERY_FLOOR_PCT" '
    { n++; x[n]=$1; y[n]=$2 }
    END {
      if (n < 2) exit 1
      # Running-minimum filter: drop upward blips (battery-reporting noise) while discharging,
      # so the regression sees a monotonic-ish trend instead of jitter.
      fm = y[1]; fn = 0
      for (i=1; i<=n; i++) if (y[i] <= fm) { fm=y[i]; fn++; fx[fn]=x[i]; fy[fn]=y[i] }
      if (fn < 2) exit 1
      sx=0; sy=0
      for (i=1; i<=fn; i++) { sx+=fx[i]; sy+=fy[i] }
      mx=sx/fn; my=sy/fn
      num=0; den=0
      for (i=1; i<=fn; i++) { dx=fx[i]-mx; num+=dx*(fy[i]-my); den+=dx*dx }
      if (den <= 0) exit 1
      rate_h = -(num/den) * 3600          # %/h; positive while discharging
      if (rate_h <= 0.01) exit 1          # flat/insufficient signal -> no estimate
      eta = (cur - floor) / rate_h * 60
      if (eta < 0) eta = 0
      printf "%.2f %d", rate_h, eta
    }' "$BATTERY_HIST" </dev/null
}

# Reads the Wi-Fi signal via termux-api (if installed). Prints "RSSI FREQ_MHZ" (e.g. "-68 2412") or
# fails. Best-effort by design: unlike the battery gauge, a missing RSSI is NOT a silent-failure hazard
# (nothing depends on it to keep recording), so when it can't be read we simply omit the field rather
# than publish an explicit "unknown". It exists because the camera wedges have correlated with weak RF
# — −68 dBm on 2.4 GHz — and until now the signal was only ever measured by hand mid-incident, never
# recorded, so it could never be correlated with an outage after the fact.
read_rssi(){
  command -v termux-wifi-connectioninfo >/dev/null 2>&1 || return 1
  local j rssi freq
  j=$(timeout 8 termux-wifi-connectioninfo 2>/dev/null) || return 1
  rssi=$(printf '%s' "$j" | grep -o '"rssi"[^,}]*' | grep -o '\-\?[0-9]\+' | head -1)
  freq=$(printf '%s' "$j" | grep -o '"frequency_mhz"[^,}]*' | grep -o '[0-9]\+' | head -1)
  [ -z "$rssi" ] && return 1
  printf '%s %s' "$rssi" "${freq:-0}"
}

# Reads iputils ping output on stdin and prints "LOSS_PCT MED_MS P90_MS" (integers, rounded), or
# "LOSS_PCT - -" when nothing came back. Fails if there's no summary line (ping never ran). Separate
# from read_link so the parsing is testable against real captured output.
parse_ping(){
  awk '
    /time=/ { for (i = 1; i <= NF; i++) if ($i ~ /^time=/) t[++n] = substr($i, 6) + 0 }
    / packet loss/ { for (i = 1; i <= NF; i++) if ($i ~ /%$/) { loss = $i; sub(/%/, "", loss) } }
    END {
      if (loss == "") exit 1
      if (n == 0) { printf "%d - -", loss + 0.5; exit 0 }
      for (i = 2; i <= n; i++) { x = t[i]; j = i - 1; while (j > 0 && t[j] > x) { t[j+1] = t[j]; j-- } t[j+1] = x }
      k = int(n * 0.9 + 0.999); if (k > n) k = n
      printf "%d %d %d", loss + 0.5, t[int((n + 1) / 2)] + 0.5, t[k] + 0.5
    }'
}

# Probes the phone->camera Wi-Fi path with LINK_PINGS pings. This is the link-quality signal the RSSI
# above can't be: Android only refreshes the RSSI while the SCREEN IS ON, so on this headless NVR it
# sat at −68 for 53h straight and read a "normal" −72 through the 2026-09-22 night where the link
# lost 5% of packets at a 368ms p90 and recording dropped ~50 times (found by pinging from the PC).
# Pinging the camera measures exactly the path the RTSP stream takes, both Wi-Fi hops included.
read_link(){
  [ "${LINK_PINGS:-0}" -gt 0 ] && [ -n "$CAM_HOST" ] || return 1
  command -v ping >/dev/null 2>&1 || return 1
  timeout $((LINK_PINGS / 5 + 6)) ping -n -c "$LINK_PINGS" -i 0.2 -W 1 "$CAM_HOST" 2>/dev/null | parse_ping
}

# JSON fragment for the cached link sample (,"link_loss_pct":N[,"link_med_ms":N,"link_p90_ms":N]).
# The latencies are omitted at 100% loss, where there are none. Shared by wifi.jsonl and status.json so
# the two files can't drift apart on field names.
link_json(){
  printf ',"link_loss_pct":%s' "$LAST_LINK_LOSS"
  [ "$LAST_LINK_MED" != "-" ] && printf ',"link_med_ms":%s,"link_p90_ms":%s' "$LAST_LINK_MED" "$LAST_LINK_P90"
  return 0
}

# Periodic Wi-Fi sampler. This is the ONLY place the radio and the link are read: it caches both for
# write_status to emit, and appends a compact line to wifi.jsonl — a dense time series so an
# outage/wedge can be correlated against the link AFTER the fact (a 20-minute heartbeat was far too
# coarse to line up against a wedge). The two reads are independent: a line is written if EITHER
# succeeded, so a broken termux-api no longer silences the ping series. Capped like daily_health so a
# file re-uploaded over that same weak link can't grow without bound.
sample_wifi(){
  local r l now n fields=""
  now=$(date +%s)
  if r=$(read_rssi); then
    LAST_RSSI="${r% *}"; LAST_WIFI_FREQ="${r#* }"; LAST_RSSI_TS="$now"
    fields=",\"rssi\":${LAST_RSSI},\"freq_mhz\":${LAST_WIFI_FREQ}"
  fi
  if l=$(read_link); then
    read -r LAST_LINK_LOSS LAST_LINK_MED LAST_LINK_P90 <<< "$l"
    LAST_LINK_TS="$now"
    fields="${fields}$(link_json)"
  fi
  [ -n "$fields" ] || return 0
  printf '{"ts":%d,"cam":"%s"%s}\n' "$now" "$CAM_LABEL" "$fields" >> "$WIFI_LOG" 2>/dev/null || return 0
  # Trim to the newest WIFI_MAX_LINES only once we're a margin past it, so we're not rewriting the
  # whole file on every sample.
  n=$(wc -l < "$WIFI_LOG" 2>/dev/null || echo 0)
  if [ "${n:-0}" -gt $((WIFI_MAX_LINES + 200)) ]; then
    tail -n "$WIFI_MAX_LINES" "$WIFI_LOG" > "$WIFI_LOG.tmp" 2>/dev/null && mv -f "$WIFI_LOG.tmp" "$WIFI_LOG" 2>/dev/null
  fi
  [ -n "$LAST_LINK_LOSS" ] && classify_net
}

# Is the link trending bad BEFORE anything actually drops? Every 2026-11 congestion episode this
# month was found the same way: reading wifi.jsonl by hand, after the fact, because nothing surfaced
# the trend while it was happening — only an actual outage (recording down, or a wedge) ever alerted
# anyone. This looks at the last few samples sample_wifi already wrote and classifies DEGRADED when
# several in a row are bad, well before 75s-no-segment or the 240s wedge timer would even start.
#
# Level-triggered off wifi.jsonl itself (already persisted), not an in-RAM counter: the same lesson as
# WEDGE_STATE (2026-08-26) — a watchdog restart must not reset how many bad samples have been seen.
# Separate enter/clear sample counts (3 bad to flag it, 2 clean to clear) so it doesn't chatter right
# at the threshold. 100% loss omits link_p90_ms entirely (link_json) and always counts as bad.
classify_net(){
  local now tail_n lines total idx from_end loss p90 bad state since lasted
  local bad_in_degraded_window=0 clean_in_recover_window=0
  now=$(date +%s)
  tail_n=$NET_DEGRADED_SAMPLES; [ "$NET_RECOVERED_SAMPLES" -gt "$tail_n" ] && tail_n=$NET_RECOVERED_SAMPLES
  lines=$(grep '"link_loss_pct"' "$WIFI_LOG" 2>/dev/null | tail -n "$tail_n")
  [ -n "$lines" ] || return 0
  total=$(printf '%s\n' "$lines" | wc -l)
  idx=0
  while IFS= read -r line; do
    idx=$((idx + 1))
    loss=$(printf '%s' "$line" | grep -o '"link_loss_pct":[0-9]*' | grep -o '[0-9]*$')
    p90=$(printf '%s' "$line" | grep -o '"link_p90_ms":[0-9]*' | grep -o '[0-9]*$')
    if [ "${loss:-0}" -ge "$NET_DEGRADED_LOSS_PCT" ] || [ -z "$p90" ] || [ "${p90:-0}" -ge "$NET_DEGRADED_P90_MS" ]; then
      bad=1
    else
      bad=0
    fi
    from_end=$((total - idx + 1))
    [ "$from_end" -le "$NET_DEGRADED_SAMPLES" ] && [ "$bad" = 1 ] && bad_in_degraded_window=$((bad_in_degraded_window + 1))
    [ "$from_end" -le "$NET_RECOVERED_SAMPLES" ] && [ "$bad" = 0 ] && clean_in_recover_window=$((clean_in_recover_window + 1))
  done <<EOF
$lines
EOF
  read -r state since < "$NET_STATE" 2>/dev/null
  if [ "$total" -ge "$NET_DEGRADED_SAMPLES" ] && [ "$bad_in_degraded_window" = "$NET_DEGRADED_SAMPLES" ]; then
    if [ "${state:-0}" != 1 ]; then
      printf '1 %s\n' "$now" > "$NET_STATE" 2>/dev/null || true
      log "📶 network DEGRADED (last ${NET_DEGRADED_SAMPLES} Wi-Fi samples: loss>=${NET_DEGRADED_LOSS_PCT}% or p90>=${NET_DEGRADED_P90_MS}ms)"
      log_event network degraded "${NET_DEGRADED_SAMPLES} samples at/over loss${NET_DEGRADED_LOSS_PCT}%/p90${NET_DEGRADED_P90_MS}ms"
      snapshot_lan network_degraded
    fi
  elif [ "$total" -ge "$NET_RECOVERED_SAMPLES" ] && [ "$clean_in_recover_window" = "$NET_RECOVERED_SAMPLES" ]; then
    if [ "${state:-0}" = 1 ]; then
      lasted=$((now - ${since:-now}))
      printf '0 0\n' > "$NET_STATE" 2>/dev/null || true
      log "📶 network recovered (clean for ${NET_RECOVERED_SAMPLES} samples)"
      log_event network recovered "lasted ${lasted}s"
    fi
  fi
}

# The battery series the app graphs. Until 2026-10-21 the only battery the NVR published was the
# snapshot in status.json, overwritten every heartbeat, so the app's history held only the readings it
# happened to fetch -- and Android defers a background app's polls to every ~1-2 h. Every reading in
# between was lost and the graph drew straight lines across the holes. This file keeps every
# heartbeat reading; the app merges it into its own (longer-lived) history. Same "ts" as the
# status.json "updated" of that write, so the app's dedup recognises points it already has.
log_battery(){ # $1=epoch  $2=pct  $3=charging(true/false)  $4=eta_minutes (optional)
  local e="" n
  [ -n "${4:-}" ] && e=",\"eta_minutes\":$4"
  printf '{"ts":%d,"cam":"%s","battery":%d,"charging":%s%s}\n' "$1" "$CAM_LABEL" "$2" "$3" "$e" \
    >> "$BATTERY_LOG" 2>/dev/null || return 0
  n=$(wc -l < "$BATTERY_LOG" 2>/dev/null || echo 0)
  if [ "${n:-0}" -gt $((BATTERY_LOG_MAX_LINES + 100)) ]; then
    tail -n "$BATTERY_LOG_MAX_LINES" "$BATTERY_LOG" > "$BATTERY_LOG.tmp" 2>/dev/null && mv -f "$BATTERY_LOG.tmp" "$BATTERY_LOG" 2>/dev/null
  fi
  return 0
}

write_status(){ # $1=recording_ok(1/0)  $2=heartbeat(1/0, default 0)
  local rec now bat pct chg eta extra="" hb="${2:-0}"
  [ "$1" = 1 ] && rec=true || rec=false
  now=$(date +%s)
  if bat=$(read_battery); then
    pct=${bat% *}; chg=${bat#* }
    extra=",\"battery\":${pct},\"charging\":${chg}"
    # Only sample into BATTERY_HIST on the heartbeat (~every HEARTBEAT_SECS), not on every
    # ok<->down transition: those can fire seconds apart during a flapping camera reconnect, and
    # a single stray CHARGING reading in the middle of a flap would otherwise wipe hours of
    # discharge history (write_status runs on transitions too, for the recording_ok signal).
    [ "$hb" = 1 ] && update_battery_history "$pct" "$chg"
    if eta=$(compute_battery_eta "$pct"); then
      extra="${extra},\"discharge_pct_per_h\":${eta% *},\"eta_minutes\":${eta#* }"
    fi
    # Sampled on the heartbeat only, for the same reason as BATTERY_HIST above: a cadence, not a burst.
    if [ "$hb" = 1 ]; then
      if [ -n "$eta" ]; then log_battery "$now" "$pct" "$chg" "${eta#* }"; else log_battery "$now" "$pct" "$chg"; fi
    fi
    BATTERY_UNKNOWN=0
    # Track how long the phone has been at 100 % while charging so the app can signal "safe to
    # unplug". FULL_SINCE is a process-global and resets to 0 on NVR restart, which is fine: one
    # more HEARTBEAT_SECS cycle of delay before the alert fires is harmless.
    if [ "$pct" = 100 ] && [ "$chg" = true ]; then
      [ "$FULL_SINCE" -eq 0 ] && FULL_SINCE=$now
      [ "$((now - FULL_SINCE))" -ge 1200 ] && extra="${extra},\"can_unplug\":true"
    else
      FULL_SINCE=0
    fi
  else
    # The battery sensor CAN fail silently: Android may restrict/sleep the Termux:API app, the
    # termux-api package may be missing, or the helper may hang past its timeout. Emitting nothing
    # here is indistinguishable from a healthy NVR that simply has no battery field, so a dead
    # sensor hides the very signal it exists to provide. Publish an explicit unknown instead, so
    # the app can say "battery unreadable" rather than show a confident blank.
    # (Seen live 2026-08-02: termux-api hung after a reboot and the app silently lost the gauge.)
    extra="${extra},\"battery_unknown\":true"
    [ "${BATTERY_UNKNOWN:-0}" = 1 ] || log "🔋 battery unreadable (termux-api not responding) — reporting battery_unknown"
    BATTERY_UNKNOWN=1
    FULL_SINCE=0
  fi
  # Recording-quality signal (from the segmenter via REC_STATE): rec_mode = "2K" | "SUB",
  # rec_2k_drops_1h = how many times the 2K flapped in the last hour. Lets the app flag "recording in
  # 360p" or "2K unstable" instead of it going unnoticed now that fallback is automatic.
  # Only a REAL captured quality is published. INIT ("nothing captured yet") and NONE ("that run
  # captured nothing") are not qualities, and emitting them shipped two lies at once: rec_mode:"INIT",
  # a value no app build understands, and rec_2k_drops_1h carrying INIT's second field -- an epoch --
  # which the app renders as the 2K-stability number. Absent is the honest answer; recording_ok
  # already says whether anything is being recorded at all.
  if [ -r "$REC_STATE" ]; then
    local rmode rdrops
    read -r rmode rdrops < "$REC_STATE" 2>/dev/null
    case "${rmode:-}" in
      2K|SUB) extra="${extra},\"rec_mode\":\"${rmode}\",\"rec_2k_drops_1h\":${rdrops:-0}" ;;
    esac
  fi
  # Detector health (from the detector via DET_STATE) — INDEPENDENT of recording_ok. "Recording" only
  # means fresh segments are landing in the ring; a clip is only ever built when the detector opens a
  # motion window. With the detector dead we record 24/7 and produce nothing, which is indistinguishable
  # from "a quiet day" unless we say so explicitly. detector_down_since lets the app show how long
  # detection has been dead and alert on it in its own right.
  if [ -r "$DET_STATE" ]; then
    local dstate dsince
    read -r dstate dsince < "$DET_STATE" 2>/dev/null
    if [ "${dstate:-}" = "DOWN" ]; then
      extra="${extra},\"detector_ok\":false,\"detector_down_since\":${dsince:-0}"
    elif [ "${dstate:-}" = "INIT" ]; then
      # Starting up: no frames seen yet. Kept truthy so older app builds keep working, but flagged so
      # anything that cares can tell "confirmed healthy" from "has not looked yet".
      extra="${extra},\"detector_ok\":true,\"detector_init\":true"
    else
      extra="${extra},\"detector_ok\":true"
    fi
  fi
  # Camera classified WEDGED (pings but RTSP refuses both channels): a distinct, actionable state that
  # no amount of reconnecting fixes — it needs a power-cycle. Surfaced so the app can say exactly that
  # instead of a generic "no signal" the user has learned to scroll past.
  if [ -r "$WEDGE_STATE" ]; then
    local wf wsince
    read -r wf wsince < "$WEDGE_STATE" 2>/dev/null
    [ "${wf:-0}" = 1 ] && extra="${extra},\"camera_wedged\":true,\"wedged_since\":${wsince:-0}"
    # 2 = another device answers at CAM_HOST: the camera moved (DHCP) and the watchdog is looking for it.
    [ "${wf:-0}" = 2 ] && extra="${extra},\"camera_moved\":true,\"moved_since\":${wsince:-0}"
  fi
  # Sustained Wi-Fi trend (several bad samples in a row, see classify_net) — an EARLY signal distinct
  # from an actual outage: this can be true while recording_ok stays true. "Watch this", not "broke".
  if [ -r "$NET_STATE" ]; then
    local nf nsince
    read -r nf nsince < "$NET_STATE" 2>/dev/null
    [ "${nf:-0}" = 1 ] && extra="${extra},\"net_degraded\":true,\"net_degraded_since\":${nsince:-0}"
  fi
  # Wi-Fi signal from the cached periodic sample (sample_wifi does the single radio read, every
  # WIFI_SAMPLE_SECS). Emitted on EVERY status write — including the ok<->down transition — so the
  # snapshot at the exact moment recording drops carries the RF state, while wifi.jsonl holds the
  # surrounding trend. No termux-api call here, so it can't add hang risk to the health path. Guarded
  # by freshness so a stalled sampler can't publish a stale number as if it were current.
  if [ -n "$LAST_RSSI" ] && [ "$((now - LAST_RSSI_TS))" -le "$((WIFI_SAMPLE_SECS * 3))" ]; then
    extra="${extra},\"rssi\":${LAST_RSSI},\"wifi_freq_mhz\":${LAST_WIFI_FREQ}"
  fi
  if [ -n "$LAST_LINK_LOSS" ] && [ "$((now - LAST_LINK_TS))" -le "$((WIFI_SAMPLE_SECS * 3))" ]; then
    extra="${extra}$(link_json)"
  fi
  # Free space on the recording filesystem, so the app can warn BEFORE a full disk kills recording.
  local dfmb; dfmb=$(disk_free_mb); [ -n "$dfmb" ] && extra="${extra},\"disk_free_mb\":${dfmb}"
  # The address this process records from. The app's live view connects to the camera directly, so
  # when the watchdog relocates a camera (new IP after a DHCP reshuffle) the app follows it from here
  # instead of keeping an IP typed in by hand (2026-09-29: live view dead at .23, camera at .19).
  case "$CAM_HOST" in *[!0-9.]*|'') : ;; *) extra="${extra},\"cam_host\":\"${CAM_HOST}\"" ;; esac
  # While recording is DOWN, surface WHEN it went down so the app can show the outage length live.
  [ "$1" = 0 ] && [ "${ACC_rec_SINCE:-0}" -gt 0 ] && extra="${extra},\"down_since\":${ACC_rec_SINCE}"
  printf '{"camera":"%s","ok":%s,"recording_ok":%s,"updated":%d%s}\n' \
    "$CAM_LABEL" "$rec" "$rec" "$now" "$extra" \
    > "$HEALTH_FILE.tmp" 2>/dev/null && mv -f "$HEALTH_FILE.tmp" "$HEALTH_FILE" 2>/dev/null
}

# Hand a finalized clip to cloud-sync's upload queue (cloud-sync.sh drain_queue). One marker per clip,
# created atomically (tmp + rename) so the consumer never reads a half-written one. The name leads with
# the finalize time in ns, so sorting ALL cameras' markers by name IS finalize order: first finished,
# first uploaded, whichever camera it came from. Best-effort: the directory scans in cloud-sync remain
# the backstop for a clip whose marker never got written.
enqueue_upload(){ # $1 = final mp4 path
  mkdir -p "$UPLOAD_QUEUE" 2>/dev/null || return 0
  local m; m="$(date +%s%N).${CLIP_TAG}.$(basename "$1" .mp4)"
  printf '%s\n' "$1" > "$UPLOAD_QUEUE/.tmp.$m" 2>/dev/null \
    && mv -f "$UPLOAD_QUEUE/.tmp.$m" "$UPLOAD_QUEUE/$m" 2>/dev/null
  return 0
}

clip_base(){ # $1=YYYYMMDD_HHMMSS -> clip base name (no extension)
  printf 'mt_%s_%s' "$1" "$CLIP_TAG"
}

seg_epoch(){ # seg_YYYYMMDD_HHMMSS -> epoch
  local ts=${1#seg_}
  date -d "${ts:0:4}-${ts:4:2}-${ts:6:2} ${ts:9:2}:${ts:11:2}:${ts:13:2}" +%s 2>/dev/null
}

# Writes the metrics row with values ALREADY computed by the profiler (no re-decoding).
write_metrics_row(){ # $1=final file  $2=yavg_max  $3=yavg_mean  $4=motion_frames
  local f="$1" mx="$2" mean="$3" n="$4" dur sz base dt
  dur=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$f" 2>/dev/null)
  sz=$(( $(stat -c %s "$f" 2>/dev/null) / 1024 ))
  [ -f "$METRICS" ] || echo "clip,datetime,dur_s,size_kb,yavg_max,yavg_mean,motion_frames" > "$METRICS"
  base=$(basename "$f" .mp4); dt=${base#mt_}
  echo "$base,${dt:0:15},${dur:-0},$sz,$mx,$mean,$n" >> "$METRICS"    # datetime = YYYYMMDD_HHMMSS only, never the camera tag
  am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$f" >/dev/null 2>&1
  log "📊 $(basename "$f") dur=${dur}s yavg_max=$mx motion_frames=$n -> gallery"
}

# Picks a crop (w:h:x:y) that actually FITS a frame of width $1: the 2K METRIC_CROP when it fits,
# else the 360p DET_CROP (used while recording the sub-stream), else none. An out-of-range crop makes
# ffmpeg's decode fail and the metric come back 0 — which is what showed every sub-stream clip at the
# lowest intensity. Checking (x + w) <= width picks the right one automatically.
crop_for_width(){ # $1=frame width
  local w="${1:-0}"
  if [ -n "$METRIC_CROP" ] && awk -F: -v W="$w" '{exit !(($3+$1)<=W)}' <<<"$METRIC_CROP"; then
    echo "$METRIC_CROP"
  elif [ -n "$DET_CROP" ] && awk -F: -v W="$w" '{exit !(($3+$1)<=W)}' <<<"$DET_CROP"; then
    echo "$DET_CROP"
  else
    echo ""
  fi
}

# Profiles the REAL motion over the window [offset, offset+dur] of the concat (the recorded video).
# A single decode that serves to (a) find the last motion and (b) compute the metrics.
# Prints "m0 m1 cut mx mean n" (times relative to offset, in s) or "NOMOTION".
#
# ⚠️ The `-ss` below sits AFTER `-i`, which makes it an OUTPUT seek: ffmpeg still decodes from the
# start of the concat and feeds EVERY frame through the filtergraph, discarding them only at the
# muxer. So `metadata=print` reports pts_time measured from the start of the CONCAT, not from the
# start of the window — verified on the phone 2026-08-16: `-ss 10 -t 12` printed pts_time 0.167 →
# 22.0, not 0 → 12. Two consequences, both of which used to be wrong here:
#   (a) motion happening in [0, offset) — footage BEFORE this clip's window — was scored as if it
#       belonged to the clip, and
#   (b) `cut` came out on the concat's timeline while render_clip feeds it to `-t` as a DURATION,
#       so the tail-trim overshot by exactly `offset` seconds and, more often than not, saturated
#       at the full window — i.e. TAIL_PAD silently did nothing on any clip with pre-roll.
# Rebasing onto the window here fixes both at once and keeps the printed values relative, exactly as
# this function's contract already claimed.
profile_motion(){ # $1=concat_list  $2=offset  $3=dur  $4=crop(w:h:x:y or empty)
  local list="$1" offset="$2" dur="$3" crop="$4"
  ffmpeg -nostdin -loglevel info -f concat -safe 0 -i "$list" -ss "$offset" -t "$dur" -an \
      -vf "fps=$DET_FPS,${crop:+crop=$crop,}tblend=all_mode=difference,format=gray,lut=y=if(gt(val\,$DIFF_TH)\,255\,0),signalstats,metadata=print" \
      -f null - 2>&1 | awk -v th="$YAVG_TH" -v tp="$TAIL_PAD" -v off="$offset" '
        /pts_time:/         { ln=$0; sub(/.*pts_time:/,"",ln); sub(/[^0-9.].*/,"",ln); t=ln+0 }
        /signalstats.YAVG=/ { v=$0; sub(/.*YAVG=/,"",v); sub(/ .*/,"",v); v=v+0;
                              if(t < off) next;            # frame precedes the window (see note above)
                              rt=t-off;                    # rebase onto the window start
                              nf++; T[nf]=rt; Y[nf]=v; if(v>th){ if(g==0){m0=rt; g=1} m1=rt } }
        END{ if(g==0){ print "NOMOTION"; exit }
             cut=m1+tp; mx=0; s=0; c=0; cnt=0;
             for(i=1;i<=nf;i++){ if(T[i]<=cut){ c++; s+=Y[i]; if(Y[i]>mx)mx=Y[i]; if(Y[i]>th)cnt++ } }
             printf "%.3f %.3f %.3f %.3f %.3f %d", m0, m1, cut, mx, (c?s/c:0), cnt }'
}

# Camera-level recovery decision + action. Called by the segmenter when the camera has refused to
# produce a single segment for WEDGE_AFTER_SECS. Ping first to SPLIT the two failure classes the app
# should treat differently: "wedged" (host still pings — RTSP subsystem hung, a reboot fixes it) vs
# "unreachable" (no ping — power loss / off the network / moved, nothing local can fix). Only the
# former is a reboot candidate. The actual reboot command is the ONE thing still missing: this camera
# (AJCloud/Wansview) exposes no HTTP/ONVIF reboot (all 404) — reboot goes over the proprietary P2P
# channel the FAMVIVA app uses. Capture that once (PCAPdroid) and drop the command in below; until
# then this raises a distinct, actionable alert so the outage is noticed in minutes, not hours.
# Is the camera answering at all? Tries up to $1 pings and succeeds on the FIRST reply, so a healthy
# camera costs one packet and only a genuinely silent one pays the full budget.
cam_pings(){ # $1 = attempts
  local i=0
  while [ "$i" -lt "${1:-3}" ]; do
    ping -c1 -W2 "$CAM_HOST" >/dev/null 2>&1 && return 0
    i=$((i+1))
  done
  return 1
}

# Has the RUNNING capture stopped producing? $1 = run start (epoch), $2 = now. A session can hold the
# socket open while the camera sends no usable video: on 2026-09-25 a 2K run wrote one segment at
# 22:30 and then sat silent for 17 min with ffmpeg alive, so nothing was recorded, and nothing
# noticed -- the run loop only asked "is ffmpeg alive?", the RTSP timeout never fired, and the
# watchdog only watches the detector (which was healthy). The ring pruner even deleted the stuck
# segment, so "no segment at all" must count as stalled too. Grace for the first SEG_STALL_SECS
# covers the connect/handshake, and a segment left over from an earlier run is simply too old.
seg_stalled(){
  local t0="$1" now="$2" newest m=0
  [ "$((now - t0))" -ge "$SEG_STALL_SECS" ] || return 1
  newest=$(ls -t "$RING_DIR"/seg_*.mp4 2>/dev/null | head -1)
  [ -n "$newest" ] && m=$(stat -c %Y "$newest" 2>/dev/null || echo 0)
  [ "$((now - m))" -ge "$SEG_STALL_SECS" ]
}

# When did the camera actually stop producing? The wedge clock used to start when the first FAILED run
# ended -- after a stall-kill (SEG_STALL_SECS) or an RTSP timeout -- so it ran 45-75 s behind reality
# and every wedge waited that much longer for its power-cycle. The newest segment in the ring is the
# last thing the camera delivered; anchor on it. Anything older than WEDGE_AFTER_SECS (a ring pruned
# during a long outage, clock oddities) falls back to `now`, the old behaviour.
fail_anchor(){ # $1 = now ; prints the epoch the produced=0 spell should count from
  local now="$1" newest m=0
  newest=$(ls -t "$RING_DIR"/seg_*.mp4 2>/dev/null | head -1)
  [ -n "$newest" ] && m=$(stat -c %Y "$newest" 2>/dev/null || echo 0)
  if [ "$m" -gt 0 ] && [ "$m" -le "$now" ] && [ "$((now - m))" -lt "$WEDGE_AFTER_SECS" ]; then echo "$m"; else echo "$now"; fi
}

# Time spent out of reach is not evidence of a wedge. On 2026-12-24 the PHONE lost its Wi-Fi for 4 min;
# 12 s after it came back the clock read "253 s without a segment", the camera answered ping, and a
# perfectly healthy camera had its power cut (one of the day's 6, plus a minute of extra downtime). So
# the camera must have been REACHABLE and silent for WEDGE_AFTER_SECS, not merely silent. The mark
# lives on disk because the watchdog restarts this session on exactly those occasions.
note_reach(){ # $1 = now ; called after every run that produced nothing
  cam_pings 5 || printf '%s\n' "$1" > "$NOPING_STATE" 2>/dev/null || true
}
wedge_due(){ # $1 = now  $2 = failing since ; 0 = time to call reboot_camera
  local noping=0
  [ "$(($1 - $2))" -ge "$WEDGE_AFTER_SECS" ] || return 1
  read -r noping 2>/dev/null < "$NOPING_STATE" || true
  case "$noping" in ''|*[!0-9]*) noping=0;; esac
  [ "$noping" = "$1" ] && return 0                         # unreachable right now: reboot_camera reports it as such
  [ "$(($1 - noping))" -ge "$WEDGE_AFTER_SECS" ]
}

# Who answers at CAM_HOST? camera-locate.py's verdict (ok|denied|closed|silent|unreachable); empty when
# the helper is missing or fails, which keeps the old behaviour (ping alone decides).
cam_identity(){
  [ -r "$LOCATE_PY" ] || return 0
  timeout 20 python3 "$LOCATE_PY" probe "$RTSP_DETECT" 2>/dev/null
  return 0
}

reboot_camera(){ # $1 = seconds we've been failing continuously
  local downfor="$1"
  local since; since=$(( $(date +%s) - downfor ))
  # Decide on SEVERAL pings, not one. This split drives the whole recovery story -- "wedged" means
  # "power-cycle me", "unreachable" means "nothing local can help" -- and a single -c1 dropped packet
  # on a -71 dBm link silently flips the verdict to the non-actionable one. Seen 2026-08-26: the
  # camera answered 12/12 pings from a shell while this function had just called it unreachable.
  if ! cam_pings 5; then
    log "🔌 camera $CAM_HOST unreachable (${downfor}s, no reply to 5 pings) — power/network, not a wedge"
    log_event recording unreachable "no ping ${downfor}s"
    return 0
  fi
  # "It pings" is not "it is OUR camera". The router hands out addresses with no reservations, so after
  # a reshuffle another device can hold this IP (2026-09-29: Camara2 moved .23 -> .19). A wedged camera
  # accepts TCP and then says nothing; a different device refuses our creds (401) or has no RTSP port.
  # Only the former is ours to power-cycle -- cutting the plug for someone else's IP reboots a healthy
  # camera. The watchdog finds the moved camera by its creds (relocate_camera) and restarts us there.
  local who; who=$(cam_identity)
  case "$who" in
    denied|closed)
      log "📍 camera not at $CAM_HOST: that IP answers RTSP '$who' (another device) — it moved, not a wedge; no power-cycle"
      local prevm; read -r prevm _ 2>/dev/null < "$WEDGE_STATE" || prevm=0
      [ "${prevm:-0}" = 2 ] || log_event recording moved "$CAM_HOST answers $who, camera not there"
      printf '2 %s\n' "$since" > "$WEDGE_STATE" 2>/dev/null || true   # 2 = moved (not published as wedged)
      return 0 ;;
  esac
  log "🩺 camera $CAM_HOST WEDGED (${downfor}s: pings but RTSP refuses both channels) — REBOOT REQUIRED"
  # Once per TRANSITION into wedged, not once per retry: the classifier is re-evaluated on a slow
  # cadence for as long as the camera stays stuck, and events.jsonl is a small, trimmed budget that a
  # repeating alert would burn (2026-08-26: 1475 lines in 4.5h left only ~4h of history).
  local prev; read -r prev _ 2>/dev/null < "$WEDGE_STATE" || prev=0
  [ "${prev:-0}" = 1 ] || { log_event recording wedged "rtsp dead ${downfor}s, host up"; snapshot_lan wedged; }
  # Publish it for the keeper -> status.json -> app. Before this, the classifier's verdict lived ONLY
  # in the local log: on 2026-08-12 it printed "REBOOT REQUIRED" 68 times over ~11h and nothing that
  # could reach the user ever learned about it.
  printf '1 %s\n' "$since" > "$WEDGE_STATE" 2>/dev/null || true
  power_cycle_camera "$downfor"
  return 0
}

# Seconds to leave between power-cycles once $1 have been made today: REBOOT_EVERY_SECS for the first
# REBOOT_FAST_PER_DAY, then 3x, 6x... up to REBOOT_SLOW_MAX_SECS.
reboot_gap(){
  local g="$REBOOT_EVERY_SECS" i
  if [ "$1" -ge "$REBOOT_FAST_PER_DAY" ]; then
    g=$((g * 3)); i="$REBOOT_FAST_PER_DAY"
    while [ "$i" -lt "$1" ] && [ "$g" -lt "$REBOOT_SLOW_MAX_SECS" ]; do g=$((g * 2)); i=$((i + 1)); done
    [ "$g" -gt "$REBOOT_SLOW_MAX_SECS" ] && g="$REBOOT_SLOW_MAX_SECS"
  fi
  echo "$g"
}

# Cut and restore the camera's power via CAM_POWER_CMD, no more often than reboot_gap allows -- count
# and time are read from disk, so no restart can reset them. Returns 0 only
# when the command was actually run and succeeded. (The P2P reboot the vendor app uses was captured
# 2026-07-28 but can't be replayed: per-session tokens + unknown cipher; see docs/INCIDENTS.md.)
power_cycle_camera(){ # $1 = seconds we've been failing continuously
  [ -n "$CAM_POWER_CMD" ] || return 1
  local now day rday=0 rcount=0 rlast=0 rc
  now=$(date +%s); day=$(date +%Y%m%d)
  read -r rday rcount rlast 2>/dev/null < "$REBOOT_STATE" || true
  case "$rcount" in ''|*[!0-9]*) rcount=0;; esac
  case "$rlast" in ''|*[!0-9]*) rlast=0;; esac
  [ "$rday" = "$day" ] || rcount=0
  [ "$((now - rlast))" -ge "$(reboot_gap "$rcount")" ] || return 1
  rcount=$((rcount+1))
  printf '%s %s %s\n' "$day" "$rcount" "$now" > "$REBOOT_STATE" 2>/dev/null || true   # BEFORE running: a crash mid-cycle still counts
  log "🔌 power-cycling camera (#$rcount today, wedged ${1}s)"
  [ "$rcount" = "$REBOOT_FAST_PER_DAY" ] && log_event recording reboot_slowed "$rcount power-cycles today, spacing them out"
  timeout 90 sh -c "$CAM_POWER_CMD" >>"$LOG" 2>&1; rc=$?
  if [ "$rc" = 0 ]; then log_event recording power_cycled "attempt $rcount today after ${1}s wedged"
  else log "!! power-cycle command failed (rc=$rc)"; log_event recording power_cycle_failed "rc=$rc"; fi
  return "$rc"
}

# 1) SEGMENTER (supervised) -------------------------------------------------------
# Records the 2K (RTSP_MAIN) normally. When the 2K link is too degraded to hold, it drops to the much
# lighter sub-stream (RTSP_DETECT, 360p) so we still capture SOMETHING instead of near-nothing, and
# re-probes the 2K every RETRY_2K_SECS — even while the sub-stream is stable (see subcap below) — to
# switch back automatically once the link recovers. "Too degraded" is detected two ways: (a) runs
# that can't even hold HEALTHY_SECS (FALLBACK_AFTER of them in a row), and (b) FLAP_MAX_DROPS 2K
# drops within FLAP_WINDOW_SECS — the "connects, holds ~10s, drops, repeats" flapping that clears
# HEALTHY_SECS every time and would otherwise never trigger (a). Clips recorded during a sub-stream
# spell are low-res but still profiled/trimmed via the 360p DET_CROP (crop_for_width), so their
# motion intensity stays real instead of collapsing to a spurious zero.
segmenter_loop(){
  local sfails=0 t0 ran delay mode="2K" src probe last_2k now subcap flaps="" flapn=0 d1h="" d1hn=0
  local fpid sustained stallkill newest produced firstfail=0 last_reboot=0 segst segsince
  # Inherit the failing-since watermark. When WEDGE_AFTER_SECS was 360 s it was LONGER than the
  # watchdog's restart cadence during an incident (~368 s), so starting this at 0 every time meant the
  # wedge classifier restarted its clock just before it would have fired -- for 10 hours straight on
  # 2026-08-26. It is 240 s now, but the watchdog still restarts sessions for other reasons (relocation,
  # a blind detector), so the timer must keep outliving the process it kills.
  read -r segst segsince firstfail < "$SEG_STATE" 2>/dev/null || true
  firstfail="${firstfail:-0}"
  case "$firstfail" in ''|*[!0-9]*) firstfail=0;; esac
  [ "$firstfail" != 0 ] && log "⏱ segmenter resuming wedge timer: $(( $(date +%s) - firstfail ))s without a segment"
  last_2k=$(date +%s)
  while true; do
    now=$(date +%s)
    probe=0
    # While on the sub-stream, periodically try the 2K again (one probe attempt).
    if [ "$mode" = "SUB" ] && [ "$((now - last_2k))" -ge "$RETRY_2K_SECS" ]; then
      mode="2K"; probe=1; last_2k=$now; log "⤴ segmenter re-probing 2K (${RTSP_MAIN##*/})"
    fi
    [ "$mode" = "2K" ] && src="$RTSP_MAIN" || src="$RTSP_DETECT"
    # On SUB, cap the run to RETRY_2K_SECS so the loop comes back to re-probe the 2K even if the
    # sub-stream never drops. Without this, a *stable* 360p fallback keeps us off the 2K — and off
    # its metrics — indefinitely (which is exactly how a clip stayed 360p for ~19h and every clip
    # came out at "lowest intensity"). No cap on 2K: record it continuously.
    subcap=""; [ "$mode" = "SUB" ] && subcap="-t $RETRY_2K_SECS"
    log "▶ segmenter connecting [$mode] ($(echo "$src"|sed 's#//[^@]*@#//...@#'))"
    t0=$(date +%s)
    ffmpeg -nostdin -loglevel error -rtsp_transport tcp -timeout "$RTSP_TIMEOUT" -i "$src" \
      -c:v copy -c:a aac -f segment -segment_time "$SEG_TIME" -reset_timestamps 1 -strftime 1 \
      $subcap "$RING_DIR/seg_%Y%m%d_%H%M%S.mp4" >>"$LOG" 2>&1 &
    fpid=$!
    # MID-RUN supervision. A stable run never exits, so publishing REC_STATE only after the run
    # ends left it (-> status.json -> app) frozen on the PREVIOUS mode for hours: on 2026-07-16 the
    # app still said "360p" 3h after the 2K had recovered. Once the run SUSTAINS, publish the mode
    # and clear the flap history right away (and log the recovery the moment it is true).
    sustained=0; stallkill=""
    while kill -0 "$fpid" 2>/dev/null; do
      sleep 5
      # A silent session is a dead one: end it so the loop reconnects (and, if the camera is really
      # stuck, the produced=0 spell below starts counting toward the wedge/reboot escalation).
      # SIGTERM first; if ffmpeg is wedged in a blocking read and ignores it, SIGKILL next tick.
      if seg_stalled "$t0" "$(date +%s)"; then
        if [ -z "$stallkill" ]; then
          log "⏱ segmenter stalled: session open but no new segment for >${SEG_STALL_SECS}s [$mode] — ending it"
          kill "$fpid" 2>/dev/null; stallkill=TERM
        else
          kill -9 "$fpid" 2>/dev/null
        fi
        continue
      fi
      # "Sustained" must mean PRODUCING, not merely still-connected. A session that holds the socket
      # open while the camera sends nothing outlives any duration threshold, and this branch both
      # publishes the recording mode and clears the wedge verdict -- so scoring it on elapsed time
      # alone lets a wedged camera keep declaring itself healthy. Same trap as the 2026-08-12
      # detector bug (health measured by duration, so every failure counted as healthy).
      if [ "$sustained" = 0 ] && [ "$(( $(date +%s) - t0 ))" -ge "$SUSTAINED_2K_SECS" ] \
         && [ -n "$(find "$RING_DIR" -name 'seg_*.mp4' -newermt "@$t0" -print -quit 2>/dev/null)" ]; then
        sustained=1; flaps=""; flapn=0
        d1h=$(printf '%s' "$d1h" | awk -v n="$(date +%s)" 'NF && (n-$1)<=3600'); d1hn=$(printf '%s' "$d1h" | grep -c .)
        printf '%s %s\n' "$mode" "$d1hn" > "$REC_STATE" 2>/dev/null || true
        # Clear the wedge verdict here too, for the SAME reason the mode is published here: the
        # post-run clear only runs when a run ENDS, and a healthy run never does — so a camera that
        # came back stayed flagged "wedged, power-cycle me" in the app for as long as it stayed
        # healthy. (Seen live 2026-08-12 right after the power-cycle fixed the camera.)
        # Publish capture health MID-RUN for the same reason the mode is published here: a healthy 2K
        # run never ends, so a post-run-only write would leave .seg_state stuck on the DOWN this
        # incident began with, and the segmenter lane would then report a dead capture forever after
        # it recovered. (Exactly the shape of the 2026-07-16 bug where the app said 360p for 3h.)
        firstfail=0; printf '0 0\n' > "$WEDGE_STATE" 2>/dev/null || true
        printf 'UP %s 0\n' "$(date +%s)" > "$SEG_STATE" 2>/dev/null || true
        [ "$probe" = 1 ] && log "✅ 2K recovered; recording in 2K again"   # a sustained probe -> stay on 2K
      fi
    done
    wait "$fpid" 2>/dev/null
    ran=$(( $(date +%s) - t0 )); now=$(date +%s)
    # HEALTH = the run actually WROTE a segment, not merely "lasted a while". A run that hangs at
    # open for the RTSP timeout (~10s) produces nothing yet outlives HEALTHY_SECS — that kept
    # resetting sfails, so the backoff below NEVER engaged and we hammered a struggling camera
    # every 5s for hours (the July storm logs all read "failure 0").
    produced=0
    newest=$(ls -t "$RING_DIR"/seg_*.mp4 2>/dev/null | head -1)
    [ -n "$newest" ] && [ "$(stat -c %Y "$newest" 2>/dev/null || echo 0)" -ge "$t0" ] && produced=1
    if [ "$ran" -lt "$HEALTHY_SECS" ] || [ "$produced" = 0 ]; then sfails=$((sfails+1)); else sfails=0; fi
    # Camera-wedged escalation: track how long we've gone WITHOUT producing a segment. A single good
    # run clears it; a sustained produced=0 spell (both channels refusing) past WEDGE_AFTER_SECS means
    # the camera itself is stuck, not the link — escalate to reboot_camera (rate-limited).
    if [ "$produced" = 1 ]; then
      firstfail=0
      printf '0 0\n' > "$WEDGE_STATE" 2>/dev/null || true    # a segment landed => not wedged (any more)
      printf 'UP %s 0\n' "$now" > "$SEG_STATE" 2>/dev/null || true
    else
      [ "$firstfail" = 0 ] && firstfail=$(fail_anchor "$now")
      printf 'DOWN %s %s\n' "$firstfail" "$firstfail" > "$SEG_STATE" 2>/dev/null || true
      note_reach "$now"
      if wedge_due "$now" "$firstfail" && [ "$((now - last_reboot))" -ge "$REBOOT_EVERY_SECS" ]; then
        reboot_camera "$((now - firstfail))"; last_reboot="$now"
      fi
    fi
    if [ "$ran" -ge "$SUSTAINED_2K_SECS" ]; then
      # Sustained run: flap history already cleared (and REC_STATE published) mid-run. (A stable 2K
      # holds minutes; a SUB run hits its RETRY_2K_SECS cap >= SUSTAINED_2K_SECS, so it lands here.)
      :
    elif [ "$mode" = "2K" ]; then
      # The 2K run dropped before it was ever sustained -> record a flap and keep only those within
      # the rolling window. Falls back to SUB on: a failed probe, FALLBACK_AFTER short runs, OR
      # FLAP_MAX_DROPS drops in the window (the ~10s-flapping case that sfails alone never catches).
      # Only a run that actually WROTE something and then dropped early is a 2K *quality* flap. A run
      # that never delivered a byte is a connection failure (or a wedged camera) and belongs to sfails
      # / the wedge classifier, not to this counter. Conflating them made rec_2k_drops_1h — the number
      # the app renders as "2K stable / unstable" — describe a camera that was serving nothing at all.
      if [ "$produced" = 1 ]; then
        flaps=$(printf '%s\n%s' "$flaps" "$now" | awk -v n="$now" -v w="$FLAP_WINDOW_SECS" 'NF && (n-$1)<=w')
        flapn=$(printf '%s' "$flaps" | grep -c .)
        d1h=$(printf '%s\n%s' "$d1h" "$now" | awk -v n="$now" 'NF && (n-$1)<=3600')   # 2K flap-drops in the last hour
      fi
      if [ "$probe" = 1 ] || [ "$sfails" -ge "$FALLBACK_AFTER" ] || [ "$flapn" -ge "$FLAP_MAX_DROPS" ]; then
        log "⤵ 2K unstable (${sfails} short-run, ${flapn} drops/${FLAP_WINDOW_SECS}s); recording sub-stream (${RTSP_DETECT##*/}) for now"
        mode="SUB"; last_2k=$(date +%s); sfails=0; flaps=""; flapn=0
      fi
    fi
    # Publish the recording-quality signal for the keeper (-> status.json -> Drive -> app): current
    # mode (2K/SUB) + how many times the 2K flapped in the last hour, so a silent drop to 360p (or a
    # 2K that keeps failing) is visible instead of unnoticed.
    d1h=$(printf '%s' "$d1h" | awk -v n="$now" 'NF && (n-$1)<=3600'); d1hn=$(printf '%s' "$d1h" | grep -c .)
    # Only claim a quality when we actually captured at that quality. Publishing "$mode" after a run
    # that produced NOTHING is what fed the app its phantom "recording in 2K" spans: the keeper reads
    # this file, sees 2K where it previously saw nothing, and emits `recording restored`. A failed run
    # has no quality to report, so it reports NONE and the keeper draws a gap instead of a recovery.
    if [ "$produced" = 1 ]; then
      printf '%s %s\n' "$mode" "$d1hn" > "$REC_STATE" 2>/dev/null || true
    else
      printf 'NONE %s\n' "$d1hn" > "$REC_STATE" 2>/dev/null || true
    fi
    # Staggered backoff so we don't hammer the camera while it's down (gives it room to recover).
    if [ "$sfails" -le 1 ]; then delay=5; else delay=$((sfails*8)); [ "$delay" -gt "$RETRY_MAX" ] && delay="$RETRY_MAX"; fi
    # Wedged camera: the 2K<->SUB fallback resets sfails on every switch, so the backoff kept
    # restarting at 5s and we hammered a camera that answers nothing for 11h straight. Once the
    # classifier has called it wedged, hold a slow steady cadence until a channel answers again.
    if [ "$firstfail" != 0 ] && [ "$((now - firstfail))" -ge "$WEDGE_AFTER_SECS" ]; then delay="$WEDGE_RETRY_SECS"; fi
    log_event segmenter drop "mode $mode" "$ran"
    log "!! segmenter dropped (ran ${ran}s, produced=${produced}, failure $sfails, mode $mode); retry in ${delay}s"; sleep "$delay"
  done
}

# 2b) FALLBACK DETECTOR OVER THE RING ---------------------------------------------
# Scans ONE ring segment and prints "m0 m1" — the first and last motion, in seconds relative to the
# segment's own start — or nothing when the segment is quiet or unreadable. Deliberately reuses
# DET_FPS / DET_CROP / DIFF_TH / YAVG_TH / DEBOUNCE, so the fallback has the SAME sensitivity as the
# RTSP detector: the point is to keep detecting, not to detect differently. The scale filter runs
# first so the 360p DET_CROP lines up exactly as it does on the sub-stream.
ring_scan_segment(){ # $1=segment file
  ffmpeg -nostdin -loglevel info -i "$1" -an \
      -vf "fps=$DET_FPS,scale=$RING_DET_SCALE,${DET_CROP:+crop=$DET_CROP,}tblend=all_mode=difference,format=gray,lut=y=if(gt(val\,$DIFF_TH)\,255\,0),signalstats,metadata=print" \
      -f null - 2>&1 | awk -v th="$YAVG_TH" -v deb="$DEBOUNCE" '
        /pts_time:/         { ln=$0; sub(/.*pts_time:/,"",ln); sub(/[^0-9.].*/,"",ln); t=ln+0 }
        /signalstats.YAVG=/ { v=$0; sub(/.*YAVG=/,"",v); sub(/ .*/,"",v); v=v+0
                              # Same debounce as the live detector: a lone hot frame is noise, not motion.
                              if (v > th) { run++; if (run >= deb) { if (g==0) { m0=t; g=1 } m1=t } }
                              else run=0 }
        END{ if (g==1) printf "%.3f %.3f", m0, m1 }'
}

# Turns per-segment detections into motion WINDOWS in $MWIN, merging across segments with the same
# POSTROLL gap rule the RTSP detector uses — otherwise every 12s segment would become its own clip.
# Only runs while $DET_STATE says DOWN; the moment the real detector recovers it closes any open
# event and goes back to sleep, so the two can never both be writing windows.
ring_detector_loop(){
  [ "$RING_DET" = 1 ] || { log "ring-detector disabled (RING_DET=0)"; return 0; }
  local st last_scanned="" newest seg base ss hit m0 m1 abs0 abs1 now
  local in_evt=0 evt_start=0 evt_last=0 active=0 scanned=0
  printf '0 0\n' > "$RING_DET_STATE" 2>/dev/null || true
  while true; do
    sleep "$RING_DET_POLL"
    now=$(date +%s)
    read -r st _ < "$DET_STATE" 2>/dev/null || st=OK
    if [ "${st:-OK}" != "DOWN" ]; then
      if [ "$active" = 1 ]; then
        [ "$in_evt" = 1 ] && { echo "$evt_start $evt_last" >> "$MWIN"; in_evt=0; }
        log "🔎 ring-detector standing down: the RTSP detector is back (scanned $scanned segment(s))"
        log_event ring_detector down "rtsp detector recovered"
        printf '0 0\n' > "$RING_DET_STATE" 2>/dev/null || true
        active=0; scanned=0
      fi
      last_scanned=""            # forget the watermark: on the next outage, start from what's fresh
      continue
    fi
    if [ "$active" = 0 ]; then
      active=1
      printf '1 %s\n' "$now" > "$RING_DET_STATE" 2>/dev/null || true
      log "🔎 ring-detector ENGAGED — detecting from the ring while the RTSP detector is down"
      log_event ring_detector up "rtsp detector down; scanning ring"
    fi
    # Skip the newest segment: ffmpeg is still writing it (no moov yet) — the same trap that produced
    # the 0-second clips. Names are seg_YYYYMMDD_HHMMSS, so lexical order IS chronological order.
    newest=$(ls -1t "$RING_DIR"/seg_*.mp4 2>/dev/null | head -1)
    for seg in $(ls -1 "$RING_DIR"/seg_*.mp4 2>/dev/null); do
      [ "$seg" = "$newest" ] && continue
      base=$(basename "$seg" .mp4)
      [ -n "$last_scanned" ] && [ ! "$base" \> "$last_scanned" ] && continue
      ss=$(seg_epoch "$base"); [ -z "$ss" ] && continue
      last_scanned="$base"; scanned=$((scanned+1))
      hit=$(ring_scan_segment "$seg")
      [ -z "$hit" ] && continue
      read -r m0 m1 <<<"$hit"
      abs0=$(awk "BEGIN{printf \"%d\", $ss + $m0}")
      abs1=$(awk "BEGIN{printf \"%d\", $ss + $m1}")
      if [ "$in_evt" = 1 ] && [ "$((abs0 - evt_last))" -le "$POSTROLL" ]; then
        evt_last="$abs1"                                  # same event continuing across segments
      else
        [ "$in_evt" = 1 ] && echo "$evt_start $evt_last" >> "$MWIN"
        in_evt=1; evt_start="$abs0"; evt_last="$abs1"
        log "►► ring-detector: motion at $(date -d "@$abs0" '+%H:%M:%S' 2>/dev/null)"
      fi
    done
    # Close an event once the footage has gone quiet for POSTROLL. Measured against the last SCANNED
    # segment, not against wall-clock, so a slow scan cannot split one event into two.
    if [ "$in_evt" = 1 ] && [ -n "$last_scanned" ]; then
      local last_end; last_end=$(seg_epoch "$last_scanned")
      if [ -n "$last_end" ] && [ "$((last_end - evt_last))" -gt "$POSTROLL" ]; then
        echo "$evt_start $evt_last" >> "$MWIN"
        log "■■ ring-detector: event closed ($evt_start..$evt_last)"
        in_evt=0
      fi
    fi
  done
}

# 3) KEEPER/PRUNER ----------------------------------------------------------------
# Renders ONE contiguous run of segments (concat $list, already written) into a final clip covering
# [clip_start, clip_end]: profile (one decode) -> tail-trim -> atomic re-encode -> thumb + metrics.
# Split out of build_clip so a camera dropout INSIDE a motion window yields SEPARATE clips instead of
# one clip that time-jumps across the missing footage (see build_clip's gap-split).
render_clip(){ # $1=list  $2=first_start  $3=clip_start  $4=clip_end  $5=segcount
  local list="$1" first_start="$2" clip_start="$3" clip_end="$4" segcount="$5" offset dur ts dst name
  offset=$((clip_start - first_start)); [ "$offset" -lt 0 ] && offset=0
  dur=$((clip_end - clip_start)); [ "$dur" -lt 1 ] && dur=1
  ts=$(date -d "@$clip_start" "+%Y%m%d_%H%M%S" 2>/dev/null)
  # Organized as Camera/Year/Month/Day: the clip (and its thumbnail) go to OUT_DIR/YYYY/MM/DD/.
  local datedir; datedir="$OUT_DIR/$(date -d "@$clip_start" "+%Y/%m/%d" 2>/dev/null)"
  mkdir -p "$datedir"
  name=$(clip_base "$ts"); dst="$datedir/$name.mp4"
  # Profile (one decode) to find the last REAL motion and the tail to trim. Pick the crop from the
  # clip's actual width, so a sub-stream (360p) clip during a 2K-fallback spell still gets a real
  # metric (via DET_CROP) instead of a spurious zero from the out-of-range 2K crop.
  local prof m0 m1 cut mx mean n final_dur firstseg fw mcrop
  firstseg=$(head -1 "$list" | sed "s/^file '//;s/'\$//")
  fw=$(ffprobe -v error -select_streams v:0 -show_entries stream=width -of csv=p=0 "$firstseg" 2>/dev/null)
  mcrop=$(crop_for_width "${fw:-0}")
  prof=$(profile_motion "$list" "$offset" "$dur" "$mcrop")
  if [ "$prof" = "NOMOTION" ] || [ -z "$prof" ]; then
    final_dur="$dur"; mx=0; mean=0; n=0; m1="NA"
    log "… no measurable motion on 2K for $name; keeping full window (${dur}s)"
  else
    read -r m0 m1 cut mx mean n <<<"$prof"
    final_dur=$(awk "BEGIN{d=$cut; if(d>$dur)d=$dur; if(d<1)d=1; printf \"%.3f\", d}")
  fi
  # EXACT trim with re-encode (copy segments can't cut finer than the GOP).
  # Window = [offset, offset+final_dur]: pre-roll intact, dead tail trimmed to the real content.
  # ATOMIC write: ffmpeg writes to a .part and only renames to mt_*.mp4 when finished. That way
  # rclone (cloud-sync) NEVER sees a half-written file -> no partial/corrupt uploads.
  local part="${dst}.part"
  # -f mp4 REQUIRED: the .part destination doesn't let ffmpeg infer the format from the extension.
  if ffmpeg -nostdin -loglevel error -f concat -safe 0 -i "$list" -ss "$offset" -t "$final_dur" \
       -c:v libx264 -preset veryfast -crf 23 -threads 2 -pix_fmt yuv420p -c:a aac -movflags +faststart -f mp4 "$part" 2>>"$LOG"; then
    mv -f "$part" "$dst"
    make_thumb "$dst" "$final_dur"
    enqueue_upload "$dst"                              # after the thumb exists: the queue uploads both
    rm -f "$list"; write_metrics_row "$dst" "$mx" "$mean" "$n"
    log "✂️ $name (offset=${offset}s window=${dur}s -> trimmed=${final_dur}s, motion_end=${m1}s, $segcount seg)"
  else
    rm -f "$list" "$part"; log "!! trim failed for $name"
  fi
}

build_clip(){ # $1=clip_start_epoch  $2=clip_end_epoch  $3=newest_seg(open, to skip)
  local clip_start="$1" clip_end="$2" newest="$3" ss dseg se gap_th cur
  local -a segs=() starts=() ends=()
  # A genuine camera dropout leaves a HOLE between one segment's END and the next segment's START.
  # We compare end->start, NOT start->start: real segments last ~the camera GOP (~12s), not SEG_TIME,
  # so consecutive HEALTHY segments' starts sit ~12-16s apart — the old `2*SEG_TIME+4` (12s) start-to-
  # start test misread that normal spacing as a "dropout" and false-split ~1 in 5 events (a person's
  # pre-roll/post-roll sliced into a separate 1-2s fragment). Contiguous segments abut (hole <1s, just
  # strftime rounding) regardless of how long each one ran, so this is immune to GOP jitter.
  gap_th=$((SEG_TIME + 2))                            # real hole (prev seg END -> next START) > this => dropout, split
  # Select every ring segment that overlaps the window, in chronological order (ls -1 sorts by name).
  for seg in $(ls -1 "$RING_DIR"/seg_*.mp4 2>/dev/null); do
    [ "$seg" = "$newest" ] && continue
    ss=$(seg_epoch "$(basename "$seg" .mp4)"); [ -z "$ss" ] && continue
    dseg=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$seg" 2>/dev/null)
    # An UNREADABLE segment probes as empty — that is the segment ffmpeg was still writing when its
    # run dropped, so it never got a moov atom ("moov atom not found"). We skip $newest, but a drop
    # leaves that truncated file behind and the NEXT run's first segment immediately takes over as
    # newest, so the orphan sailed straight into the concat. `${dseg:-0}` then made it a ZERO-length
    # segment: end == start, which collapses the run's window to nothing and yields the 1-frame,
    # ~1.8 KB "0-second clip" (mt_20260814_183941 and 17 siblings since July). It carries no usable
    # footage either way, so drop it and let the gap-split treat it as the hole it really is.
    if ! awk -v d="${dseg:-0}" 'BEGIN{exit !(d+0 > 0.1)}'; then
      log "… skipping unreadable ring segment $(basename "$seg") (no duration — truncated by a segmenter drop)"
      continue
    fi
    se=$(awk "BEGIN{printf \"%d\", $ss + (${dseg:-0}+0)}")
    if [ "$se" -ge "$clip_start" ] && [ "$ss" -le "$clip_end" ]; then
      segs+=("$seg"); starts+=("$ss"); ends+=("$se")
    fi
  done
  [ "${#segs[@]}" -eq 0 ] && return 1
  # GAP-SPLIT: walk the selected segments and cut a new run whenever the HOLE between the previous
  # segment's END and the next segment's START exceeds gap_th (a real camera dropout leaves footage
  # missing). Each run becomes its own clip via render_clip, with the window clamped to the footage
  # actually present in that run (so no time-jump, and metrics/thumbnail are produced for every clip).
  # No real hole => one run => one clip covering the whole event.
  local i n="${#segs[@]}" list first_start run_end segcount rc=1 run_cstart run_cend hole
  i=0
  while [ "$i" -lt "$n" ]; do
    list="$RING_DIR/.cat_$$_${clip_start}_${starts[$i]}.txt"; : > "$list"   # unique per window ($$+clip_start) AND per run (first-seg start)
    first_start="${starts[$i]}"; run_end="${ends[$i]}"; segcount=0
    while [ "$i" -lt "$n" ]; do
      cur="${starts[$i]}"
      hole=$((cur - run_end))                          # gap between last kept segment's END and this one's START
      if [ "$segcount" -gt 0 ] && [ "$hole" -gt "$gap_th" ]; then
        log "✂️ gap-split: ${hole}s hole (> ${gap_th}s); closing clip, starting a new one"
        break
      fi
      printf "file '%s'\n" "${segs[$i]}" >> "$list"
      run_end="${ends[$i]}"; segcount=$((segcount+1)); i=$((i+1))
    done
    # This run's window = the requested window clamped to the run's own footage span.
    run_cstart="$clip_start"; [ "$first_start" -gt "$run_cstart" ] && run_cstart="$first_start"
    run_cend="$clip_end"; [ "$run_end" -lt "$run_cend" ] && run_cend="$run_end"
    # MIN_CLIP floor. After a gap-split the trailing run can be a sliver — a segment that merely
    # grazes the window's edge, or a run whose footage ends right where the window opens. render_clip
    # used to floor such a window at 1 s and emit it anyway, so a dropout produced a real clip PLUS a
    # 1-2 s stub with nothing in it. A window this short cannot contain a recognisable event: there
    # is no footage to show, only a row in the gallery. MIN_CLIP has been declared (and documented in
    # cam.env.example) since the beginning and was never actually read by anything — this is its
    # first use. Note we drop the FRAGMENT, never the event: the run that holds the footage is a
    # different iteration of this loop and is rendered normally.
    if awk -v a="$run_cstart" -v b="$run_cend" -v m="$MIN_CLIP" 'BEGIN{exit !((b-a) < m)}'; then
      log "… dropping $((run_cend - run_cstart))s fragment at $(date -d "@$run_cstart" '+%H:%M:%S' 2>/dev/null) (< MIN_CLIP=${MIN_CLIP}s; $segcount seg)"
      rm -f "$list"; continue
    fi
    render_clip "$list" "$first_start" "$run_cstart" "$run_cend" "$segcount" && rc=0
  done
  return $rc
}

# JPG thumbnail for the app: a representative frame (~4s, or midpoint for short clips).
# Atomic write (.part + mv) just like the mp4, so rclone never uploads a half-written jpg.
make_thumb(){ # $1=final mp4  $2=duration s
  local mp4="$1" d="$2" jpg="${1%.mp4}.jpg" ss
  ss=$(awk "BEGIN{d=$d+0; printf \"%.1f\", (d>5?4:d/2)}")
  # -f mjpeg: the .part destination doesn't let ffmpeg infer the format from the extension.
  if ffmpeg -nostdin -loglevel error -ss "$ss" -i "$mp4" -frames:v 1 -q:v 4 -f mjpeg "${jpg}.part" 2>>"$LOG"; then
    mv -f "${jpg}.part" "$jpg"
  else
    rm -f "${jpg}.part"; log "!! thumbnail failed for $(basename "$jpg")"
  fi
}

# ---- Long-horizon per-day health rollup (single writer = keeper) ----------------------------------
# The keeper keeps a running per-day accumulator, persisted to $HEALTH_ACC (one space-separated line;
# keeper is its ONLY writer, so no concurrency) so a watchdog restart doesn't lose the morning's tally,
# and rolls it up into $DAILY_HEALTH — one JSON line per cam per LOCAL day — which the app reads for
# 30-day / multi-month horizons WITHOUT depending on events.jsonl retention (that log gets trimmed).
# Every field is guarded; a missing/empty/unparsable accumulator just starts fresh (fail-open).
#
# Format v2 is `key=value` pairs on one line, NOT the old positional list -- four services x five
# counters each is far too many slots to keep in a fixed order safely, and key=value lets a field be
# added without a migration (unknown keys are ignored, absent keys default to 0).
#
# The counters are per service (rec, det, seg, sync) and LEVEL-triggered: every tick adds its real
# elapsed seconds to <svc>_up or <svc>_down. This is the central lesson of the 2026-08-26 incident.
# The old accounting was EDGE-triggered -- an outage was only ever credited at the moment it closed,
# from an in-RAM `DOWN_SINCE` -- and the watchdog restarted this process during every single outage,
# so not one of them ever closed: daily_health reported rec_down_s=0, rec_outages=0 on a day with ~43
# recording outages and 10h of no footage at all. Meanwhile rec_sub_s, the ONE counter that was
# already level-triggered and persisted, came out perfectly correct. That contrast is the design:
# accrue what you observe, tick by tick, and persist the open-outage watermark so a kill -9 costs at
# most ACC_SAVE_SECS of accrued seconds instead of the whole incident -- and costs the outage COUNT
# and WORST nothing at all, since the watermark is written the moment a service transitions and the
# duration is recomputed from it when the outage finally closes.
#
# `<svc>_since` is that watermark (0 = up). It is saved the moment a service transitions, so outage
# COUNT and WORST survive a restart too, not just the seconds.
#
# Unknown (INIT) is a real third state and is deliberately credited to NEITHER up nor down, so
# uptime% = up/(up+down) never counts "we had not looked yet" as either health or failure.
# `wedge` rides the same machinery as the four services, with "down" meaning "the camera is
# classified WEDGED". It is not a service, but it is the condition that costs the most footage and
# the only one whose fix is physical (a power-cycle), so how OFTEN it happens and how LONG it lasts
# is the number that decides whether a smart plug is worth buying. Until now it was not counted
# anywhere at all -- the 2026-08-26 wedge lasted 10h and left no durable trace of having happened.
ACC_SVCS="rec det seg sync wedge"

acc_reset(){ # $1=date(YYYYMMDD, local)  $2=day_start(epoch)
  ACC_DATE="$1"; ACC_DAY_START="$2"
  local p
  for p in $ACC_SVCS; do
    eval "ACC_${p}_UP=0; ACC_${p}_DOWN=0; ACC_${p}_OUT=0; ACC_${p}_WORST=0; ACC_${p}_SINCE=0"
  done
  ACC_SUB_S=0; ACC_DET=0; ACC_SEG=0; ACC_SYNCERR=0
  ACC_EV_TS=$(date +%s); ACC_SYNCERR_TS=0; ACC_LAST_TICK="$2"
}

acc_save(){ # atomic tmp+mv, like the other state files
  local p out
  out="v=2 date=$ACC_DATE day_start=$ACC_DAY_START sub_s=$ACC_SUB_S"
  out="$out det_drops=$ACC_DET seg_drops=$ACC_SEG sync_errors=$ACC_SYNCERR"
  out="$out ev_ts=$ACC_EV_TS syncerr_ts=$ACC_SYNCERR_TS last_tick=$ACC_LAST_TICK"
  for p in $ACC_SVCS; do
    eval "out=\"\$out ${p}_up=\$ACC_${p}_UP ${p}_down=\$ACC_${p}_DOWN ${p}_out=\$ACC_${p}_OUT ${p}_worst=\$ACC_${p}_WORST ${p}_since=\$ACC_${p}_SINCE\""
  done
  printf '%s\n' "$out" > "$HEALTH_ACC.tmp" 2>/dev/null && mv -f "$HEALTH_ACC.tmp" "$HEALTH_ACC" 2>/dev/null || true
}

# Worst outage for a service, INCLUDING one that is still open. Without this an ongoing outage reads
# as "worst: 0s" for its whole duration -- i.e. the dashboard is least informative exactly while the
# incident it is describing is still happening.
svc_worst(){ # $1=prefix
  local w sc o now cap; now=$(date +%s)
  eval "w=\${ACC_$1_WORST:-0}; sc=\${ACC_$1_SINCE:-0}"
  if [ "${sc:-0}" -gt 0 ]; then
    o=$(( now - sc ))
    # Clamp to the day so far. An outage carried over midnight has its watermark re-based to the day
    # start, so nothing legitimate can exceed this -- while a watermark corrupted by a clock jump or a
    # half-written accumulator otherwise publishes a nonsense duration straight to the app.
    cap=$(( now - ${ACC_DAY_START:-$now} )); [ "$cap" -lt 0 ] && cap=0
    [ "$o" -gt "$cap" ] && o="$cap"
    [ "$o" -lt 0 ] && o=0
    [ "$o" -gt "${w:-0}" ] && w="$o"
  fi
  printf '%s' "${w:-0}"
}

daily_line(){ # $1=date  $2=reference_epoch (now for the live line, last_tick/rollover for a finalized one)  $3=partial(true/false)
  local d="$1" ref="$2" partial="$3" day_s
  day_s=$(( ref - ACC_DAY_START )); [ "$day_s" -lt 0 ] && day_s=0
  # rec_down_s / rec_outages / rec_worst_s / rec_sub_s / det_drops / seg_drops / sync_errors keep their
  # original names and meaning so an app build that predates this change still parses the line.
  printf '{"date":"%s","cam":"%s","day_s":%d' "$d" "$CAM_LABEL" "$day_s"
  printf ',"rec_down_s":%d,"rec_outages":%d,"rec_worst_s":%d,"rec_sub_s":%d' \
    "$ACC_rec_DOWN" "$ACC_rec_OUT" "$(svc_worst rec)" "$ACC_SUB_S"
  printf ',"det_drops":%d,"seg_drops":%d,"sync_errors":%d' "$ACC_DET" "$ACC_SEG" "$ACC_SYNCERR"
  # Observed up/down seconds per service. up+down is the OBSERVED window, which is what uptime% must
  # divide by: day_s also contains time the NVR was off, and charging that to a service turns a dead
  # phone into a "recording outage" (or, worse, hides one).
  printf ',"rec_up_s":%d,"det_up_s":%d,"det_down_s":%d,"det_outages":%d,"det_worst_s":%d' \
    "$ACC_rec_UP" "$ACC_det_UP" "$ACC_det_DOWN" "$ACC_det_OUT" "$(svc_worst det)"
  printf ',"seg_up_s":%d,"seg_down_s":%d,"seg_outages":%d,"seg_worst_s":%d' \
    "$ACC_seg_UP" "$ACC_seg_DOWN" "$ACC_seg_OUT" "$(svc_worst seg)"
  printf ',"sync_up_s":%d,"sync_down_s":%d,"sync_outages":%d,"sync_worst_s":%d' \
    "$ACC_sync_UP" "$ACC_sync_DOWN" "$ACC_sync_OUT" "$(svc_worst sync)"
  # Camera-wedge KPI: episodes, seconds spent wedged, and the longest single one.
  printf ',"wedge_episodes":%d,"wedge_s":%d,"wedge_worst_s":%d,"wedge_up_s":%d' \
    "$ACC_wedge_OUT" "$ACC_wedge_DOWN" "$(svc_worst wedge)" "$ACC_wedge_UP"
  printf ',"partial":%s}' "$partial"
}

# Fold ONE observation of a service's state into today's accumulator.
acc_tick(){ # $1=prefix  $2=state (1 up | 0 down | -1 unknown)  $3=elapsed seconds  $4=now
  local pfx="$1" st="$2" d="$3" now="$4" sc o
  case "$st" in
    1)
      eval "ACC_${pfx}_UP=\$(( \${ACC_${pfx}_UP:-0} + d ))"
      eval "sc=\${ACC_${pfx}_SINCE:-0}"
      if [ "${sc:-0}" -gt 0 ]; then                       # outage closed: bank count + worst
        o=$(( now - sc )); [ "$o" -lt 0 ] && o=0
        eval "ACC_${pfx}_OUT=\$(( \${ACC_${pfx}_OUT:-0} + 1 ))"
        eval "[ \"\$o\" -gt \"\${ACC_${pfx}_WORST:-0}\" ] && ACC_${pfx}_WORST=\$o" || true
        eval "ACC_${pfx}_SINCE=0"
        acc_save                                          # edges are rare and precious: persist now
      fi
      ;;
    0)
      eval "ACC_${pfx}_DOWN=\$(( \${ACC_${pfx}_DOWN:-0} + d ))"
      eval "sc=\${ACC_${pfx}_SINCE:-0}"
      if [ "${sc:-0}" -eq 0 ]; then eval "ACC_${pfx}_SINCE=$now"; acc_save; fi
      ;;
    *) : ;;   # unknown: neither up nor down (see the note on INIT above)
  esac
}

# Upsert a (date,cam) line into $DAILY_HEALTH: drop any existing line for the SAME date+cam (so today's
# partial line is never duplicated on refresh, and finalizing replaces the partial), append the new
# one, cap total lines. Atomic tmp+mv, preserving other cams' and other days' lines. $$ keeps each
# camera process's tmp distinct.
daily_upsert(){ # $1=full JSON line
  local line="$1" dkey ckey tmp n
  dkey=$(printf '%s' "$line" | grep -o '"date":"[0-9]*"' | head -1)
  ckey="\"cam\":\"$CAM_LABEL\""
  [ -n "$dkey" ] || return 0
  tmp="$DAILY_HEALTH.tmp.$$"
  { [ -f "$DAILY_HEALTH" ] && awk -v d="$dkey" -v c="$ckey" 'index($0,d)&&index($0,c){next}{print}' "$DAILY_HEALTH" 2>/dev/null
    printf '%s\n' "$line"; } > "$tmp" 2>/dev/null || { rm -f "$tmp" 2>/dev/null; return 0; }
  n=$(wc -l < "$tmp" 2>/dev/null || echo 0)
  if [ "${n:-0}" -gt "$DAILY_HEALTH_MAX_LINES" ]; then
    tail -n "$DAILY_HEALTH_MAX_LINES" "$tmp" > "$tmp.2" 2>/dev/null && mv -f "$tmp.2" "$tmp" 2>/dev/null
  fi
  mv -f "$tmp" "$DAILY_HEALTH" 2>/dev/null || rm -f "$tmp" 2>/dev/null
}

# Fold detector/segmenter 'drop' events for THIS cam into the accumulator, INCREMENTALLY: only events
# newer than the persisted watermark ($ACC_EV_TS) are counted, then the watermark advances. This is
# NOT a recompute from events.jsonl (which cloud-sync trims) — the keeper scans every refresh, far more
# often than the newest-half trim fires, so an unseen drop line can't be trimmed away before we see it.
scan_drops(){
  [ -r "$EVENTS_LOG" ] || return 0
  local out nd ns nm
  out=$(awk -v w="$ACC_EV_TS" -v cam="\"cam\":\"$CAM_LABEL\"" '
    index($0,cam) && /"ev":"drop"/ {
      ts=$0; sub(/.*"ts":/,"",ts); sub(/[^0-9].*/,"",ts); ts+=0
      if (ts <= w) next
      if (ts > mx) mx=ts
      if (index($0,"\"svc\":\"detector\"")) det++
      else if (index($0,"\"svc\":\"segmenter\"")) seg++
    }
    END{ printf "%d %d %d", det+0, seg+0, mx+0 }' "$EVENTS_LOG" 2>/dev/null)
  [ -n "$out" ] || return 0
  read -r nd ns nm <<<"$out"
  ACC_DET=$(( ACC_DET + ${nd:-0} )); ACC_SEG=$(( ACC_SEG + ${ns:-0} ))
  [ "${nm:-0}" -gt "$ACC_EV_TS" ] && ACC_EV_TS="$nm"
}

# Fold sync failures the keeper can OBSERVE (never a shared write): read cloud-sync's sync_status.json
# and, when its last_error_ts is newer than the one we last saw, count one sync failure. Dedupe by ts
# so repeated reads of the same failure don't inflate the count.
fold_sync_errors(){
  [ -r "$SYNC_STATUS_FILE" ] || return 0
  local ts
  ts=$(grep -o '"last_error_ts"[^,}]*' "$SYNC_STATUS_FILE" 2>/dev/null | grep -o '[0-9]\+' | head -1)
  [ -n "${ts:-}" ] || return 0
  if [ "$ts" -gt "$ACC_SYNCERR_TS" ]; then
    ACC_SYNCERR=$(( ACC_SYNCERR + 1 )); ACC_SYNCERR_TS="$ts"
  fi
}

# Startup: resume today's accumulator, or (if the persisted one is from an older day) finalize that
# day into $DAILY_HEALTH (partial=false, coverage up to its last tick) and start fresh for today.
# Roll into a new local day WITHOUT closing an outage that is still open: a service that is down at
# midnight stays down, with its watermark re-based to the new day start so each day is charged only
# its own seconds. Resetting the watermark to 0 would silently "close" the outage, and it would then
# be counted in neither day -- the same way a restart used to erase one.
acc_carry(){ # $1=new date  $2=new day_start
  local p open=""
  for p in $ACC_SVCS; do
    eval "[ \"\${ACC_${p}_SINCE:-0}\" -gt 0 ]" && open="$open $p" || true
  done
  acc_reset "$1" "$2"
  for p in $open; do eval "ACC_${p}_SINCE=$2"; done
}

acc_load(){
  local dstr now2 tok k v tail ver=0
  dstr=$(date +%Y%m%d); now2=$(date +%s)
  acc_reset "$dstr" "$now2"          # defaults first, so any key we cannot read simply stays 0
  if [ -r "$HEALTH_ACC" ]; then
    for tok in $(cat "$HEALTH_ACC" 2>/dev/null); do
      k="${tok%%=*}"; v="${tok#*=}"
      [ "$k" = "$tok" ] && continue                      # not key=value => legacy v1 line, ignore it
      case "$v" in ''|*[!0-9]*) continue;; esac          # every value we persist is a non-negative int
      case "$k" in
        v)           ver="$v" ;;
        date)        ACC_DATE="$v" ;;
        day_start)   ACC_DAY_START="$v" ;;
        sub_s)       ACC_SUB_S="$v" ;;
        det_drops)   ACC_DET="$v" ;;
        seg_drops)   ACC_SEG="$v" ;;
        sync_errors) ACC_SYNCERR="$v" ;;
        ev_ts)       ACC_EV_TS="$v" ;;
        syncerr_ts)  ACC_SYNCERR_TS="$v" ;;
        last_tick)   ACC_LAST_TICK="$v" ;;
        *_up|*_down|*_out|*_worst|*_since)
          tail=$(printf '%s' "${k##*_}" | tr 'a-z' 'A-Z')
          eval "ACC_${k%_*}_${tail}=$v" ;;
      esac
    done
  fi
  # No v= key at all: either no accumulator yet or a v1 one. Today's partial tallies are lost once,
  # which is a fair price for never mis-reading a positional line as a keyed one.
  [ "$ver" = 0 ] && { acc_reset "$dstr" "$now2"; acc_save; return; }
  ACC_DAY_START="${ACC_DAY_START:-$now2}"; ACC_LAST_TICK="${ACC_LAST_TICK:-$ACC_DAY_START}"
  if [ "$ACC_DATE" != "$dstr" ]; then
    daily_upsert "$(daily_line "$ACC_DATE" "$ACC_LAST_TICK" false)"
    acc_carry "$dstr" "$now2"
  fi
  acc_save
}

# Local day changed: finalize the day that just ended (partial=false) and open today's line.
daily_rollover(){ # $1=new date(YYYYMMDD)
  local now2; now2=$(date +%s)
  scan_drops; fold_sync_errors
  daily_upsert "$(daily_line "$ACC_DATE" "$now2" false)"
  acc_carry "$1" "$now2"; acc_save
  daily_upsert "$(daily_line "$ACC_DATE" "$now2" true)"
}

# --- Per-service state readers: "1" = up, "0" = down, "-1" = not yet known ---------------------
# One observation each, for acc_tick. They read the SAME files the live status is built from, so the
# daily uptime numbers and the app's live badges cannot drift apart. INIT is reported honestly as
# unknown rather than rounded up to healthy -- rounding it up is precisely how a restart used to
# manufacture a clean bill of health.
svc_state_det(){
  local st
  read -r st _ < "$DET_STATE" 2>/dev/null || { printf -- '-1'; return; }
  case "${st:-}" in OK) printf '1' ;; DOWN) printf '0' ;; *) printf -- '-1' ;; esac
}

# Wedged is reported INVERTED into the accumulator: "down" = wedged, so wedge_episodes is a count of
# wedges and wedge_s is time spent stuck. Reusing the outage machinery means the count survives a
# restart for free -- which matters more here than anywhere else, since the restart cadence during a
# wedge is exactly what used to erase every trace of it.
svc_state_wedge(){
  local wf
  read -r wf _ < "$WEDGE_STATE" 2>/dev/null || { printf -- '-1'; return; }
  case "${wf:-}" in 1) printf '0' ;; 0) printf '1' ;; *) printf -- '-1' ;; esac
}

svc_state_seg(){
  local st
  read -r st _ < "$SEG_STATE" 2>/dev/null || { printf -- '-1'; return; }
  case "${st:-}" in UP) printf '1' ;; DOWN) printf '0' ;; *) printf -- '-1' ;; esac
}

# Sync is up while cloud-sync's fast lane is still completing. That lane runs every ~60s, so a
# last_fast_ok older than SYNC_STALE_SECS means uploads have actually stopped -- a state the app
# could previously only infer from a COUNT of transient errors, which says nothing about how long
# footage sat unuploaded. (The 2026-08-14 "Drive llena" outage was exactly this: uploads stopped for
# hours and the only visible signal was an error tally.)
svc_state_sync(){
  local ts now2
  [ -r "$SYNC_STATUS_FILE" ] || { printf -- '-1'; return; }
  ts=$(grep -o '"last_fast_ok"[^,}]*' "$SYNC_STATUS_FILE" 2>/dev/null | grep -o '[0-9]\+' | head -1)
  [ -n "${ts:-}" ] || { printf -- '-1'; return; }
  now2=$(date +%s)
  [ "$(( now2 - ts ))" -le "$SYNC_STALE_SECS" ] && printf '1' || printf '0'
}

# build_clip for one motion window, leaving a mark while it runs so a restart can pick it up again.
build_window(){ # $1 = event start  $2 = event end  $3 = segment still being written ("" = none)
  { : > "$BUILD_DIR/$1_$2"; } 2>/dev/null || true
  build_clip "$(($1 - PREROLL))" "$(($2 + POSTROLL))" "$3"
  rm -f "$BUILD_DIR/$1_$2"
}

keeper_loop(){
  local now newest newest_start es el clip_start clip_end ss
  local rec_state="" last_hb=0 started rec_ok mt age rec_mode_seen="" cur_mode last_maint=0 det_seen="" cur_det wedge_seen="" cur_wedge
  local last_daily=0 last_wifi=0 last_acc=0 nd d _od
  local st_det st_seg st_sync seg_seen="" sync_seen="" qual_published=0
  # The quality the app was last TOLD about, inherited from disk. `degraded` and `restored` have to
  # balance across restarts or the app draws 360p forever (seen 2026-08-17: 9h of phantom "degraded"),
  # and the old fix for that -- emitting `restored` unconditionally at startup -- became its mirror
  # image on 2026-08-26, announcing a 2K recovery every six minutes from a camera serving nothing.
  # Persisting what was actually published is what lets both events stay evidence-based.
  read -r rec_mode_seen _ < "$QUAL_STATE" 2>/dev/null || rec_mode_seen=""
  case "${rec_mode_seen:-}" in 2K|SUB) : ;; *) rec_mode_seen="" ;; esac
  # Whether each lane was mid-outage when we last ticked is already persisted in the accumulator, so
  # the down/up pairing the app relies on survives a restart without any extra state file. An empty
  # value means "no opinion yet" and suppresses the first event, so a genuine cold boot stays quiet.
  inherit_seen(){ # $1=prefix  $2=down label  -> echoes the label or ""
    local sc; eval "sc=\${ACC_$1_SINCE:-0}"
    [ "${sc:-0}" -gt 0 ] && printf '%s' "$2" || printf ''
  }
  started=$(date +%s)
  acc_load                                     # resume today's accumulator or finalize a stale day + start fresh
  det_seen=$(inherit_seen det DOWN)
  seg_seen=$(inherit_seen seg 0)
  sync_seen=$(inherit_seen sync 0)
  scan_drops; fold_sync_errors; acc_save
  daily_upsert "$(daily_line "$ACC_DATE" "$(date +%s)" true)"   # publish today's partial line promptly on startup
  last_daily=$(date +%s)
  sample_wifi; last_wifi=$(date +%s)                            # prime the Wi-Fi cache so the very first status write already carries rssi
  while true; do
    sleep 5
    now=$(date +%s)
    # Tick delta + day rollover FIRST, so every acc_tick below charges the same bounded interval to
    # the right local day (a rollover mid-tick would otherwise bill yesterday's seconds to today).
    nd=$(date +%Y%m%d)
    [ "$nd" != "$ACC_DATE" ] && daily_rollover "$nd"          # local day changed: finalize yesterday, open today
    d=$(( now - ACC_LAST_TICK )); [ "$d" -lt 0 ] && d=0; [ "$d" -gt 120 ] && d=120   # cap guards device-sleep gaps
    ACC_LAST_TICK=$now
    newest=$(ls -1t "$RING_DIR"/seg_*.mp4 2>/dev/null | head -n1)
    # --- RECORDING health by segment freshness: was the newest one written recently? ---
    if [ -n "$newest" ]; then
      mt=$(stat -c %Y "$newest" 2>/dev/null || echo 0); age=$((now - mt))
      [ "$age" -lt "$STALE_SECS" ] && rec_ok=1 || rec_ok=0
    elif [ "${ACC_rec_SINCE:-0}" -gt 0 ]; then
      # An outage was ALREADY open when this process started, so the ring being empty is the outage
      # continuing -- not a cold start. This is the single line that ends the phantom "recording"
      # windows: the grace below is keyed off `started`, which every watchdog restart resets, so each
      # restart bought a fresh 75s of recording_ok:true. On 2026-08-26 that published "recording in
      # 2K, all healthy" roughly once every six minutes for ten hours, against an empty ring.
      rec_ok=0
    elif [ "$((now - started))" -lt "$STALE_SECS" ]; then
      rec_ok=-1                                       # genuine cold start, nothing observed yet: unknown, NOT up
    else
      rec_ok=0
    fi
    if [ "$rec_ok" = 1 ] && [ "$rec_state" != "ok" ]; then
      # Recovery. `up` is only ever emitted from an observed fresh segment now; the old code also
      # emitted it on the first tick of a fresh process, which meant the watchdog restart that
      # happened DURING an outage announced a recovery that had not occurred, and the app (which
      # pairs down->up to draw the lane) duly closed the red span and drew green.
      if [ "${ACC_rec_SINCE:-0}" -gt 0 ]; then
        _od=$((now - ACC_rec_SINCE))
        log_event recording up "recovered" "$_od"
      elif [ -z "$rec_state" ]; then
        log_event recording up "started"
      fi
      acc_tick rec 1 "$d" "$now"                      # closes the outage in the accumulator (count + worst)
      write_status 1; rec_state=ok; last_hb=$now; [ -n "$newest" ] && log "✅ recording (fresh segments)"
    elif [ "$rec_ok" = 0 ] && [ "$rec_state" != "down" ]; then
      acc_tick rec 0 "$d" "$now"                      # opens (and persists) the outage watermark
      write_status 0; rec_state=down; last_hb=$now
      log_event recording down "no fresh segment >${STALE_SECS}s"
      log "⚠️ RECORDING DOWN (no new segment for >${STALE_SECS}s) -> $HEALTH_FILE"
    else
      acc_tick rec "$rec_ok" "$d" "$now"              # steady state (or unknown): just accrue seconds
      if [ "$((now - last_hb))" -ge "$HEARTBEAT_SECS" ]; then
        [ "$rec_ok" = 1 ] && write_status 1 1 || write_status 0 1
        last_hb=$now                                  # heartbeat: refresh updated + battery + history sample
      fi
    fi
    # --- The other three lanes, sampled the same way, so every service has real up/down seconds ---
    # Until now only `recording` had a duration signal at all: detector and segmenter were counted in
    # reconnect DROPS and sync in error COUNTS, which cannot answer "what fraction of today did this
    # work?" -- the question the dashboard is actually for. Each reads a persisted state file (or, for
    # sync, cloud-sync's own status), so all four survive a restart of this process.
    st_det=$(svc_state_det); st_seg=$(svc_state_seg); st_sync=$(svc_state_sync)
    acc_tick det "$st_det" "$d" "$now"
    acc_tick seg "$st_seg" "$d" "$now"
    acc_tick sync "$st_sync" "$d" "$now"
    acc_tick wedge "$(svc_state_wedge)" "$d" "$now"
    # Segmenter and sync now emit paired down/up events like recording does, so the app can draw them
    # as spans with a real duration instead of a scatter of drop/error dots. Only genuine transitions
    # are logged (never the unknown state), which keeps the cost to events.jsonl at ~2 lines per
    # incident rather than one per reconnect.
    # The FIRST definite observation is logged too, not just later changes. Without it a lane that
    # simply never breaks emits nothing at all, and the app cannot tell "this NVR does not report
    # that lane" from "that lane was perfectly healthy" -- so it would show a confident 100% built on
    # no evidence. One line per lane per restart is a cheap price for the lane declaring itself.
    if [ "$st_seg" != "-1" ] && [ "$st_seg" != "$seg_seen" ]; then
      if [ "$st_seg" = 0 ]; then log_event segmenter down "capture producing nothing"
      else log_event segmenter up "capture producing again"; fi
      seg_seen="$st_seg"
    fi
    if [ "$st_sync" != "-1" ] && [ "$st_sync" != "$sync_seen" ]; then
      if [ "$st_sync" = 0 ]; then log_event sync down "no upload cycle >${SYNC_STALE_SECS}s"
      else log_event sync up "uploads flowing again"; fi
      sync_seen="$st_sync"
    fi
    # Recording quality changed (2K <-> SUB)? Push a status update now (don't wait for the heartbeat)
    # so the app learns promptly that we dropped to 360p or recovered the 2K.
    # NONE (the run captured nothing) and INIT (nothing captured yet) are not qualities and are
    # deliberately ignored here: a total outage must leave the quality lane alone rather than be
    # redrawn as a resolution change.
    cur_mode=$(cut -d' ' -f1 "$REC_STATE" 2>/dev/null)
    case "${cur_mode:-}" in
      2K|SUB)
        # Publish on the first definite quality of this process even when it MATCHES the inherited
        # one. Without that, a restart that changes nothing leaves status.json with no rec_mode at all
        # until the 20-minute heartbeat, so the app loses its quality badge for the whole gap -- the
        # inherited value suppresses the write precisely because nothing changed.
        if [ "$cur_mode" != "$rec_mode_seen" ] || [ "$qual_published" = 0 ]; then
          # EVENTS only on a real change. Firing them on the first-observation path too would re-emit
          # `degraded` on every restart that happened during a 360p spell, opening a second span the
          # app then has to pair -- the mirror of the phantom `restored` this whole lane exists to fix.
          if [ "$cur_mode" != "$rec_mode_seen" ]; then
            [ -n "$rec_mode_seen" ] && log "🎚 recording quality: $rec_mode_seen -> $cur_mode"
            if [ "$cur_mode" = "SUB" ]; then
              log_event recording degraded "2K->SUB"
            elif [ "$rec_mode_seen" = "SUB" ]; then
              # Only when a `degraded` is actually open. On a first-ever 2K there is nothing to
              # restore, and saying so anyway is what painted the phantom recoveries.
              log_event recording restored "SUB->2K"
            fi
            rec_mode_seen="$cur_mode"
            printf '%s\n' "$cur_mode" > "$QUAL_STATE" 2>/dev/null || true
          fi
          # STATUS on either path, so the app gets its quality badge back promptly after a restart.
          qual_published=1
          [ "$rec_ok" = 1 ] && write_status 1 1 || write_status 0 1
          last_hb=$now
        fi
        ;;
    esac
    # Detector up/down? Push status immediately too. This is the transition that had NO path to the
    # user at all: "recording fine, detecting nothing" looked identical to "recording fine, quiet day",
    # and the 20-minute heartbeat would have delayed even that.
    # INIT is skipped for the same reason it is skipped in the quality lane: "no frames yet" is not a
    # recovery. The old `elif` here announced `detector restored "started"` on every process start, so
    # during the 2026-08-26 restart loop the app was told detection had come back roughly 100 times
    # while the camera served nothing at all.
    cur_det=$(cut -d' ' -f1 "$DET_STATE" 2>/dev/null)
    case "${cur_det:-}" in
      DOWN|OK)
        if [ "$cur_det" != "$det_seen" ]; then
          if [ "$cur_det" = "DOWN" ]; then
            log "⚠️ DETECTOR DOWN — the ring keeps recording but NO clips can be built"
            log_event detector down "no frames >${DET_DOWN_SECS}s"
          elif [ "$det_seen" = "DOWN" ]; then
            # Only closes a `down` we know is open -- inherited from the persisted accumulator below,
            # so it still balances across the restart that used to break the pairing.
            log "✅ detector back up — clips will be built again"
            log_event detector restored "frames again"
          fi
          det_seen="$cur_det"
          [ "$rec_ok" = 1 ] && write_status 1 1 || write_status 0 1
          last_hb=$now
        fi
        ;;
    esac
    # Wedge verdict changed? Push it too. Without this the flag would sit in .wedge_state until the
    # next 20-minute heartbeat — and the whole point of the wedge classifier is that it fires within
    # ~6 minutes, so the alert must not then wait another 20 to leave the phone.
    cur_wedge=$(cut -d' ' -f1 "$WEDGE_STATE" 2>/dev/null)
    if [ -n "$cur_wedge" ] && [ "$cur_wedge" != "$wedge_seen" ]; then
      [ -n "$wedge_seen" ] && [ "$cur_wedge" = 1 ] && log "🩺 publishing camera_wedged to status.json (needs a power-cycle)"
      wedge_seen="$cur_wedge"; write_status "$rec_ok" 1; last_hb=$now
    fi
    # --- Long-horizon daily health rollup: roll over at local midnight, accrue 360p (SUB) seconds, and
    # --- periodically rewrite today's partial line + persist the accumulator (single writer = keeper).
    # 360p seconds, accrued once cur_mode is known for this tick. Only a REAL captured quality counts:
    # NONE/INIT mean nothing was being recorded, and charging those seconds to "degraded" would dress
    # a total outage up as merely low-resolution footage.
    [ "${cur_mode:-}" = "SUB" ] && ACC_SUB_S=$(( ACC_SUB_S + d )) || true
    # Flush the accumulator on its own, faster cadence than the daily line: that line is a whole-file
    # rewrite plus an upload, while this is one small local write, and the gap between them decides how
    # much a restart can erase. Three restarts inside five minutes during this deploy banked nothing at
    # all at the old shared 300s cadence.
    if [ "$(( now - last_acc ))" -ge "$ACC_SAVE_SECS" ]; then acc_save; last_acc=$now; fi
    if [ "$(( now - last_daily ))" -ge "$DAILY_REFRESH_SECS" ]; then
      scan_drops; fold_sync_errors; acc_save
      daily_upsert "$(daily_line "$ACC_DATE" "$now" true)"; last_daily=$now
    fi
    # Housekeeping (~once a minute): reclaim space if the disk is critically low and cap the log.
    if [ "$((now - last_maint))" -ge 60 ]; then
      emergency_prune; trim_log; last_maint=$now
    fi
    # Wi-Fi sample: the single radio read + link probe (~4s of pings; motion windows just wait for the
    # next tick), on its own cadence, feeding wifi.jsonl + the status cache.
    if [ "$((now - last_wifi))" -ge "$WIFI_SAMPLE_SECS" ]; then
      sample_wifi; last_wifi=$now
    fi
    [ -z "$newest" ] && continue
    newest_start=$(seg_epoch "$(basename "$newest" .mp4)")
    # Process READY motion windows (their clip_end is already in complete segments)
    if [ -s "$MWIN" ]; then
      : > "$MWIN.keep"
      while read -r es el; do
        [ -z "${es:-}" ] && continue
        clip_start=$((es - PREROLL)); clip_end=$((el + POSTROLL))
        if [ -z "$newest_start" ] || [ "$newest_start" -le "$clip_end" ]; then
          if [ "$rec_ok" = 0 ]; then
            # Recording is DOWN (stream cut): the segments past clip_end will NEVER arrive. Finalize
            # now from whatever is already in the ring, so a mid-event cut — e.g. a thief killing the
            # camera before the motion "closes" — still yields a saved clip instead of being dropped
            # when the ring is pruned. Pass no "open" segment to skip (nothing is being written).
            log "🛟 finalizing orphan window ($es..$el): recording down, preserving footage"
            build_window "$es" "$el" "" &
          else
            echo "$es $el" >> "$MWIN.keep"        # still recording; retry later
          fi
        elif [ "$((now - el))" -le "$((RING_KEEP_MIN*60))" ]; then
          build_window "$es" "$el" "$newest" &   # ready: trim (in background)
        fi
        # (if too old -> segments already pruned -> dropped by not re-writing it)
      done < "$MWIN"
      mv "$MWIN.keep" "$MWIN" 2>/dev/null
    fi
    # Prune the ring by age (from the name, no heavy subprocesses)
    for seg in "$RING_DIR"/seg_*.mp4; do
      [ -e "$seg" ] || continue
      ss=$(seg_epoch "$(basename "$seg" .mp4)"); [ -z "$ss" ] && continue
      [ "$((now - ss))" -gt "$((RING_KEEP_MIN*60))" ] && rm -f "$seg"
    done
  done
}

# Test hook. `RECORD_PREROLL_LIB=1 . record-preroll.sh` loads the config and every function above and
# then stops HERE, before a single ffmpeg is spawned — which is what lets tests/ exercise the clip
# boundary maths (gap-split, MIN_CLIP, the profiler's awk) on a laptop, with no camera and no phone.
# It must stay the LAST line before the loops start, so that anything the tests can reach is real
# production code rather than a copy that drifts.
[ "${RECORD_PREROLL_LIB:-0}" = 1 ] && return 0

cleanup(){ log "=== exiting ==="; kill "$SEG_PID" "$KEEP_PID" "${RINGDET_PID:-}" 2>/dev/null; pkill -P $$ 2>/dev/null; exit 0; }
trap cleanup INT TERM

segmenter_loop     & SEG_PID=$!
keeper_loop        & KEEP_PID=$!
ring_detector_loop & RINGDET_PID=$!

log "=== record-preroll starts | detect=${RTSP_DETECT##*/} record=${RTSP_MAIN##*/} | fps=$DET_FPS yavg=$YAVG_TH deb=$DEBOUNCE preroll=${PREROLL}s post(gap)=${POSTROLL}s tail_pad=${TAIL_PAD}s seg~GOP ring=${RING_KEEP_MIN}min ==="

# 2) DETECTOR (foreground) — writes motion windows to $MWIN --------------------------
over=0; connected=0; dfails=0; dfirstfail=0
while true; do
  det_t0=$(date +%s)
  ffmpeg -nostdin -loglevel info -rtsp_transport tcp -timeout "$RTSP_TIMEOUT" -i "$RTSP_DETECT" -an \
    -vf "fps=$DET_FPS,${DET_CROP:+crop=$DET_CROP,}tblend=all_mode=difference,format=gray,lut=y=if(gt(val\,$DIFF_TH)\,255\,0),signalstats,metadata=print" \
    -f null - 2>&1 >/dev/null |
  grep --line-buffered -F 'signalstats.YAVG=' |
  ( in_evt=0; evt_start=0; evt_last=0; conn_ts=0; saw=0
    while true; do
      if IFS= read -r -t 2 line; then
        saw=1                       # at least one real frame => this run actually detected something
        # Publish health on the FIRST REAL FRAME, mid-run. The post-run write below only happens when
        # a run ENDS, and a healthy detector run never does -- so with the startup default no longer
        # asserting "OK", a detector that simply worked would have stayed INIT forever and never
        # accrued a second of uptime. Same shape as the segmenter's mid-run publish; a delivered frame
        # is the evidence, so this stays evidence-based rather than going back to assuming health.
        [ "$connected" -eq 0 ] && { log "▶ detector connected (${RTSP_DETECT##*/})"; log_event detector up "reconnected"; connected=1; conn_ts=$(date +%s); printf 'OK 0\n' > "$DET_STATE" 2>/dev/null || true; }
        val=${line##*YAVG=}; val=${val%% *}
        if awk "BEGIN{exit !(${val}+0 > $YAVG_TH)}" 2>/dev/null; then over=$((over+1)); else over=0; fi
        if [ "$over" -ge "$DEBOUNCE" ]; then
          now=$(date +%s)
          # Post-reconnect grace: the first frames after a (re)connect are glitchy and fire false
          # motion; ignore triggers for DET_GRACE seconds after the stream came up.
          if [ "$((now - conn_ts))" -ge "$DET_GRACE" ]; then
            [ "$in_evt" -eq 0 ] && { in_evt=1; evt_start=$now; log "►► motion (event open)"; }
            evt_last=$now
          fi
        fi
      else
        [ "$?" -le 128 ] && {
          # Pipe closed = the detector stream dropped. If a motion event is still OPEN (motion was
          # happening when the stream died — e.g. a thief cutting the camera mid-event), flush it to
          # $MWIN now so the keeper still preserves that footage instead of discarding it. The keeper
          # finalizes it from the ring once it sees recording is down (see "orphan window").
          if [ "$in_evt" -eq 1 ]; then
            echo "$evt_start $evt_last" >> "$MWIN"
            log "■■ event force-closed on disconnect ($evt_start..$evt_last); preserving footage"
            in_evt=0
          fi
          # Exit status carries the ONE fact the parent loop cannot otherwise see (this is a pipeline
          # subshell, so `saw` never propagates): did this run deliver any frames at all?
          log "!! detector pipe closed"; exit $(( saw == 1 ? 0 : 3 ))
        }
      fi
      if [ "$in_evt" -eq 1 ]; then
        now=$(date +%s)
        if [ "$((now - evt_last))" -ge "$POSTROLL" ]; then
          echo "$evt_start $evt_last" >> "$MWIN"
          log "■■ event closed ($evt_start..$evt_last); the keeper will preserve its segments"
          in_evt=0
        fi
      fi
    done )
  det_res=$?                       # 0 = the run delivered frames, 3 = it never did (see the subshell)
  connected=0
  det_ran=$(( $(date +%s) - det_t0 ))
  det_now=$(date +%s)
  # HEALTH = the run actually DELIVERED FRAMES, not merely "lasted a while" — the same lesson the
  # segmenter already learned the hard way (its `produced` check). A detector that hangs at RTSP open
  # dies on the ~10s RTSP timeout, which CLEARS HEALTHY_SECS=8, so every failure was scored healthy:
  # dfails never grew, the backoff never engaged, and the "can't connect" warning below never fired.
  # On 2026-08-12 that hid 978 consecutive failed reconnects across 4h20m behind a log line that
  # cheerfully read "failure 0" every single time, while not one clip was built.
  if [ "$det_res" = 0 ] && [ "$det_ran" -ge "$HEALTHY_SECS" ]; then
    if [ "$dfirstfail" != 0 ]; then
      log "✅ detector recovered (motion detection was dead for $((det_now - dfirstfail))s)"
      log_event detector up "recovered" "$((det_now - dfirstfail))"
      dfirstfail=0
    fi
    printf 'OK 0\n' > "$DET_STATE" 2>/dev/null || true
    dfails=0; delay=5
  else
    dfails=$((dfails+1))
    [ "$dfirstfail" = 0 ] && dfirstfail="$det_now"
    [ "$dfails" -eq "$FAIL_THRESHOLD" ] && log "⚠️ detector (${RTSP_DETECT##*/}) can't connect after $dfails tries — NO motion detection, so no clips are being built"
    # Publish detector-down for the keeper -> status.json -> app. Recording health (fresh segments)
    # says nothing about this: the ring can be filling perfectly while nothing is ever promoted to a
    # clip. Only report it past DET_DOWN_SECS so a routine reconnect doesn't raise a false alarm.
    if [ "$((det_now - dfirstfail))" -ge "$DET_DOWN_SECS" ]; then
      printf 'DOWN %s\n' "$dfirstfail" > "$DET_STATE" 2>/dev/null || true
    fi
    # The detector backs off on its OWN cap, deliberately lower than the segmenter's RETRY_MAX. The
    # two failures are not equally bad: losing the segmenter costs resolution, losing the detector
    # costs EVERY clip. Yet the old shared cap punished the detector hardest exactly when it mattered
    # — on 2026-08-16 it climbed to 60s between attempts while the segmenter, which was connecting
    # fine, retried every 5s. If the camera is degraded and serving only a trickle, the component
    # that waits a minute loses every race to the one that waits five seconds. Backing off still
    # matters (a hard-down camera must not be hammered), so this lowers the ceiling rather than
    # removing it.
    delay=$((dfails*8)); [ "$delay" -gt "$DET_RETRY_MAX" ] && delay="$DET_RETRY_MAX"
  fi
  log_event detector drop "stream ended" "$det_ran"
  log "!! detector ended (ran ${det_ran}s, frames=$([ "$det_res" = 0 ] && echo 1 || echo 0), failure $dfails); retry in ${delay}s"; sleep "$delay"
done
