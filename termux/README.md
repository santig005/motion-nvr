# Termux motion NVR (an old Android phone as a camera recorder)

Turns an old Android phone (tested on an entry-level device) into a motion-triggered recorder for
an RTSP IP camera, using **Termux + ffmpeg + bash**. It records the 2K main stream continuously
into a ring buffer and keeps only the segments around motion — detected cheaply on the 360p
sub-stream — so every clip includes **pre-roll** (the seconds before the trigger).

> Design and rationale: see [`../docs/ARCHITECTURE.md`](../docs/ARCHITECTURE.md).

## Scripts

| Script | What it does |
|---|---|
| `record-preroll.sh` | Main NVR: 2K segmenter (ring buffer) + 360p motion detector + keeper that trims exact clips into `OUT_DIR/YYYY/MM/DD/mt_*.mp4`, writes `metrics.csv` and health `status.json`. |
| `cloud-sync.sh` | Uploads the camera tree to Google Drive with rclone and enforces local/cloud retention. |
| `watchdog.sh` | Self-healing loop: keeps the wake-lock, sshd, and the `cam1`/`cloud` tmux sessions alive. |
| `wifi-nudge.jar` | Puts the phone back on Wi-Fi when Android stops looking for networks (lights the screen; then switches the radio off/on). Used by the watchdog; without the file the feature is off. Source `WifiNudge.java`, rebuilt with `build-wifi-nudge.sh`. |
| `boot-start-cam.sh` | Robust startup after a reboot (Termux:Boot runs it); launches the watchdog. |
| `camera-locate.py` | Finds a camera whose IP changed: sweeps the /24 for RTSP and keeps the one host that accepts this camera's credentials. Used by the watchdog. |
| `camera-power.py` | Optional: power-cycles a wedged camera through a Tuya smart plug, over the LAN. Set as `CAM_POWER_CMD`. |
| `phone-power.py` | Optional: charges the NVR phone through a CozyLife smart plug (on at 35 %, off at 85 %). Run by the watchdog when `~/.phone-plug.json` exists. |
| `router-snapshot.py` | Optional: records who is on the network when the camera wedges or the link degrades. Works with one router model only (C-Data ONU); needs `~/.router.json` and `pip install requests`. |
| `clip-metrics.sh` | Offline tool: recompute per-clip motion metrics to compare detector settings. |
| `detect-log.sh` | Offline tool: log motion events only (no recording), to compare two detectors/streams. |
| `latency-report.sh` | Diagnostic: reports real end-to-end latency (motion → clip built → uploaded to Drive) for recent clips, from data already on disk/in logs. |

## Requirements on the phone
1. **Termux** (from F-Droid or GitHub, NOT the Play Store) — no Google account required.
2. Packages: `pkg install -y ffmpeg tmux openssh grep rclone python`. Optional: `termux-api` (battery and
   Wi-Fi reporting) and, only for `camera-power.py`, `pip install tinytuya`.
3. Same Wi-Fi as the camera. **Disable the Wi-Fi random MAC** (use the device MAC); with a random
   MAC Android may return `No route to host` to the camera.

## Install
```bash
# on the phone (Termux)
cp cam.env.example ~/cam1.env         # then edit ~/cam1.env with your real RTSP URL (never commit it)
cp record-preroll.sh cloud-sync.sh watchdog.sh boot-start-cam.sh camera-locate.py wifi-nudge.jar ~/ && chmod +x ~/*.sh
rclone config                         # create a Google Drive remote named "gdrive" (or set RCLONE_REMOTE in ~/cloud.env)
termux-setup-storage                  # so clips land in shared storage (Gallery/VLC visible)
```

## Run 24/7
```bash
termux-wake-lock                                              # keep Android from sleeping it
tmux new-session -d -s cam1  "cd ~ && CAM_ENV=~/cam1.env exec ./record-preroll.sh"
tmux new-session -d -s cloud "cd ~ && exec ./cloud-sync.sh"
tmux ls                                                       # verify
tail -f ~/logs/cam1.motion.log                               # watch events
```
Or just run `./boot-start-cam.sh`, which starts the watchdog (it launches and revives both sessions).
To stop a session: `tmux kill-session -t cam1` (do NOT `pkill -f record-preroll.sh`).

## Survive reboots (manual, one-time)
Install **Termux:Boot** (F-Droid) and open it once, remove battery optimization for Termux and
Termux:Boot, and keep the phone plugged in. Then copy the boot script into place:
```bash
mkdir -p ~/.termux/boot && cp ~/boot-start-cam.sh ~/.termux/boot/start-cam.sh && chmod +x ~/.termux/boot/start-cam.sh
```

## Administer from a PC (no typing on the phone)
Termux runs `sshd` on port **8022**. From the PC, with an authorized SSH key:
```bash
ssh -i <key> -p 8022 <user>@<phone-ip>          # find <user> with `whoami` in Termux
scp -P 8022 record-preroll.sh <user>@<phone-ip>:~/   # deploy changes
```

## Measure real end-to-end latency
`latency-report.sh` breaks down, per recent clip, how long each stage took:
`motion detected -> clip built locally -> uploaded to Drive`. It reads data that's already there
(`metrics.csv`, the clip's own mtime, cloud-sync's log) — no new recording path or process.
```bash
CAM_ENV=~/cam1.env ./latency-report.sh 30   # last 30 clips
```
Needs `cloud-sync.sh`'s clip upload to run with rclone's `-v` flag (already on by default here) so
each upload leaves a timestamped "Copied" line to match against.

## Recalibrate for another scene/camera
1. Capture a frame (`ffmpeg ... -frames:v 1 snap.jpg`) and pick `DET_CROP` over the walkable area.
2. Measure YAVG at rest and in motion (filter `crop,tblend=difference,format=gray,lut,signalstats,metadata=print`)
   and set `YAVG_TH` comfortably between the two.
3. If motion is far/small, **detect on the 2K** (not the sub-stream): resolution matters.
