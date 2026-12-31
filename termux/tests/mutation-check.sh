#!/usr/bin/env bash
# Mutation check: prove the test suites can actually FAIL.
#
# A green suite means nothing until you have seen it go red for the right reason. This re-introduces
# each fixed bug — and removes each watchdog guard — one at a time, into a throwaway copy, and
# asserts the matching suite rejects it. If a mutant SURVIVES, the test covering it is decorative
# and should be rewritten.
#
# The watchdog mutants matter most. That is the only component that can make the system worse rather
# than merely wrong: without its guards it restarts the NVR in a loop and nothing is ever recorded.
#
# Run: bash termux/tests/mutation-check.sh
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TMP="$(mktemp -d 2>/dev/null || mktemp -d -t nvrmut)"
trap 'rm -rf "$TMP"' EXIT
SURVIVED=0

mutate(){ # $1=name  $2=source file  $3=test script  $4=perl expression re-introducing the bug
  local name="$1" src="$HERE/../$2" suite="$HERE/$3" expr="$4" mutant="$TMP/$2"
  cp "$src" "$mutant"
  perl -0pi -e "$expr" "$mutant"
  if cmp -s "$src" "$mutant"; then
    printf '  \033[33m?\033[0m %-48s MUTATION DID NOT APPLY (pattern drifted)\n' "$name"
    SURVIVED=$((SURVIVED+1)); return
  fi
  if SUT_OVERRIDE="$mutant" bash "$suite" >/dev/null 2>&1; then
    printf '  \033[31m✗\033[0m %-48s SURVIVED — no test covers this\n' "$name"
    SURVIVED=$((SURVIVED+1))
  else
    printf '  \033[32m✓\033[0m %-48s killed\n' "$name"
  fi
}

# Baseline: every suite must PASS on the unmutated code. A suite that fails anyway "kills" every mutant
# and proves nothing (2026-09-26: an unbound variable aborted test-cloud-sync.sh and every queue mutant
# read as killed).
for suite in run-tests.sh test-watchdog.sh test-cloud-sync.sh; do
  if ! bash "$HERE/$suite" >/dev/null 2>&1; then
    printf '\033[1;31mBASELINE FAILS: %s does not pass unmutated — fix it before trusting any mutant.\033[0m\n' "$suite"
    exit 1
  fi
done

printf '\033[1mSegmenter — re-introducing each 2026-08-16 bug\033[0m\n'

mutate "unreadable ring segment → 0-length" record-preroll.sh run-tests.sh \
  's/if ! awk -v d="\$\{dseg:-0\}" .BEGIN\{exit !\(d\+0 > 0\.1\)\}.; then\n.*?\n.*?fi\n//s'

mutate "MIN_CLIP floor on slivers" record-preroll.sh run-tests.sh \
  's/if awk -v a="\$run_cstart" -v b="\$run_cend" -v m="\$MIN_CLIP" .BEGIN\{exit !\(\(b-a\) < m\)\}.; then\n.*?\n.*?\n.*?fi\n//s'

mutate "profile_motion window rebasing" record-preroll.sh run-tests.sh \
  's/if\(t < off\) next;.*?\n\s*rt=t-off;.*?\n/rt=t;\n/s'

mutate "compute_battery_eta reads its file" record-preroll.sh run-tests.sh \
  's/\}. "\$BATTERY_HIST" <\/dev\/null\n\}/}'"'"'\n}/s'

printf '\n\033[1mWatchdog — removing each recovery guard\033[0m\n'

# Guard 1: without the ping check it restarts the NVR over a camera that is simply switched off.
mutate "guard 1: ping before restarting" watchdog.sh test-watchdog.sh \
  's/! host_pings "\$host" 5/false/s'

# The 2026-08-26 bug: if recovery does not have to HOLD, the fresh session's own non-DOWN state
# closes the episode, the attempt counter resets, and the ladder restarts the NVR forever at
# "attempt 1" — with guards 2 and 3 both alive but unreachable.
mutate "guard 4b: recovery must be sustained" watchdog.sh test-watchdog.sh   's/\[ "\$\(\( now - \$\{DET_WELL\[\$cam\]\} \)\)" -lt "\$DET_RECOVER_SECS" \] && return 0//s'

# Guard 2: without backoff it restarts every INTERVAL — the restart loop.
mutate "guard 2: backoff between attempts" watchdog.sh test-watchdog.sh \
  's/\[ "\$\(\( now - last \)\)" -lt "\$wait_s" \] && return 0/:/s'

# Guard 3: without the ceiling it never stands down, restarting for as long as the fault lasts.
mutate "guard 3: ceiling on attempts" watchdog.sh test-watchdog.sh \
  's/\[ "\$n" -ge "\$DET_KICK_MAX" \]/[ "\$n" -ge 999999 ]/s'

# Guard 4: without the reset a later, unrelated outage inherits an exhausted counter and is ignored.
# Anchored on the `recovered` event: relocate_camera (2026-09-30) has an identical reset line ABOVE this
# one, and an unanchored pattern silently mutated that instead -- so this mutant "survived" in CI.
mutate "guard 4: reset on recovery" watchdog.sh test-watchdog.sh \
  's/(wlog_event "\$cam" recovered[^\n]*\n\s*)DET_KICKS\[\$cam\]=0; DET_LAST\[\$cam\]=0/$1:/s'

# A relocated camera inheriting the old IP's spent restarts can arrive already at the ceiling.
mutate "relocation resets the ladder" watchdog.sh test-watchdog.sh \
  's/(wlog_event "\$cam" relocated[^\n]*\n\s*)DET_KICKS\[\$cam\]=0; DET_LAST\[\$cam\]=0; DET_WELL\[\$cam\]=0/$1:/s'

# Guard 5: without the immediate revive the camera stops recording for a whole INTERVAL.
mutate "guard 5: revive in the same pass" watchdog.sh test-watchdog.sh \
  's/  sleep 1\n  ensure_session "\$cam" "\$\(cam_cmd "\$cam"\)"\n//s'

printf '\n\033[1mSegmenter stall + camera power-cycle (2026-09-25)\033[0m\n'

# Without the grace every run is killed during its own RTSP handshake: a reconnect loop.
mutate "stall: connect grace" record-preroll.sh run-tests.sh \
  's/  \[ "\$\(\(now - t0\)\)" -ge "\$SEG_STALL_SECS" \] \|\| return 1\n//s'

# The original bug: liveness judged only by "ffmpeg is still running".
mutate "stall: judge by the ring, not the process" record-preroll.sh run-tests.sh \
  's/(seg_stalled\(\)\{\n  local t0="\$1" now="\$2" newest m=0\n)/$1  return 1\n/s'

# The gap read from RAM instead of disk = a restart re-arms it = power-cycle loop.
mutate "power-cycle: persisted gap" record-preroll.sh run-tests.sh \
  's/  \[ "\$\(\(now - rlast\)\)" -ge "\$\(reboot_gap "\$rcount"\)" \] \|\| return 1\n//s'

mutate "power-cycle: they get spaced out" record-preroll.sh run-tests.sh \
  's/  if \[ "\$1" -ge "\$REBOOT_FAST_PER_DAY" \]; then/  if false; then/s'

# The cap itself: six tries and then nothing until midnight.
mutate "power-cycle: never gives up for the day" record-preroll.sh run-tests.sh \
  's/(  \[ "\$rday" = "\$day" \] \|\| rcount=0\n)/$1  [ "\$rcount" -ge "\$REBOOT_FAST_PER_DAY" ] && return 1\n/s'

mutate "restart: pending events are kept" record-preroll.sh run-tests.sh \
  's/\nrestore_windows\n/\n: > "\$MWIN"\n/s'

mutate "restart: a clip being built is owed again" record-preroll.sh run-tests.sh \
  's/echo "\$\{n%_\*\} \$\{n#\*_\}" >> "\$MWIN"; //s'

# Power-cycling an unreachable camera hides power/network faults behind pointless relay clicks.
mutate "power-cycle: only when wedged" record-preroll.sh run-tests.sh \
  's/(log_event recording unreachable "no ping \$\{downfor\}s"\n)/$1    power_cycle_camera "\$downfor"\n/s'

# The wedge clock back at "end of the first failed run": every wedge waits 45-75 s longer for its cycle.
mutate "wedge clock: anchored on the last segment" record-preroll.sh run-tests.sh \
  's/(  if \[ "\$m" -gt 0 \] && \[ "\$m" -le)/  m=0\n$1/s'

printf '\n\033[1mPer-camera telemetry (multi-camera step 1, 2026-09-26)\033[0m\n'

# Back at CAMERAS_DIR root, two keepers rewrite the same file and drop each other's lines.
mutate "daily_health back at the shared root" record-preroll.sh run-tests.sh \
  's/DAILY_HEALTH="\$\{DAILY_HEALTH:-\$OUT_DIR\/daily_health\.jsonl\}"/DAILY_HEALTH="\${DAILY_HEALTH:-\$(dirname "\$OUT_DIR")\/daily_health.jsonl}"/s'

mutate "wifi.jsonl back at the shared root" record-preroll.sh run-tests.sh \
  's/WIFI_LOG="\$\{WIFI_LOG:-\$OUT_DIR\/wifi\.jsonl\}"/WIFI_LOG="\${WIFI_LOG:-\$(dirname "\$OUT_DIR")\/wifi.jsonl}"/s'

# The pre-fix watchdog: the env name as the camera id, i.e. a phantom second camera in the app.
mutate "watchdog: env name as camera id" watchdog.sh test-watchdog.sh \
  's/"\$\(date \+%s\)" "\$label" "\$2" "\$3"/"\$(date +%s)" "\$1" "\$2" "\$3"/s'

mutate "watchdog: event into the root log" watchdog.sh test-watchdog.sh \
  's/ev_log="\$out\/events\.jsonl"/ev_log="\$(dirname "\$out")\/events.jsonl"/s'

# Only the root log trimmed: every camera's log grows forever.
mutate "trim: only the system log" cloud-sync.sh test-cloud-sync.sh \
  's/for f in "\$EVENTS_LOG" "\$CAMERAS_DIR"\/\*\/events\.jsonl; do/for f in "\$EVENTS_LOG"; do/s'

printf '\n\033[1mCamera-tagged clip names (multi-camera F1, 2026-09-26)\033[0m\n'

# A bare timestamp: two cameras' same-second clips collide in every name-keyed store of the app.
mutate "clip name without the camera tag" record-preroll.sh run-tests.sh \
  's/printf .mt_%s_%s. "\$1" "\$CLIP_TAG"/printf "mt_%s" "\$1"/s'

mutate "metrics datetime carries the tag" record-preroll.sh run-tests.sh \
  's/\$\{dt:0:15\}/\$dt/s'

# Cut back to the timestamp, one camera's star would spare every camera's same-second clip.
mutate "favourites drop the camera tag" cloud-sync.sh test-cloud-sync.sh \
  's/\(_\[A-Za-z0-9-\]\+\)\?//s'

printf '\n\033[1mUpload queue (multi-camera B1, 2026-09-26)\033[0m\n'

# Markers never removed: every cycle re-uploads the whole history of the queue.
mutate "queue: success removes the markers" cloud-sync.sh test-cloud-sync.sh \
  's/      for m in \$batch; do rm -f "\$q\/\$m"; done\n//s'

# Counting transient failures: one Drive outage would dead-letter the whole queue.
mutate "queue: outages never dead-letter" cloud-sync.sh test-cloud-sync.sh \
  's/if \[ "\$reason" = error \]; then/if true; then/s'

# No dead-letter: one permanently failing clip blocks the head of the queue forever.
mutate "queue: a stuck clip is set aside" cloud-sync.sh test-cloud-sync.sh \
  's/\[ "\$tries" -ge "\$QUEUE_MAX_TRIES" \]/[ "\$tries" -ge 999999 ]/s'

# Without the queue check every scan/queue race is reported as a leak: an audit nobody can trust.
mutate "backstop: a race is not a miss" cloud-sync.sh test-cloud-sync.sh \
  's/\n[^\n]*grep -q[^\n]*&& continue//s'

# Without the excludes a scan uploads queued clips out of FIFO order and the queue waits behind it.
mutate "scan: queued clips are left to the queue" cloud-sync.sh test-cloud-sync.sh \
  's/  \{ queue_names \| sed [^\n]*\n    printf/  { printf/s'

# Status only at the end of the cycle: a long drain reads as a dead uploader.
mutate "queue: each batch publishes sync health" cloud-sync.sh test-cloud-sync.sh \
  's/      last_fast_ok=\$\(date \+%s\); write_sync_status\n//s'

mutate "queue: time budget per cycle" cloud-sync.sh test-cloud-sync.sh \
  's/ && \[ "\$\(\( \$\(date \+%s\) - t0 \)\)" -lt "\$QUEUE_CYCLE_SECS" \]//s'

# Without the time prefix the order is by camera name, not by who finished first.
mutate "producer: marker leads with finish time" record-preroll.sh run-tests.sh \
  's/m="\$\(date \+%s%N\)\.\$\{CLIP_TAG\}\./m="\${CLIP_TAG}./s'

printf '\n\033[1mCamera registry — enable/disable (multi-camera B2, 2026-09-27)\033[0m\n'

# Fail-closed: a missing/unreadable registry would silently stop surveillance of every camera.
mutate "registry: missing file => enabled" watchdog.sh test-watchdog.sh \
  's/\[ -r "\$REGISTRY" \] \|\| return 0/[ -r "\$REGISTRY" ] || return 1/s'

# Disabled but still running: the unplugged camera keeps retrying all night (2026-09-26/27).
mutate "registry: disable stops the session" watchdog.sh test-watchdog.sh \
  's/      tmux kill-session -t "\$cam" 2>\/dev\/null \|\| true\n(      log "⏸)/$1/s'

# Falling through to ensure_session would revive the camera the user just switched off.
mutate "registry: a disabled camera is not revived" watchdog.sh test-watchdog.sh \
  's/(      write_disabled_status "\$cam"\n    fi\n)    return 0\n/$1/s'

printf '\n\033[1mCamera relocation — the IP changed under us (2026-09-29, Camara2 .23 -> .19)\033[0m\n'

# The incident itself: no relocation step, so a moved camera is "unreachable, external fault" forever.
mutate "relocation runs before the guards" watchdog.sh test-watchdog.sh \
  's/  relocate_camera "\$cam" && return 0[^\n]*\n//s'

# Sweeping while the camera answers at its address would rewrite a healthy camera's env on any match.
mutate "relocation: camera at its address stays" watchdog.sh test-watchdog.sh \
  's/  \[ "\$v" = ok \] && return 1[^\n]*\n//s'

# An unplugged camera swept every 2-min cycle all night.
mutate "relocation: rate limit" watchdog.sh test-watchdog.sh \
  's/  \[ "\$\(\( now - \$\{RELOC_LAST\[\$cam\]:-0\} \)\)" -ge "\$RELOCATE_EVERY" \] \|\| return 1\n//s'

# Trusting whatever the helper printed (a non-IP line) as a hostname to write into the env.
mutate "relocation: only an IP is accepted" watchdog.sh test-watchdog.sh \
  's/  case "\$new" in \*\[!0-9\.\]\*\|\x27\x27\) log [^\n]*\n//s'

# Pings + someone else's device at the IP read as "wedged" → the plug cuts power to a healthy camera.
mutate "reboot: another device's IP is no wedge" record-preroll.sh run-tests.sh \
  's/    denied\|closed\)\n/    __never__)\n/s'

# An unanchored host match would also rewrite 192.168.101.230 when the old IP is .23.
mutate "relocation: host match is anchored" watchdog.sh test-watchdog.sh \
  's/\(\[@\/\]\)\$\{old\/\/\.\/\\\\\.\}:/([@\/])\${old\/\/.\/\\\\.}/s'

printf '\n\033[1mPhone Wi-Fi — nobody there to wake the screen (2026-12-23)\033[0m\n'

# Reading "cannot tell" as offline would blink the screen and cycle a healthy radio all day.
mutate "wifi: unknown is not down" watchdog.sh test-watchdog.sh \
  's/    down\) ;;\n    \*\) return 0 ;;/    *) ;;/s'

mutate "wifi: a single bad reading is ignored" watchdog.sh test-watchdog.sh \
  's/  \[ "\$\(\( now - WIFI_SINCE \)\)" -ge "\$WIFI_DOWN_KICK" \] \|\| return 0\n//s'

mutate "wifi: attempts slow down" watchdog.sh test-watchdog.sh \
  's/  if \[ "\$WIFI_TRIES" -ge "\$WIFI_FAST_TRIES" \][^\n]*\n//s'

mutate "wifi: escalates to a radio off\/on" watchdog.sh test-watchdog.sh \
  's/  how=heal; [^\n]*\n/  how=heal\n/s'

# The healthy camera that lost its power because the PHONE had been offline.
mutate "wedge: time out of reach does not count" record-preroll.sh run-tests.sh \
  's/  \[ "\$\(\(\$1 - noping\)\)" -ge "\$WEDGE_AFTER_SECS" \]\n/  return 0\n/s'

mutate "wifi: cameras are looked for on return" watchdog.sh test-watchdog.sh \
  's/        RELOC_LAST=\(\)[^\n]*\n//s'

printf '\n\033[1mRemote tunnel — live view away from home (2026-12-31)\033[0m\n'

mutate "tunnel: unknown is not down" watchdog.sh test-watchdog.sh \
  's/(TUNNEL_LAST=0\n      return 0 ;;\n)    down\) ;;\n    \*\) return 0 ;;/$1    *) ;;/s'

# Without the spacing, an expired login would reset the recording every cycle, all day.
mutate "tunnel: attempts are spaced out" watchdog.sh test-watchdog.sh \
  's/  \[ "\$\(\( now - TUNNEL_LAST \)\)" -ge "\$gap" \] \|\| return 0\n//s'

mutate "tunnel: waits for the Wi-Fi" watchdog.sh test-watchdog.sh \
  's/  \[ "\$WIFI_SINCE" = 0 \] \|\| return 0[^\n]*\n//s'

echo
if [ "$SURVIVED" -eq 0 ]; then
  printf '\033[1mAll mutants killed — every fix and every guard is covered by a test that fails without it.\033[0m\n'
else
  printf '\033[1;31m%d mutant(s) survived.\033[0m\n' "$SURVIVED"
fi
[ "$SURVIVED" -eq 0 ]
