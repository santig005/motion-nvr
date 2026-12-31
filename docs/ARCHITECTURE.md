# Architecture

This documents the reusable design behind the NVR and the viewer app — the *why*, not a line-by-line
walkthrough. It's written to be portable to any RTSP camera and any always-on Linux host (the
reference host happens to be an Android phone running Termux).

## Goals & constraints

- **No subscription.** Record the camera's own RTSP stream and keep footage as long as we want.
- **Runs on junk hardware.** The reference recorder is a spare, low-end Android phone. That forces a
  CPU/battery budget: we can't decode a 2K stream continuously just to detect motion.
- **LAN-only camera.** The camera has no public route, so the recorder must live on the same Wi-Fi.
- **Keep the interesting moments, not everything.** Storage (phone + Drive) is finite; we want
  motion clips with a little context, not 24/7 footage.
- **Survive the real world.** Wi-Fi drops, the camera occasionally wedges, the phone reboots. The
  system has to come back on its own.

## The recording pipeline

Three cooperating loops in one process (`termux/record-preroll.sh`), sharing a ring buffer:

### 1. Segmenter (record)
A single long-lived `ffmpeg` copies the **2K main stream** into short, timestamped segments
(`seg_YYYYMMDD_HHMMSS.mp4`) inside a **ring buffer** directory that is *not* uploaded. Video is
stream-copied (no re-encode); audio is transcoded to AAC because many cameras emit PCM A-law, which
mp4 can't store by copy. Segment length tracks the camera's GOP (~12 s in practice).

Recording the full-quality stream **all the time** is what gives us **pre-roll for free**: when
motion is later detected, the seconds *before* the trigger are already on disk.

### 2. Detector (decide)
A second `ffmpeg` decodes the cheap **360p sub-stream** and runs a frame-difference filter on a
cropped ROI (`tblend=difference → threshold → signalstats.YAVG`). YAVG is the fraction of pixels
that changed; a debounce (N consecutive frames over a threshold) rejects single-frame light
flicker. Detecting on 360p instead of 2K costs roughly ⅕ the CPU and — validated day and night —
catches the same people and doorways. The detector emits **motion windows** `(start, end)` in epoch
seconds to a small file.

Detection only decides *what to keep*; it never gates recording, so a missed detection can't lose
footage that's already in the ring. The first ~3 s after a (re)connect are ignored
(`DET_GRACE`) — reconnect frames glitch and used to fire false motion events.

### 3. Keeper (trim + persist)
A 5 s loop that:

- **Health by freshness.** Checks whether the newest segment was written recently. That — not
  "is ffmpeg alive" — is the true "are we recording?" signal, and it drives `status.json`.
- **Builds clips.** For each *ready* motion window (its end is now in completed segments), it
  concatenates the overlapping segments and produces one clip:
  - **Pre/post-roll** come from including neighbouring segments.
  - **Gap-split:** if a camera dropout left a hole between segments (the next one starts more than
    `SEG_TIME + 2` s after the previous one *ended*), the window is rendered as *separate* clips instead of one clip
    that silently time-jumps across the missing footage.
  - **Content-based tail trim:** it profiles the concatenated 2K once to find the *last real motion*
    and cuts the clip at `last_motion + TAIL_PAD`. This removes the dead tail and is immune to the
    variable skew between the 360p detector clock and the 2K, so raising the merge gap never
    lengthens a clip. The same single decode also yields the motion metrics (max/mean intensity,
    frame count).
  - Re-encodes the exact `[offset, offset+dur]` window (copy can't cut finer than a GOP) with
    `+faststart` so the app can stream it progressively.
  - Writes a **thumbnail** JPG and appends a **metrics** CSV row.
- **Atomic output.** Every clip/thumbnail is written to a `.part` file and renamed on completion, so
  the uploader never sees — and never ships — a half-written file.
- **Prunes** idle segments from the ring by age.

Output layout is camera-centric and app-agnostic:
```
Cameras/<cam>/YYYY/MM/DD/mt_YYYYMMDD_HHMMSS.mp4   (+ .jpg thumbnail)
Cameras/<cam>/metrics.csv
Cameras/<cam>/status.json
```

## Upload & retention

`cloud-sync.sh` runs `rclone` on its own loop, in **four lanes**:

- **Upload queue** (every `SYNC_INTERVAL`, ~25 s; since 2026-09-26): each finalized clip leaves a
  marker `<finish-ns>.<camera>.<clip>` in `~/.upload_queue/`; cloud-sync drains it oldest-first in
  batches (`--files-from-raw --no-traverse`, no folder listings), so clips upload in the order they
  **finished, across all cameras** — first come, first served. Transient failures (network, rate
  limit, Drive full) keep a clip queued indefinitely; a clip failing for any other reason is set
  aside to `.deadletter/` after `QUEUE_MAX_TRIES` so it cannot block the head. `sync_status.json`
  carries `queue_len` / `queue_oldest_s`. The queue is an optimisation, never the only record: the
  two scans below still upload anything it missed, and **every camera-tagged clip a scan has to
  upload without a marker is logged as a `sync backstop` event** (`backstop_total`), so a leak in the
  queue is visible rather than silently repaired.
- **Fast scan** (every `FAST_EVERY`, 5 min; was the per-cycle fast lane before the queue): uploads only each camera's **today** folder
  (plus yesterday's during the first 30 min after midnight, for clips that finalize across the
  boundary). One Drive listing per camera per cycle — important because rclone's default shared
  `client_id` has a tiny per-minute query quota, and re-listing the whole tree every cycle trips
  403s; a 403 on a destination LIST makes rclone treat the folder as missing and *re-upload* it
  (a cascade once re-sent 210 MiB and queued fresh clips ~17 min behind it). Scoping the fast lane
  keeps the product zero-setup (no personal `client_id`) and shrinks a 403's blast radius to one day.
- **Self-heal lane** (every `HEAL_EVERY`, ~1 h): the only full-tree pass, with `--fast-list`. It
  intentionally does **not** use `--ignore-existing`: comparing size+modtime re-uploads anything
  that landed partial on a previous run.
- **Retention** (every `RETENTION_EVERY`, ~8 h, piggybacked on a heal pass): purges local files
  older than `LOCAL_KEEP_DAYS` **only after** that just-confirmed full upload, and trims the cloud
  copy at `CLOUD_KEEP_DAYS` — sparing clips listed in the app-published `favorites.json`.
  No network ⇒ retry, and never delete locally.

## Resilience

- **Wake-lock** keeps the CPU running while the screen is off.
- **Watchdog** (`watchdog.sh`) is a plain loop that re-launches the recorder, uploader, `sshd` and
  wake-lock if any dies — no cron, no dependencies. It runs in its own tmux session so it survives
  SSH disconnects.
- **Boot script** (`boot-start-cam.sh`, via Termux:Boot) restarts the watchdog after a reboot.
- **Stuck-camera handling.** Some cheap cameras wedge under connection churn (RTSP returns "invalid
  data" while ping still works). Retries use **staggered backoff** (capped) to avoid hammering it,
  and the down state is surfaced to the app instead of silently spinning. A run only counts as
  *healthy* if it actually **wrote a segment** — runs that hang at open for the RTSP timeout (~10 s)
  and die empty count as failures, so the backoff engages during a bad spell instead of retrying
  every 5 s forever.
  With a smart plug configured the NVR also cuts the camera's power, but only after the camera has been
  *reachable and silent* for 240 s: time when the phone itself was offline is not evidence of a wedge.
  After six cycles in a day they are spaced out, up to one an hour, and never stop.
- **Phone off Wi-Fi.** Android can stop looking for networks while the screen is off, and once left the
  phone offline for almost 19 hours. The watchdog lights the screen and asks for the saved network, then
  alternates with switching the radio off and on (`WifiNudge.java`), slowing to one attempt every 10 min.
- **Blind-detector recovery.** The detector can die independently of recording: the ring keeps
  filling perfectly while *no clip is ever built* (clips are motion-triggered), which looks exactly
  like a quiet day — a failure mode that once hid for hours. The watchdog now watches the detector's
  own liveness and **restarts it** (with backoff) when it goes blind, and if the RTSP detector stays
  down the NVR **falls back to a ring-scan detector**: it runs the same frame-difference over the
  segments already being recorded, so an outage of the *detector* no longer means an outage of
  *events*. Detector health (`detector_ok`) is published separately from recording health, since one
  can be perfect while the other is dead.
- **Truthful recording quality.** The segmenter records the 2K main stream and falls back to the
  360p sub-stream when the 2K flaps; the current mode (`rec_mode`) + hourly 2K drop count are
  published to `status.json` **mid-run** (once a connection sustains ~90 s), not when the run ends —
  a stable run never ends, and waiting for it once left the app showing "360p" hours after the 2K
  had recovered.

## Health signalling

The NVR writes `status.json` per camera: `recording_ok` (segment freshness), `updated` (a heartbeat
every ~20 min, independent of whether there's motion), `down_since` while recording is down, optional
`battery`/`charging` (via Termux:API), and a set of quality/liveness signals — `rec_mode` (2K vs the
360p fallback) + hourly 2K-drop count, `detector_ok`, `camera_wedged`, `disk_free_mb`, and the phone's
Wi-Fi `rssi`/`wifi_freq_mhz`, plus `net_degraded` when several samples in a row show loss or high
latency, an early warning before anything drops. The app reads these and distinguishes the failure modes that need
*different actions*: **camera down** (not recording), **camera wedged** (pings but refuses RTSP — needs
a power-cycle, not a wait), **blind detector** (recording fine but nothing detected ⇒ no clips built),
**not reporting** (heartbeat stale ⇒ phone probably off/offline), **recording in 360p**, **disk low**,
and **low battery** — each with its own wording, because "no signal" is easy to scroll past while
"unplug the camera" is not.

A few more files make outages *reconstructable after the fact*, not just visible live (they ride the
same csv/json refresh lane). Since 2026-09-26 the per-camera ones live in **each camera's folder**
(`<CamaraN>/events.jsonl`, `wifi.jsonl`, `daily_health.jsonl`, next to its `status.json`), so every
file has exactly one rewriter even with several cameras; the root keeps only cloud-sync's
`events.jsonl` (system/sync events) and `sync_status.json`. The app finds each name anywhere on Drive
and merges the files; every line carries a `cam` id (= the camera folder name, e.g. `Camara1`).

- **`events.jsonl`** — an append-only event log (one JSON object per line): recording `down`/`up`
  with the outage duration, segmenter/detector drops with how long the run lasted, wedge verdicts,
  watchdog recoveries, and sync failures. The keeper and the watchdog append to their camera's log;
  cloud-sync writes the root one and trims all of them at line boundaries past ~256 KB. The
  app's **Salud** screen renders it as a per-service coverage timeline (zoomable 1h → 30d): which
  service fell, when, and for how long.
- **`sync_status.json`** — cloud-sync's own health, written once per cycle: per-lane last-success
  epochs and the last error. The uploader can't report its own death, so the app infers "sync down"
  from this file's `updated` going stale.
- **`wifi.jsonl`** — a dense Wi-Fi RF sample (`rssi`, band) every ~2 min, capped and uploaded on the
  same lane. The weak 2.4 GHz link has coincided with every RTSP wedge, but signal was only ever
  measured by hand mid-incident; the series lets the app draw a **signal-trend chart** and lets a wedge
  be correlated with the RF sag that preceded it. The live value also rides in `status.json` (emitted
  on every write, including the down transition, so the snapshot at the moment recording drops carries
  the RF state).

On the app side, freshness is explicit: reopening from the background auto-refetches when in-memory
data is older than ~60 s, a line under the health cards shows *when* the data was fetched, and the
"not reporting" alarm only fires on **freshly fetched** data whose heartbeat is genuinely stale —
in-memory data from hours ago is labelled "sin refrescar" instead of being judged against the
current clock (that misjudgement once produced a false "5 h sin reportar" while the NVR was fine).

While discharging, the same heartbeat also fits a linear regression over a rolling ~4h window of
`(epoch, battery%)` samples (kept in a small local file, not uploaded) to derive a discharge rate
and extrapolate an ETA. Both are optional fields in `status.json` (`discharge_pct_per_h`,
`eta_minutes`) so the app can show "~4h20m left" instead of just a percentage — a rough linear
estimate, reset on every charging transition since the slope changes.

## The viewer app

A small single-Activity **Jetpack Compose** app (`consumer-app/`). Design choices:

- **Source of truth is Drive, not a server.** The clips are already uploaded, so the app is just a
  Drive client — no backend to run. Auth is the Google Authorization API with
  `drive.readonly`, plus `drive.file` so it can write its own two small files (`favorites.json`,
  `cameras.json`); the access token is cached and refreshed on 401.
- **Listing.** `files.list` with `name contains 'mt_'` returns clips *and* their sibling `mt_*.jpg`
  thumbnails; the app pairs them by base name and enriches each clip with `metrics.csv`
  (exact duration, motion intensity). Everything about a clip — date, time, day-period — is derived
  from its `mt_YYYYMMDD_HHMMSS` name, so no extra metadata calls are needed.
- **Playback in-app.** Media3/ExoPlayer streams the raw bytes from `?alt=media` with an
  `Authorization: Bearer` header. This works precisely because the NVR muxes with `+faststart`
  (the moov atom is at the front), so progressive streaming starts immediately.
- **Live view (direct to the camera).** Separate from the recorded clips, the app can open the
  camera's **RTSP stream directly** over the LAN (Media3 `RtspMediaSource`, TCP transport), so it
  doesn't depend on the NVR phone being up. It switches SD (360p sub-stream) ↔ HD (2K main), mutes,
  and goes fullscreen on a **single long-lived ExoPlayer** whose source is swapped in place —
  recreating the player broke the video Surface hand-off and froze the picture, so "playing" is
  signalled by the first rendered frame and a watchdog reconnects if none arrives. Two behaviours
  keep the viewer a good citizen of the camera's (often weak) Wi-Fi: backgrounding the app
  **releases the RTSP session** (and reconnects on return) so no invisible zombie stream competes
  with the NVR's recording, and **HD auto-falls back to SD** once its retry budget is spent instead
  of hammering a saturated link with fresh 2K session bursts. An in-app
  diagnostics log can be shared (e.g. to WhatsApp) without adb. Camera credentials are stored
  **encrypted** (EncryptedSharedPreferences); remote access works by putting the phone and camera on
  a Tailscale network.
- **Snapshot from live.** A shutter button grabs the current frame straight off the video surface
  (`PixelCopy`, no player/Surface changes) and saves a JPEG to the gallery.
- **Presence-aware alerts (away mode).** Motion notifications are gated by a Home/Away state: muted
  at Home, delivered when Away (health warnings are never gated). It can be set manually or
  **automatically by location**: an OS geofence (Play Services, ENTER/EXIT receiver, re-registered
  on boot) keeps the state fresh between polls, and the 15-min poll's distance check stays on as a
  fallback because the OS drops geofences. Alerts can additionally be gated by a **minimum motion
  intensity** (all / medium+ / strong only, fail-open when a clip has no metric yet).
- **On-device detection (people / vehicle / animal).** A TFLite EfficientDet (COCO) model samples
  several frames across each new clip and labels it with the most important thing seen in any of them,
  falling back to the thumbnail when the video can't be read. The label persists (`LabelStore`,
  JSON — same offline-build constraint as `CatalogStore`) and drives a 👤 badge on the card, a "People
  only" list filter, and an optional people-only alert gate; a one-tap **backfill** classifies the
  archived thumbnails (newest first, with a progress bar). Classifying after the fact loses nothing
  here — the pipeline is already ~2 min end-to-end, so a second of inference is invisible. It **never
  gates recording** (only what's shown/announced) and **fails open**: with no model on the device the
  feature is simply dormant and every alert passes. The model is fetched separately, not a build input.
- **Offline & storage.** New clips can auto-download for offline playback (off / Wi-Fi only / Wi-Fi
  + mobile data). A storage screen shows the on-device vs. Drive footprint as a per-day donut, and
  clips can be starred as **favorites** that survive batch deletes.
- **Battery forecast.** For each camera the app charts the battery history and shows a "lasts until"
  ETA, cross-checking the NVR's own estimate against a local fit.
- **Screens:** a bottom NavigationBar with four tabs — Clips (days → day list → player), Live,
  Favorites and **Salud** (health: current status with the live Wi-Fi signal, a zoomable per-service
  coverage timeline (1h → 30d) with a prev/next incident stepper, a Wi-Fi signal-trend chart, sync
  health and an outage list) — plus Away-mode setup, Storage (per-day donut with tappable slices),
  Battery, and the in-app live-log viewer.
  Day/period filters (including a **"People" filter**), a chronological **thumbnail filmstrip** atop
  each day, unseen-clip tracking,
  pull-to-refresh, long-press share/download, a motion-intensity meter, and per-clip upload latency
  run throughout. A **Glance home-screen widget** shows camera health + today's clips from the
  15-min poll's snapshot (no network of its own, and it shows the snapshot's age).
- **Notifications.** A ~15-minute WorkManager poll compares the newest clip against the last one it
  announced and posts a **photo (BigPicture)** notification for new clips — tapping it jumps to the
  live view — plus separate health alerts. Motion alerts respect the away state above. (A future push
  path would have the NVR notify via FCM for instant alerts.)
- **Localization.** UI strings live in Android resources with English (`values/`) and Spanish
  (`values-es/`) translations; an in-app switch selects the locale at runtime.

## Why not just Frigate?

[Frigate](https://frigate.video/) is a great free NVR with real AI object detection, and there's a
config for it here. But it wants an always-on box with some horsepower (Pi 4/5 or an N100 mini-PC).
The phone-based pipeline needs *zero* extra hardware and no AI accelerator; with the app's on-device
classifier it now labels person/vehicle/animal too — just **post-hoc** (~2 min
after the event) rather than in real time. Frigate remains the natural upgrade once a small always-on
host is available and real-time, multi-camera detection is genuinely needed; the storage layout and
the app don't have to change.
