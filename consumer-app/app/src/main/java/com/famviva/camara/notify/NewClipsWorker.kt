package com.famviva.camara.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.famviva.camara.R
import com.famviva.camara.auth.headlessDriveToken
import com.famviva.camara.data.AwayMode
import com.famviva.camara.data.AwayModeStore
import com.famviva.camara.data.BatteryHistoryStore
import com.famviva.camara.data.CameraHealth
import com.famviva.camara.data.Clip
import com.famviva.camara.data.ClipClassifier
import com.famviva.camara.data.ClipFrames
import com.famviva.camara.data.DriveClient
import com.famviva.camara.data.LabelStore
import com.famviva.camara.data.LocationProvider
import com.famviva.camara.data.OfflineStore
import com.famviva.camara.data.WidgetSummaryStore
import com.famviva.camara.data.dateKeyOf
import com.famviva.camara.data.motionIntensityLevel
import com.famviva.camara.data.passesLabelGate
import com.famviva.camara.ui.widget.CameraWidget
import androidx.glance.appwidget.updateAll
import java.util.concurrent.TimeUnit

/**
 * Polls Drive in the background and notifies if there are new clips since the last one announced.
 * Gets a UI-less token via [headlessDriveToken] (reuses the grant the user already gave).
 */
class NewClipsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val token = headlessDriveToken(applicationContext) ?: return Result.success()
        val drive = DriveClient(tokenProvider = { token }, onUnauthorized = {})
        val store = NotifyStore(applicationContext)
        val awayStore = AwayModeStore(applicationContext)
        val offline = OfflineStore(applicationContext)
        val ctx = applicationContext

        var problem = false                            // a poll that saw an issue arms a faster re-check (R3)

        // Captured for the home-screen widget summary written at the end of this poll. Null means the
        // corresponding fetch failed this run, so we keep the previous value instead of clobbering it.
        var widgetRecent: List<Clip>? = null
        var widgetHealth: List<CameraHealth>? = null

        // 1) New clips (+ auto-download them, Wi-Fi only, if the user turned that on)
        runCatching { drive.recentClips(20) }.onSuccess { recent ->
            widgetRecent = recent
            if (recent.isNotEmpty()) {
                val newest = recent.first().name       // names in descending order
                val last = store.lastNotified()
                if (last == null) {                    // first run: set the baseline, don't announce history
                    store.setLastNotified(newest)
                } else {
                    val newOnes = recent.filter { it.name > last }
                    if (newOnes.isNotEmpty()) {
                        // Auto-download FIRST (Wi-Fi only, if enabled), BEFORE classifying: the on-device
                        // multi-frame classifier reads frames from the local mp4, so downloading first
                        // means it reuses the already-downloaded copy instead of fetching its own temp —
                        // zero extra network for users with auto-download on. When it's off/metered the
                        // classifier falls back to a small temp fetch (or the thumbnail). Downloads happen
                        // regardless of Away, so this placement doesn't change what gets downloaded.
                        if (offline.shouldAutoDownloadNow()) {
                            newOnes.forEach { clip -> runCatching { offline.download(clip, token) } }
                        }

                        // Phase-1 people detection — LABELLING, run independently of any alert setting so
                        // every new clip's card can get a 👤/🚗/🐾 badge over time. When a model is on the
                        // device, sample several frames across each new clip (not just the one thumbnail
                        // frame Drive picked — the reason clips with a brief person were being missed) and
                        // persist the verdict. Falls back to the single thumbnail if the mp4 can't be read;
                        // an already-labelled clip is never reprocessed. Frame count is user-tunable.
                        val labelStore = LabelStore(ctx)
                        val classifier = ClipClassifier(ctx)
                        val frameSamples = store.detectionFrames
                        val thumbCache = HashMap<String, android.graphics.Bitmap?>()
                        if (classifier.available) {
                            newOnes.forEach { clip ->
                                val base = clip.name.removeSuffix(".mp4")
                                if (!labelStore.has(base)) {
                                    val label = ClipFrames.classifyClip(
                                        ctx, clip, token, offline, classifier, frameSamples, allowDownload = true,
                                    ) ?: thumbCache.getOrPut(clip.id) {
                                        runCatching { drive.fetchClipThumbnail(clip) }.getOrNull()
                                    }?.let { classifier.classify(it) }
                                    label?.let { labelStore.put(base, it) }
                                }
                            }
                        }

                        // Only alert on motion while Away — and not during quiet-hours (kills 3am
                        // shadow/bug spam). Still advance the baseline (so switching to Away later
                        // doesn't dump the backlog) and still auto-download regardless.
                        if (awayEffective(ctx, awayStore)) {
                            problem = true             // an intrusion while away: re-check sooner
                            if (!store.inQuietHours()) {
                                // Min-intensity gate: only clips at/above the chosen level fire an
                                // alert (they all still appear in the app). recentClips() carries no
                                // metrics, so fetch them only when a filter is active — and let a
                                // clip with unknown intensity through (fail-open).
                                val minLevel = store.minAlertLevel.minLevel
                                val alertable = if (minLevel <= AlertIntensity.ALL.minLevel) {
                                    newOnes
                                } else {
                                    val metrics = drive.recentMetrics()
                                    newOnes.filter { clip ->
                                        val lvl = motionIntensityLevel(metrics[clip.name.removeSuffix(".mp4")]?.yavgMax)
                                        lvl == null || lvl >= minLevel
                                    }
                                }
                                // People-only filter: reads the labels just persisted above (no second
                                // classify pass). Off, or no model on the device, passes everything;
                                // an unlabelled clip fails open — see passesLabelGate.
                                val alerted = if (!store.peopleOnly || !classifier.available) {
                                    alertable
                                } else {
                                    alertable.filter {
                                        passesLabelGate(labelStore.get(it.name.removeSuffix(".mp4")), peopleOnly = true)
                                    }
                                }
                                if (alerted.isNotEmpty()) {
                                    val newestClip = alerted.first()     // list stays newest-first
                                    val thumb = thumbCache[newestClip.id]
                                        ?: runCatching { drive.fetchClipThumbnail(newestClip) }.getOrNull()
                                    Notifications.notifyNewClips(
                                        ctx, alerted.size, newestClip.time, thumb,
                                        Notifications.clipRoute(newestClip.id),
                                    )
                                }
                            }
                        }
                        classifier.close()
                        store.setLastNotified(newest)
                    }
                }
            }
        }

        // 2) NVR health (status.json): recording down / not reporting / low battery — plus the sync
        //    pipeline (sync_status.json). Fetched up front so it can join the same alert/dedup path.
        val syncStatus = runCatching { drive.fetchSyncStatus() }.getOrNull()
        runCatching { drive.fetchCameraHealth() }.onSuccess { health ->
            widgetHealth = health
            // Keep live view pointed at wherever the NVR found each camera, even with the app closed.
            runCatching { com.famviva.camara.data.CameraConfigStore(ctx).followNvrHosts(health) }
            // Record battery readings even while the app is closed, so the history (and the ETA fit)
            // stays dense -- backfilling from the NVR's battery.jsonl whatever Android's deferral of
            // this poll made us miss. Deduped by the heartbeat's `updated`, so it won't double-count
            // the app's own foreground sampling.
            com.famviva.camara.data.refreshBatteryHistory(BatteryHistoryStore(ctx), drive, health)
            val now = System.currentTimeMillis() / 1000
            // A camera switched off in the app (cameras.json) raises nothing: no "no signal", no
            // "not reporting". Everything else is named by its alias ("Pasillo Interior").
            val registry = com.famviva.camara.data.CameraRegistryStore(ctx).load()
            val active = health.filter { registry.isEnabled(it.camera) }
            val cameraIssues = active.mapNotNull { h ->
                val name = registry.labelOf(h.camera)
                when {
                    // Ordered most-specific first. A wedged camera and a blind-but-recording camera
                    // are both "technically covered" by vaguer states, but the vague wording is what
                    // made these outages easy to ignore — the user can't act on "no signal", they can
                    // act on "unplug the camera" or "it's recording but detecting nothing".
                    h.cameraMoved -> ctx.getString(R.string.health_camera_moved, name)
                    h.cameraWedged -> ctx.getString(R.string.health_camera_wedged, name)
                    h.blindWhileRecording -> ctx.getString(R.string.health_detector_down, name)
                    !h.ok -> ctx.getString(R.string.health_no_signal, name)
                    h.isStale(now) -> ctx.getString(R.string.health_not_reporting, name)
                    // Lowest priority: an early warning, not a failure. Only shown when nothing more
                    // severe is already covering it -- a wedge or outage already implies the network
                    // may be why, and this would just repeat that.
                    h.netDegraded -> ctx.getString(R.string.health_net_degraded, name)
                    else -> null
                }
            }
            // Battery / disk / "can unplug" belong to the NVR PHONE, which every camera's status.json
            // repeats: judge them once, from the freshest report, instead of once per camera.
            val nvrName = ctx.getString(R.string.nvr_name)
            val phoneIssue = active.filter { !it.isStale(now) }.maxByOrNull { it.updated }?.let { h ->
                when {
                    h.lowBattery -> ctx.getString(R.string.health_low_battery, nvrName, h.battery ?: 0)
                    h.diskLow() -> ctx.getString(R.string.health_disk_low, nvrName, (h.diskFreeMb ?: 0) / 1024.0)
                    h.canUnplug -> ctx.getString(R.string.health_can_unplug, nvrName)
                    else -> null
                }
            }
            val issues = (cameraIssues + listOfNotNull(phoneIssue)).toMutableList()
            // The phone charges itself through a smart plug (charger.json). Speak up only when that
            // leaves it without power it needs -- the plug won't answer/switch near the switch-on
            // point, or it's on and no current arrives -- naming the fix instead of "low battery".
            runCatching { drive.fetchChargerStatus() }.getOrNull()?.let { c ->
                val pct = c.battery ?: 0
                when (c.alertProblem(now)) {
                    "unreachable" -> ctx.getString(R.string.health_charger_unreachable, nvrName, pct)
                    "failed" -> ctx.getString(R.string.health_charger_failed, nvrName, pct)
                    "nocurrent" -> ctx.getString(R.string.health_charger_nocurrent, nvrName)
                    else -> null
                }?.let { issues += it }
            }
            // Sync pipeline: a dead uploader also stops status.json reaching Drive (caught above as
            // "not reporting"), but an alive-but-not-uploading uploader is invisible there — recording
            // looks fine while clips never leave the phone. Alert on a stale heartbeat OR a fast lane
            // that hasn't succeeded in a while. Only when the uploader's own heartbeat is fresh do we
            // trust "not uploading", so a total outage doesn't double-fire with "not reporting".
            syncStatus?.let { s ->
                when {
                    s.isStale(now) -> ctx.getString(R.string.health_sync_down)
                    now - s.lastFastOk > SYNC_LANE_STALE_SEC -> ctx.getString(R.string.health_sync_failing)
                    else -> null
                }?.let { issues += it }
                // Drive headroom, warned at 90/95/100%. Separate from the failure above on purpose:
                // "uploads are failing" only fires once clips are ALREADY being lost, while this
                // fires while there's still room to act. Each step is its own message, so climbing
                // 90 -> 95 -> 100 changes the alert signature and re-notifies instead of staying
                // deduped behind the first warning.
                when (s.quotaStep(now)) {
                    100 -> ctx.getString(R.string.health_drive_full_100)
                    95 -> ctx.getString(R.string.health_drive_95, s.drivePct, s.driveFreeMb / 1024.0)
                    90 -> ctx.getString(R.string.health_drive_90, s.drivePct, s.driveFreeMb / 1024.0)
                    else -> null
                }?.let { issues += it }
            }
            issues.sort()
            if (issues.isNotEmpty()) problem = true
            val sig = issues.joinToString(" | ")
            val prev = store.lastHealthAlert()
            if (issues.isNotEmpty() && sig != prev) {
                Notifications.notifyHealthIssues(ctx, issues)
                store.setHealthAlert(sig)
            } else if (issues.isEmpty() && prev != null) {
                store.setHealthAlert(null)             // all good: reset so we alert again if it recurs
            }

            // "Did you unplug it?": an ENABLED camera silent for 6 h while the NVR keeps reporting gets one
            // actionable prompt per episode. Never an auto-disable (see SilentPrompt.kt).
            val silent = active.filter { com.famviva.camara.data.isSilentForPrompt(it, now) }.map { it.camera }.toSet()
            val (episodes, askNow) = com.famviva.camara.data.stepSilent(store.silentStates(), silent, now, store.silentAskSecs)
            store.setSilentStates(episodes)
            askNow.forEach { cam ->
                val hours = ((now - (episodes[cam]?.since ?: now)) / 3600).coerceAtLeast(1)
                Notifications.notifyUnplugPrompt(ctx, cam, registry.labelOf(cam), hours)
            }

            // Green-light recovery: a camera that had been DOWN (no signal / not reporting — the reboot
            // scenario the user acts on) is healthy again → tell them it's recording once more. Tracked
            // apart from the alert dedup so a battery/sync/disk advisory clearing doesn't fire it.
            // "Down" for the recovery notification includes the blind-but-recording case: from the
            // user's side that outage is identical (no videos are arriving), so its recovery is just
            // as worth announcing.
            // Per camera: announce the recovery of exactly the camera(s) that had been down and are still
            // switched on — not "the first camera", which named the wrong one with two cameras.
            val downNow = active.filter { !it.ok || it.isStale(now) || it.blindWhileRecording }.map { it.camera }.toSet()
            (store.downCameras() - downNow)
                .filter { id -> active.any { it.camera == id } }
                .forEach { id -> Notifications.notifyHealthRecovered(ctx, registry.labelOf(id)) }
            store.setDownCameras(downNow)
        }

        // 3) Persist the home-screen widget summary and refresh any placed widgets. The widget does
        //    no network work of its own — it only renders this snapshot — and stamps it with `now` so
        //    it can show its own age honestly ("hace X min") rather than passing stale data off as live.
        updateWidget(ctx, widgetRecent, widgetHealth)

        // R3: if this poll saw a problem, poll again soon (one-shot) instead of waiting the full
        // 15-min tick; cancel the follow-up once things are healthy again (back off).
        if (problem) scheduleFollowup(applicationContext) else cancelFollowup(applicationContext)
        return Result.success()
    }

    /** Merge this poll's fetches into the persisted widget summary (keeping the previous value for any
     *  fetch that failed this run), then push it to the widget. */
    private suspend fun updateWidget(ctx: Context, recent: List<Clip>?, health: List<CameraHealth>?) {
        val store = WidgetSummaryStore(ctx)
        val prev = store.read()
        val now = System.currentTimeMillis() / 1000
        val today = dateKeyOf(now)

        val cam = health?.firstOrNull()
        store.write(
            recordingOk = cam?.ok ?: prev.recordingOk,
            heartbeatUpdated = cam?.updated ?: prev.heartbeatUpdated,
            battery = cam?.battery ?: prev.battery.takeIf { it >= 0 },
            charging = cam?.charging ?: prev.charging,
            recMode = cam?.recMode ?: prev.recMode,
            todayCount = recent?.count { it.dateKey == today } ?: prev.todayCount,
            newestClipTime = recent?.firstOrNull()?.time ?: prev.newestClipTime,
            updatedEpoch = now,
        )
        // No-op if the user hasn't placed the widget; safe to always call.
        runCatching { CameraWidget().updateAll(ctx) }
    }

    /**
     * Are motion alerts enabled right now? MANUAL uses the user's toggle; AUTO compares the current
     * location against the saved home radius (Away when outside). When AUTO can't get a fix (no
     * permission / no cached location yet) it keeps the previous decision, and with no home saved it
     * assumes Away so alerts aren't silently lost.
     */
    private suspend fun awayEffective(context: Context, store: AwayModeStore): Boolean =
        when (store.mode) {
            AwayMode.MANUAL -> store.manualAway
            AwayMode.AUTO -> {
                if (!store.hasHome()) {
                    true
                } else {
                    val dist = LocationProvider.lastLocation(context)?.let { store.distanceFromHome(it) }
                    if (dist == null) store.lastAutoAway
                    else (dist > store.homeRadiusM).also { store.lastAutoAway = it }
                }
            }
        }

    companion object {
        private const val WORK_NAME = "new-clips-poll"
        private const val FOLLOWUP_NAME = "new-clips-followup"

        // The fast lane runs every ~25 s and stamps last_fast_ok on every success (an empty upload
        // still counts), so ~30 min without one means uploads are genuinely failing, not just idle.
        private const val SYNC_LANE_STALE_SEC = 1800L

        private fun connectedConstraints() =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<NewClipsWorker>(15, TimeUnit.MINUTES)
                .setConstraints(connectedConstraints())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** One-shot re-check a few minutes out, re-armed on each problematic poll (Doze may stretch
         *  it, but it still beats the 15-min periodic). Replaced each time so at most one is queued. */
        private fun scheduleFollowup(context: Context) {
            val request = OneTimeWorkRequestBuilder<NewClipsWorker>()
                .setInitialDelay(5, TimeUnit.MINUTES)
                .setConstraints(connectedConstraints())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(FOLLOWUP_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        private fun cancelFollowup(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(FOLLOWUP_NAME)
        }
    }
}
