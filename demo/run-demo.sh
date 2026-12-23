#!/usr/bin/env bash
# run-demo.sh — run the REAL recorder (termux/record-preroll.sh, unmodified) against a synthetic
# camera, on a laptop: no phone, no camera, no cloud. ffmpeg draws a still scene that a "person"
# (a grey block) crosses once per loop, MediaMTX serves it as RTSP on two channels like the real
# camera does (ch0 = 2K, ch1 = 360p), and the recorder does its normal job.
#
# Needs: bash, ffmpeg/ffprobe and MediaMTX (https://github.com/bluenviron/mediamtx/releases; tested
# with v1.23.0). Nothing listens outside 127.0.0.1.
#
#   MEDIAMTX=/path/to/mediamtx bash demo/run-demo.sh [SECONDS]     # default 75
#
# Everything it writes goes to demo/out/ (gitignored). It only ever records the synthetic scene.
set -eu
SECS="${1:-75}"
HERE="$(cd "$(dirname "$0")" && { pwd -W 2>/dev/null || pwd; })"   # pwd -W: ffmpeg.exe under Git Bash needs C:/ paths
MEDIAMTX="${MEDIAMTX:-mediamtx}"
command -v "$MEDIAMTX" >/dev/null || { echo "MediaMTX not found: set MEDIAMTX=/path/to/mediamtx" >&2; exit 1; }
OUT="$HERE/out"; PORT="${PORT:-18554}"; URL="rtsp://127.0.0.1:$PORT/live"
rm -rf "$OUT"; mkdir -p "$OUT/home" "$OUT/ring" "$OUT/Cameras/demo"

# 1) The scene, encoded once: 48 s, motion only between t=20 and t=30, a keyframe every 12 s because
#    that is what the real camera does (and why clips have to be re-cut instead of just copied).
#    The clock sits outside the detector's crop, so it does not count as motion.
CLOCK="drawtext=text='SYNTHETIC SOURCE  t=%{eif\:t\:d\:2}s':x=40:y=40:fontsize=64:fontcolor=white"
ffmpeg -nostdin -y -loglevel error \
  -f lavfi -i "color=0x3a4550:s=2304x1296:r=15:d=48" -f lavfi -i "color=0xc8ccd0:s=260x820:r=15:d=48" \
  -f lavfi -i "sine=frequency=220:duration=48" \
  -filter_complex "[0]drawbox=y=1080:h=216:color=0x2a3138:t=fill,drawbox=x=1900:y=260:w=280:h=820:color=0x566270:t=fill,$CLOCK[bg];[bg][1]overlay=x='-260+(t-20)*256.4':y=300:enable='between(t,20,30)',split[a][b];[b]scale=640:360[sub]" \
  -map "[a]" -map 2:a -c:v libx264 -preset veryfast -g 180 -sc_threshold 0 -bf 0 -pix_fmt yuv420p -c:a aac "$OUT/ch0.mp4" \
  -map "[sub]" -c:v libx264 -preset veryfast -g 30 -bf 0 -pix_fmt yuv420p "$OUT/ch1.mp4"

# 2) The "camera".
PIDS=""
stop(){ [ -n "$PIDS" ] && kill $PIDS 2>/dev/null; wait 2>/dev/null; }
trap stop EXIT INT TERM
# Loopback only, RTSP over TCP only. Everything else MediaMTX can serve is on by default and listens on
# every interface, so it is switched off by name and then checked: the demo refuses to go on if
# anything ended up reachable from the network.
cat > "$OUT/mediamtx.yml" <<YML
rtsp: yes
rtspAddress: 127.0.0.1:$PORT
rtspTransports: [tcp]
rtmp: no
hls: no
webrtc: no
srt: no
moq: no
api: no
metrics: no
pprof: no
playback: no
paths:
  all_others:
YML
"$MEDIAMTX" "$OUT/mediamtx.yml" > "$OUT/mediamtx.log" 2>&1 & PIDS="$PIDS $!"
sleep 2
grep -q "started with listeners on 127.0.0.1:$PORT" "$OUT/mediamtx.log" || { echo "MediaMTX did not start:" >&2; cat "$OUT/mediamtx.log" >&2; exit 1; }
if grep 'started with listeners' "$OUT/mediamtx.log" | grep -v "listeners on 127.0.0.1:$PORT (TCP/RTSP)$" >&2; then
  echo "MediaMTX opened a listener outside loopback (above); stopping." >&2; exit 1
fi
for ch in ch0 ch1; do
  ffmpeg -nostdin -loglevel error -re -stream_loop -1 -i "$OUT/$ch.mp4" -c copy -f rtsp -rtsp_transport tcp "$URL/$ch" 2>"$OUT/$ch.log" &
  PIDS="$PIDS $!"
done
sleep 2

# 3) The recorder, with the same kind of config a phone would have. It starts a process or two per
#    analysed frame: nothing on Linux, ~0.5 s each under Git Bash, where 3 fps falls behind the stream.
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) FPS=1 ;; *) FPS=3 ;; esac
cat > "$OUT/cam.env" <<CFG
RTSP_MAIN="$URL/ch0"
RTSP_DETECT="${DEMO_DETECT:-$URL/ch1}"
OUT_DIR="$OUT/Cameras/demo"
RING_DIR="$OUT/ring"
LOG="$OUT/motion.log"
DET_FPS=$FPS
PREROLL=4
POSTROLL=4
DET_DOWN_SECS=${DET_DOWN_SECS:-180}
CFG
HOME="$OUT/home" CAM_ENV="$OUT/cam.env" timeout "$SECS" bash "$HERE/../termux/record-preroll.sh" || true

echo; echo "--- clips"
cat "$OUT/Cameras/demo/metrics.csv" 2>/dev/null || echo "(none: run it for longer)"
find "$OUT/Cameras/demo" -name 'mt_*'
