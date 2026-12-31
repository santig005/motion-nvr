# Roadmap — where the project stands and what comes next

Status: **strategic snapshot, updated 2026-10-22** (original 2026-08-02; previous update 08-20).
Written after auditing the July backlog against the code actually shipped, then extended with a
repository-quality audit (see *Engineering hardening*). The 10-22 update records what shipped since
August: automatic camera power-cycling, multi-camera, a self-charging NVR phone, and the AppNav
split. Percentages are honest estimates, not metrics.

## Where we are

Almost everything originally planned is built, and the system now runs itself for weeks at a time:
over 2026-10-14 → 10-21 Camara1 was recording **~99.8 %** of the time, and all three camera wedges
that week were power-cycled automatically with nobody touching anything. Of the July backlog only
two-way audio/PTZ remains unstarted. What is left is mostly *intelligence* (the noise problem below)
and cheap *hardware* (a mini UPS).

| Phase | State | Notes |
|---|---|---|
| 1. NVR core (pre-roll, ring buffer, motion detect) | ✅ 100% | |
| 2. Cloud sync + tiered retention | ✅ 100% | 3-lane sync + FIFO upload queue across cameras |
| 3. Consumer app (browse / play / offline) | ✅ 100% | |
| 4. Observability (Salud, events.jsonl, alerts) | ✅ ~99% | + battery series without holes, Wi-Fi chart with time ranges, charger card |
| 5. Live view (LAN + Tailscale) | ✅ ~90% | SD solid, multi-camera grid; 2K historically flaky |
| 6. Local archive, 3-tier retention (Phases A+B) | ✅ 100% | [`LOCAL_ARCHIVE_PLAN.md`](plans/LOCAL_ARCHIVE_PLAN.md) |
| 7. Self-healing / resilience | ✅ ~95% | camera power-cycle by smart plug (wedge → cycle in ~4 min), stall-kill, follows a camera that changed IP |
| 8. Intelligence (on-device detection) | 🟡 ~60% | **Phase 1 shipped** (person/vehicle/animal label, badge, filter, backfill); Phases 2–3 open |
| 9. Power resilience | 🟡 ~30% | NVR phone charges itself through a smart plug; camera + router still die with the mains |
| 10. Multi-camera | ✅ ~90% | see [`MULTICAMERA_ARCHITECTURE.md`](plans/MULTICAMERA_ARCHITECTURE.md); per-camera retention (B5) now optional |
| —. Engineering hardening (tests, CI, structure) | ✅ ~75% | CI, ~325 NVR test cases + mutation check, JVM tests, AppNav split done |

Overall: **~95% of the original vision.** What remains is qualitatively different from what was
built — it is not more of the same.

## The ceiling we hit

The system does exactly what it set out to do: record everything that moves and present it well.
That is now the problem.

A representative day produced ~73 clips in August; by October it is **120–180 a day** from Camara1
alone. Perhaps two of them are a person. The rest are shadows,
insects, rain and moving vegetation. The existing mitigations (intensity gate, quiet hours) are
heuristics over pixel brightness — they cannot tell a person from a shadow.

Everything built so far (archive, health, widget, timeline) is excellent infrastructure **in service
of a list that is mostly noise.** The bottleneck is no longer engineering; it is signal-to-noise.

## Engineering hardening — a separate track (mostly done)

The feature list below is about what the system *does*. This section is about what the repository
*is*, and it is deliberately kept apart: none of it changes behaviour for the user, and all of it
changes how the work reads to anyone else — including a reviewer or an interviewer.

The state at the 2026-08-02 audit: 73 commits, ~9.4k lines of Kotlin, ~1.3k of bash, **zero tests and
zero CI**. As of 2026-10-22: **H1 (CI), H3 (AppNav split) and H4 (INCIDENTS.md) are done**, and
**H2 is well under way** — ~325 NVR test cases across six suites (clip boundaries, wedge/power-cycle,
watchdog recovery ladder, upload queue, camera relocation, phone charger), a mutation check that
proves those suites actually fail when a fixed bug is reintroduced, and JVM tests over the app's pure
logic. What H2 still lacks is anything ViewModel-shaped (see the blocker below).

Status per item (originally "do 1 and 2 first, 3 is cheap, 4 is the highest-value writing"):

### H1. Minimal CI on GitHub Actions (~1 h) — ✅ done (`063c1d9`)

A single workflow that, on push and PR:
- runs `shellcheck termux/*.sh` — 1.3k lines of bash have been running 24/7 without a linter, and it
  is the layer where a silent breakage costs actual footage;
- runs `assembleDebug` for `consumer-app/`.

Note the interaction with the offline-build constraint: CI builds *online*, which is fine and in fact
useful — it becomes the place that proves the dependency set still resolves from scratch, something
the local `--offline` build can never tell us.

Start with `continue-on-error` on shellcheck if the first run is noisy, then tighten. A green badge
in the README is worth more than the workflow costs.

### H2. Unit tests over the pure logic (~half a day) — 🟡 mostly done (NVR side broad; app side pure functions only)

Not UI tests. The valuable, trivially testable surface is the decision logic that has already caused
real incidents:

- **gap-split** — the end→start hole rule (`9a8b916`); the bug it fixed was a *false* split, so the
  test must cover both "real dropout → two clips" and "normal ~12 s GOP spacing → one clip".
- **content-based tail trim** — `last_motion + TAIL_PAD`, including the 360p↔2K skew case.
- **`BatteryForecast`** — the discharge regression and the ETA to `BATTERY_FLOOR_PCT`, plus the
  `battery_unknown` path (`ab5a750`).
- **`status.json` / `events.jsonl` parsing** — malformed, truncated and missing-field rows must
  degrade, never crash.
- **wedge classification** — the state machine that decides a camera is wedged rather than merely
  reconnecting (`5de12b7`).

⚠️ **Expect a blocker on anything ViewModel-shaped.** `MainViewModel` takes nine concrete
collaborators (`DriveClient`, `SeenStore`, `OfflineStore`, `ClipListCache`, …) with no interfaces and
no DI, so it cannot be faked. Do **not** start by fixing that — start with the pure functions above,
which need none of it. Extracting interfaces (or introducing Hilt) is a real refactor and belongs in
its own session, justified by the tests that then become possible.

For the bash side, the cheapest useful thing is a handful of `bats` cases over the clip-boundary
maths, not a full harness.

### H3. Split `ui/AppNav.kt` (~2–3 h, mechanical) — ✅ done (`796d751`, 2026-10-22)

By the time it was done the file had reached ~5,000 lines (it was 3,834 at the audit): navigation plus
every screen. `AppNav.kt` is now just the nav graph, bottom bar and overflow menu (~500 lines); the
rest moved verbatim into 13 per-screen files (`DaysScreen`, `ClipsScreen`, `ClipCard`,
`StorageScreen`, `HealthScreen`, `HealthCoverage`, `HealthTrends`, `BatteryScreen`, …).

They stay in the flat `ui` package rather than the `ui/days/`, `ui/health/` sub-packages first
proposed here, matching the existing `LiveScreen`/`PlayerScreen` files and keeping the move free of
import churn. Verified as pure movement: the 4,578 code lines are identical before and after, except
39 `private` declarations now shared across files, which became `internal`.

### H4. [`INCIDENTS.md`](INCIDENTS.md) — ✅ done (written; the most valuable document in the repo)

The material already exists, scattered across project memory and commit messages. Collect it into one
file, one entry per real incident, in a fixed shape: **symptom → hypotheses ruled out → root cause →
fix (with commit) → what it changed about the design.**

The ones worth writing up:

| Date | Incident | Why it is worth writing |
|---|---|---|
| 2026-07-15 | Slow charge / RTSP reconnect storm | ~45 mA net charge; led to the flap guard |
| 2026-07-16 | Upload lag = Drive 403 quota cascade | Produced the 3-lane sync design |
| 2026-07-18 | "5 h without reporting" | **A false alarm** — an app-side re-fetch bug, not the NVR |
| 2026-07-20 | Clips split in two | The split rule itself was wrong (`9a8b916`) |
| 2026-07-27 | Camera wedged 12 h | HTTP-nudge investigated and *discarded*; wedge classifier shipped |
| 2026-08-01 | 21 h outage | Not the battery: Android throttled Termux, so Termux:Boot never ran |

Two of those entries are worth more than the other four: the one where the alarm was wrong, and the
one where the obvious fix was investigated and rejected. Keep them.

The file has kept growing since (11 entries by 2026-09-29, most recently a camera that came back at a
new IP after a DHCP reshuffle and was declared "unreachable" for 8 h).

## Next steps, in order

*(product/feature track — the hardening track above runs alongside it)*

**Recommended order from here (2026-10-22):**
1. **Detection Phases 2–3** (§1) — the noise problem is now the main thing standing between the system
   and "three alerts a day that all matter"; everything it needs is already on the phone.
2. **Mini DC UPS for camera + router** (§2) — the last cheap resilience gap; a mains cut still blinds
   the system, and with the router down the NVR phone can't even reach its own charging plug.
3. **Camera Wi-Fi** — Camara1 sits at −66…−76 dBm on 2.4 GHz channel 1; a repeater or AP near it would
   remove most of the remaining 2K drops. Hardware, not code.
4. **H2 on the app side** — ViewModel tests need interfaces/DI first; do it only when a bug makes the
   case for it.

*(Multi-camera B5 — per-camera retention + a Drive quota projection — was on this list until the
account moved to a 5 TB Drive; it is now optional, see §4.)*

### 1. On-device object detection — NO new hardware ✅ Phase 1 shipped (2026-08-20)

The phone that runs the consumer app is the "mini PC" the project already owns: a modern Android
device with an NPU, idle most of the day, and — crucially — **it already downloads every clip's
thumbnail** (`ThumbArchive.kt`, from local-archive Phase A). The classifier's input is already on the
device, for free.

**What shipped:** a TFLite EfficientDet (COCO) detector runs over that thumbnail and labels each clip
*person / vehicle / animal / none*. Inference is a few dozen ms. It **never gates recording** — the
clip is always kept — only what is *announced* and *shown*, and it fails **open** everywhere (no
model / decode error → alerts pass), so it can never silently swallow a real event.

**Why post-hoc classification loses nothing here:** the obvious objection is that Frigate detects in
real time while this runs after the clip exists. But the pipeline's end-to-end latency is already
~2 minutes from content end to visible on Drive; classifying the thumbnail adds about a second. In
practice the difference is not observable.

The Phase-1 sequencing is complete:
1. ✅ Classify + **gate notifications** ("people only" alert filter) — never suppresses recording.
2. ✅ Persist the label (`LabelStore`) + a **👤 badge** on each clip card and a **"People" filter chip**.
3. ✅ **Backfill** over the existing thumbnail archive (newest first, with a progress bar) — the
   history is now labelled retroactively, entirely on-device, no network.

⚠️ **Known build obstacle (handled):** the app builds with `gradle --offline`; adding TFLite required
**one online build** to populate the Gradle cache (the same constraint that kept Room out — hence
`CatalogStore.kt`/`LabelStore.kt` are JSON). The model itself is fetched by `download-model.sh` into
`assets/` (gitignored, not a build input; the classifier stays dormant until it's present).

**Phases 2–3 (open):** make the archive *questionable* ("show me people at night last week"), a daily
**story** ("today: 3 people, 1 vehicle, 47 dismissed as vegetation"), cropped person thumbnails, and
silent-at-night unless a person is actually there.

### 2. Mini DC UPS for the camera + router — cheap, closes the last resilience gap — ⬜ open

The intuitive move is to back up the NVR phone. That is the wrong target: **the NVR phone already has
a battery, and it is the least of the problem.** When mains power fails, the *camera* dies and the
*router* dies — so there is nothing to record and no network to carry it. The phone's battery keeps
alive the one component that has nothing left to do.

What to back up: camera (~4 W) + router (~10 W) ≈ **15 W**. That does not need a 600 VA tower UPS; a
**mini DC UPS for routers** (lithium pack with 12 V / 9 V / 5 V outputs) carries that load for hours
at a fraction of the price. Uploads pause during the outage and `cloud-sync.sh` drains the backlog on
reconnect — that path already works.

**What changed on the phone side (2026-10-21):** the NVR phone no longer depends on a fixed plug
schedule — one was found OFF, with the phone discharging, in the middle of its own charging window.
It now switches its own CozyLife plug over the LAN (`termux/phone-power.py`, run by the watchdog): on
at ≤ 35 %, off at ≥ 85 %, on if the battery can't be read. The app shows it ("NVR phone charger" card)
and pushes an alert when the plug won't answer near the switch-on point or is on with no current
reaching the phone. The gap that remains is exactly this section's: with the router down the phone
can't reach the plug, so keep a short daily "on" schedule in the plug's own app as the backstop.

### 3. Smart plug on the camera — closes the wedged-camera case — ✅ done (2026-09-26)

A Tuya plug on the camera, driven locally (`termux/camera-power.py`, no cloud): when the camera wedges
(pings, but serves no video on either channel) the NVR cuts its power and the **plug's own countdown**
restores it, so a crashed NVR can never leave the camera unpowered. Guarded by a persisted gap that
grows after six cycles in a day (it was a daily cap until 2026-12-24), and by an identity check so it never cycles a different device that took the camera's IP.
In the week of 10-14 → 10-21 it resolved all three wedges unattended. On 2026-10-22 the trigger was
tightened from 360 s to 240 s of silence (no self-clearing outage in 26 days lasted past 198 s), with
the clock starting at the last segment the camera delivered — about 3 minutes less lost per wedge.
The P2P reboot the vendor app uses was captured but can't be replayed (per-session tokens); the plug
made that whole line of work unnecessary.

### 4. Multi-camera — see [`MULTICAMERA_ARCHITECTURE.md`](plans/MULTICAMERA_ARCHITECTURE.md) — ✅ mostly done

The user owns 4 cameras; 2 have been connected (Camara2 is switched off from the app since 10-19).
Shipped: per-camera telemetry and clip names, a FIFO upload queue across cameras, the `cameras.json`
on/off switch with display names, a "did you unplug it?" prompt, per-camera health/storage/filters,
a live multi-camera grid, and automatic relocation when a camera comes back at a new IP.

**B5 (per-camera retention + Drive quota projection) is now optional.** It was written for the free
15 GB Drive, where 2K costs ~200–250 MB/day/camera and two cameras for 30 days barely fit. The account
is now on a **5 TB** Drive (~0 % used): one camera for 30 days is ~7 GB, and even four cameras for a
whole year would be ~350 GB. So on 2026-10-22 cloud retention went from 30 to **90 days**
(`CLOUD_KEEP_DAYS` in the phone's `cloud.env`; local stays 7). Per-camera retention remains a
nice-to-have, not a prerequisite for adding cameras. The **hard capacity
limits** of this phone are in [`MULTICAMERA_PLAN.md`](plans/MULTICAMERA_PLAN.md).

### 5. Mini PC / Frigate — re-evaluate in ~3 months, not now

Honest economics (Colombia, 2026): ~300,000 COP (≈70 USD) does **not** buy a new N100 mini PC (those
run 600–750k COP); it buys a used thin client or an ex-office micro PC.

**Power consumption is not the obstacle it seems.** An N100 running Frigate draws 10–20 W ≈ 14 kWh per
month ≈ **~11,000 COP/month** at ~800 COP/kWh. The cost is the box, not the electricity.

Recommendation: do step 1 first. If in three months you genuinely need real-time detection, several
simultaneous cameras, or continuous 24/7 recording, the mini PC will justify itself — and you will
know precisely why. Buying it now would be buying a solution before the problem is proven.

## The long-term vision

Today the system reports *"there was motion"* 120–180 times a day. The destination is a system that
reports **three things a day, and all three matter**:

- Not "motion detected" but **"a person approached the door at 3:14 pm"**, with the person cropped —
  not a full frame where you have to hunt for what changed.
- **Silent at night** unless someone is actually there. Insects, rain and shadows still get recorded;
  they simply never wake you.
- A daily summary that is a story, not a count: *"today: 3 people, 1 vehicle, 47 dismissed as
  vegetation."*
- An archive you can **question** — "show me people at night last week" — so it becomes the
  searchable memory of the house rather than a pile of clips.
- And it looks after itself: camera wedges → power-cycled automatically *(done)*; the phone keeps
  itself charged *(done)*; mains fails → keeps recording *(needs the UPS)*; something breaks → you
  know in minutes, not in 21 hours (see the 2026-08-01 outage).

The through-line: **the system stops reporting pixels and starts reporting events.** Everything built
so far is the right infrastructure for that. What is missing is the layer that understands what it is
looking at.
