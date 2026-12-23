# Viewer app (Android)

An Android app (Kotlin + Jetpack Compose + Media3) that lists the motion clips the NVR uploads to
Google Drive (`mt_YYYYMMDD_HHMMSS.mp4`), groups them by day, and plays each one **inside the app**
(no Drive "open with" round-trip).

The UI is available in **English and Spanish**, switchable at runtime from the top bar.

## Architecture

- **Source:** Google Drive (clips are already uploaded there by `termux/cloud-sync.sh`).
- **Auth:** Google Authorization API → OAuth access token with `drive.readonly`, plus `drive.file`
  to write its own two small files (`favorites.json`, `cameras.json`).
- **Listing:** Drive REST v3 (`files.list`, `name contains 'mt_'`); pairs each clip with its
  sibling `mt_*.jpg` thumbnail and enriches it from `metrics.csv` (exact duration, motion intensity).
- **Playback:** Media3/ExoPlayer, progressive streaming of `?alt=media` with an
  `Authorization: Bearer <token>` header (works because the NVR muxes with `+faststart`).
- **Live view:** direct RTSP to the camera over the LAN (Media3), SD ↔ HD (2K), mute, fullscreen, on
  a single reused player; a shareable in-app diagnostics log; credentials stored **encrypted**. Works
  remotely over Tailscale.
- **Snapshot:** grabs the current live frame (`PixelCopy`) and saves it to the gallery.
- **Away mode:** a Home/Away gate for **motion** alerts — manual, or automatic by location (saved
  home + radius, evaluated on the poll). Health alerts are never gated.
- **Offline & storage:** optional auto-download (off / Wi-Fi / + mobile data), a local-vs-Drive
  storage breakdown, and starrable favorites that survive batch deletes.
- **Battery:** per-camera history chart and a "lasts until" ETA.
- **Detection (on-device):** a TFLite EfficientDet (COCO) model samples several frames of each new clip
  (or its thumbnail, if the video can't be read) and labels it person / vehicle / animal / none. Drives a **👤 badge**, a **"People" list filter**, and a
  people-only **alert gate**; a "Label history" action **backfills** the archive (newest first, with a
  progress bar). Never gates recording; **fails open** (no model on the device → dormant, alerts pass).
- **Health:** reads each camera's `status.json` and surfaces the *actionable* states — camera down /
  **wedged** / **blind detector** / not reporting / recording in 360p / disk low / low battery — as
  banners and **photo** notifications; tapping a new-clip alert opens the live view. A **Salud** tab
  adds a zoomable per-service coverage timeline (1h → 30d), a **Wi-Fi signal-trend** chart, and sync
  health.
- **Localization:** UI strings live in `res/values/` (English) and `res/values-es/` (Spanish); the
  in-app switch uses AppCompat per-app locales.

Screens: **Days** → **Clips of a day** → **Player**, plus **Live**, **Salud** (health), **Away mode**,
**Storage**, **Favorites**, and **Battery**.

## Requirements

- Android Studio + JDK 17. SDK android-36 + build-tools 36.
- `compileSdk/targetSdk = 36`, `minSdk = 26`.

## Required one-time setup: Google OAuth

Without this, sign-in fails. Do it once with the Google account that **stores the clips**.

1. **Build and run the app once** (even if sign-in fails) so Android Studio creates the debug
   keystore. Then get its SHA-1:
   ```
   keytool -list -v -keystore "%USERPROFILE%\.android\debug.keystore" \
     -alias androiddebugkey -storepass android -keypass android
   ```
   Copy the `SHA1: ...` line.

2. In https://console.cloud.google.com:
   - Create (or pick) a project.
   - **APIs & Services → Library →** enable **Google Drive API**.
   - **OAuth consent screen:** type *External*, mode *Testing*. Add your email (and anyone who will
     use the app) under **Test users**. Scopes: `drive.readonly` and `drive.file`.
   - **Credentials → Create credentials → OAuth client ID → Android:**
     - Package name: `com.famviva.camara`
     - SHA-1: the one from step 1.

3. Reopen the app → sign in → consent → you'll see the days with events.

> Note: the Authorization API access token expires (~1 h). The app re-authorizes automatically on a
> 401. A **release** APK has a different SHA-1 → add it in Credentials when you distribute.

## Build

Open `consumer-app/` in Android Studio (Gradle Sync creates the wrapper and `local.properties`).
Or via CLI once the wrapper is generated:
```
gradlew :app:assembleDebug
```

## Roadmap

- Instant push (FCM) instead of the ~15-min WorkManager poll (needs a Firebase project).
- Make the archive **searchable by label** ("people at night last week") and add a daily **story**
  summary — Phases 2–3 of on-device detection.

Done since this list was written: per-camera clips, filters and live grid, OS geofencing for away mode (with the poll kept as fallback),
bottom-tab navigation, Salud screen with the coverage timeline + **Wi-Fi signal trend**, alert
intensity gating, home-screen widget, the per-day thumbnail filmstrip, and **on-device
person/vehicle/animal detection** (badge, "People" filter, people-only alerts, history backfill) —
which retired the old *"'Person' label once Frigate is in the loop"* item: no always-on host needed.

Recorded-clip capture from the live view was considered and dropped: the NVR already records exactly
the motion you'd want, so it added no value over the live snapshot.
