package com.famviva.camara

import com.famviva.camara.data.CameraEntry
import com.famviva.camara.data.CameraRegistry
import com.famviva.camara.data.CameraRegistryStore
import com.famviva.camara.data.reconcileRegistry

import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.famviva.camara.data.AutoDownloadMode
import com.famviva.camara.data.BatteryHistoryStore
import com.famviva.camara.data.BatterySample
import com.famviva.camara.data.CameraHealth
import com.famviva.camara.data.CatalogStore
import com.famviva.camara.data.Clip
import com.famviva.camara.data.ClipListCache
import com.famviva.camara.data.ClipRecord
import com.famviva.camara.data.ClipState
import com.famviva.camara.data.DriveClient
import com.famviva.camara.data.FavoritesStore
import com.famviva.camara.data.OfflineStore
import com.famviva.camara.data.SeenStore
import com.famviva.camara.data.ThumbArchive
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quick date-range filter on the Days screen. */
enum class DateFilter(@StringRes val labelRes: Int) {
    ALL(R.string.filter_all),
    TODAY(R.string.filter_today),
    YESTERDAY(R.string.filter_yesterday),
    WEEK(R.string.filter_week),
}

class MainViewModel(
    private val drive: DriveClient,
    private val seen: SeenStore,
    private val offline: OfflineStore,
    private val cache: ClipListCache,
    private val battery: BatteryHistoryStore,
    private val favorites: FavoritesStore,
    private val catalogStore: CatalogStore,
    private val thumbs: ThumbArchive,
    private val registryStore: CameraRegistryStore,
    private val tokenProvider: suspend () -> String,
    /** Live view follows each camera's address as the NVR reports it (CameraConfigStore.followNvrHosts). */
    private val followHosts: (List<CameraHealth>) -> Unit = {},
) : ViewModel() {

    // Seeded from the cache so Days/Clips show something immediately on a cold start, before (or
    // even without) a successful Drive round-trip.
    var clips by mutableStateOf<List<Clip>>(cache.load())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var loadedOnce by mutableStateOf(false)
        private set
    // Epoch (s) of the last *successful* load. Drives the freshness line and gates the health
    // "not reporting" alarm: only data fetched recently may be judged against the current clock
    // (a load from hours ago must not compute a false "sin reportar" against now — the real bug).
    var lastLoadOk by mutableStateOf(0L)
        private set
    var dateFilter by mutableStateOf(DateFilter.ALL)
        private set
    var seenIds by mutableStateOf(seen.all())
        private set
    var cameraHealth by mutableStateOf<List<CameraHealth>>(emptyList())
        private set
    var autoDownloadMode by mutableStateOf(offline.autoDownloadMode)
        private set
    var favoriteIds by mutableStateOf(favorites.all())
        private set

    // The persistent local catalog: the UNION of Drive, the local archive and metadata-only history.
    // Seeded from disk so the History view shows the whole timeline immediately on a cold start, then
    // rebuilt on each successful load (see [load]).
    var catalog by mutableStateOf<List<ClipRecord>>(catalogStore.load())
        private set

    /** The camera registry (cameras.json): per-camera enabled switch + display alias. Seeded from the
     *  local cache so labels and switches work before (or without) a Drive round-trip. */
    var registry by mutableStateOf(registryStore.load())
        private set

    /** The alias ("Pasillo Interior") when set, else the camera id ("Camara1"). */
    fun displayName(id: String): String = registry.labelOf(id)

    fun isCameraEnabled(id: String?): Boolean = registry.isEnabled(id)

    /** Every camera the app knows about: reported by the NVR, listed in the registry, or [extra]
     *  (e.g. set up for live view). The NVR owns existence; this is only what the app has heard of. */
    fun knownCameraIds(extra: List<String> = emptyList()): List<String> =
        (cameraHealth.map { it.camera } + registry.cameras.keys + extra).distinct().sorted()

    /** The camera the app is filtered by (null = "All", the default); remembered across launches. */
    var cameraFilter by mutableStateOf(registryStore.viewFilter)
        private set

    fun filterByCamera(id: String?) {
        cameraFilter = id
        registryStore.viewFilter = id
    }

    /** The filter in effect: a remembered camera that is no longer known falls back to "All". */
    val effectiveCameraFilter: String? get() = cameraFilter?.takeIf { it in knownCameraIds() }

    /** Does an item of [camera] pass the camera filter? An item whose camera is unknown (e.g. a very
     *  old favorite whose Drive original is gone) passes every filter: history is never hidden for
     *  lack of metadata. */
    fun passesCameraFilter(camera: String?): Boolean {
        val sel = effectiveCameraFilter ?: return true
        return camera == null || camera == sel
    }

    fun setCameraEnabled(id: String, enabled: Boolean) = editRegistry(id) { it.copy(enabled = enabled) }

    fun setCameraLabel(id: String, label: String) =
        editRegistry(id) { it.copy(label = label.trim().ifEmpty { null }) }

    private fun editRegistry(id: String, change: (CameraEntry) -> CameraEntry) {
        registry = registry.edit(id, System.currentTimeMillis() / 1000, change)
        registryStore.save(registry, pendingUpload = true)
        pushRegistry()
    }

    /** Publishes the registry for the NVR; the local edit stays "pending" until Drive confirms it. */
    private fun pushRegistry() {
        val snapshot = registry
        viewModelScope.launch {
            val ok = runCatching { drive.uploadCameraRegistry(snapshot.toJson()) }.getOrDefault(false)
            if (ok && snapshot == registry) registryStore.save(snapshot, pendingUpload = false)
        }
    }

    /** On each load: adopt Drive's registry (another device may have edited it), unless a local edit
     *  newer than it is still waiting to be uploaded — then retry that upload instead. */
    private suspend fun syncRegistry() {
        // The store is the local truth: the notification's [Disable] writes it while the app may be open.
        registryStore.load().let { if (it.updated > registry.updated) registry = it }
        val remote = CameraRegistry.parse(runCatching { drive.fetchCameraRegistry() }.getOrNull())
        val (keep, push) = reconcileRegistry(registry, remote, registryStore.pendingUpload)
        if (keep != registry) registry = keep
        if (push) pushRegistry() else registryStore.save(keep, pendingUpload = false)
    }

    /** True once clips from more than one camera exist. Only then does each clip carry a camera tag,
     *  so a single-camera install looks exactly as before (multi-camera F1). */
    val multiCamera: Boolean by derivedStateOf { clips.mapNotNullTo(HashSet()) { it.camera }.size > 1 }

    // Bumped on every download/delete so Compose recomposes reads of offline state below — the
    // filesystem itself isn't observable, so this is the invalidation signal.
    private var offlineVersion by mutableStateOf(0)

    // Same invalidation trick for the battery history file (bumped after each recorded sample).
    private var batteryVersion by mutableStateOf(0)

    /** That camera's recorded battery time series, oldest first (for the battery graph). */
    fun batterySamples(camera: String): List<BatterySample> { batteryVersion; return battery.samples(camera) }

    fun selectDateFilter(f: DateFilter) { dateFilter = f }

    fun isDownloaded(clip: Clip): Boolean { offlineVersion; return offline.isDownloaded(clip) }

    /** Local file to play from if it's already downloaded, or null to fall back to streaming. */
    fun localFileOrNull(clip: Clip): File? { offlineVersion; return offline.localFile(clip).takeIf { it.exists() && it.length() > 0L } }

    fun offlineTotalBytes(): Long { offlineVersion; return offline.totalSizeBytes() }

    /** Total bytes stored on Drive across every clip (the full cloud footprint). */
    fun driveTotalBytes(): Long = clips.filter { passesCameraFilter(it.camera) }.sumOf { it.sizeBytes }

    /** Average "recording ended -> visible on Drive" latency across clips that have both timestamps —
     *  the "how long until footage is safe in the cloud" margin. Null if no clip has the data yet.
     *  (The per-day view computes its own average straight from that day's clips.) */
    fun avgUploadDelaySeconds(): Long? {
        val delays = clips.mapNotNull { it.uploadDelaySeconds }
        return if (delays.isEmpty()) null else delays.sum() / delays.size
    }

    fun isFavorite(clip: Clip): Boolean = clip.id in favoriteIds

    /** Every starred clip, most recent first — sourced from persisted favorite metadata so purged
     *  clips still appear, but preferring the live Drive clip when it still exists (fresher data). */
    fun favoriteClips(): List<Clip> {
        val live = clips.associateBy { it.id }
        return favorites.favorites()
            .map { stored -> live[stored.id] ?: stored }
            .filter { passesCameraFilter(it.camera) }
            .sortedByDescending { it.name }
    }

    /** Toggles a clip's favorite star and republishes the Drive marker so the NVR keeps the starred
     *  clip's Drive original past its 30-day purge. Favorites are also protected from in-app batch
     *  deletes (that predates this). */
    fun toggleFavorite(clip: Clip) {
        favorites.toggle(clip)
        favoriteIds = favorites.all()
        syncFavoritesToDrive()
    }

    /** Publishes the favorites marker (favorites.json) to Drive for the NVR to honour. Best-effort. */
    private fun syncFavoritesToDrive() {
        viewModelScope.launch { runCatching { drive.uploadFavorites(favorites.favoriteNames()) } }
    }

    /** Drive footprint per day (every clip's size), most recent day first, empty days omitted.
     *  Unlike [offlineSizeByDay] this counts the cloud originals, not the local cache. */
    fun driveSizeByDay(): List<Pair<String, Long>> =
        allClipsGroupedByDay()
            .map { (day, dayClips) -> day to dayClips.sumOf { it.sizeBytes } }
            .filter { it.second > 0 }

    /** Offline (downloaded) bytes per day, most recent first, days with nothing cached omitted.
     *  Deliberately independent of [dateFilter] (a Days-screen-only concern): the Storage screen
     *  must always account for every offline byte it might delete, not just whatever the Days
     *  screen's filter happens to be showing at the time. */
    fun offlineSizeByDay(): List<Pair<String, Long>> {
        offlineVersion
        return allClipsGroupedByDay()
            .map { (day, dayClips) -> day to dayClips.filter { offline.isDownloaded(it) }.sumOf { it.sizeBytes } }
            .filter { it.second > 0 }
    }

    /** Removes the offline (device-only) copies for that day; the Drive originals are untouched.
     *  Favorites (starred) are kept — batch deletes never touch them. */
    fun deleteOfflineDay(dateKey: String) {
        clipsOf(dateKey).forEach { if (offline.isDownloaded(it) && !isFavorite(it)) offline.delete(it) }
        offlineVersion++
    }

    /** Removes a single clip's offline copy; the Drive original is untouched. An explicit per-clip
     *  action, so it deletes even a favorite (only *batch* deletes protect favorites). */
    fun deleteOfflineCopy(clip: Clip) {
        offline.delete(clip)
        offlineVersion++
    }

    /** Frees all offline copies (device only) except favorites; the Drive originals are untouched. */
    fun deleteAllOffline() {
        clips.forEach { if (offline.isDownloaded(it) && !isFavorite(it)) offline.delete(it) }
        offlineVersion++
    }

    fun selectAutoDownloadMode(mode: AutoDownloadMode) {
        offline.autoDownloadMode = mode
        autoDownloadMode = mode
        if (mode != AutoDownloadMode.OFF) downloadTodaysClips()
    }

    /** Auto-download is forward-looking, not a backfill of the whole history: bounded to today's
     *  clips (grows through the day as new ones land) and to the current network policy, so turning
     *  it on can't kick off downloading weeks of footage (or burn mobile data unless the user opted
     *  into the Wi-Fi + data mode). */
    private fun downloadTodaysClips() {
        if (!offline.shouldAutoDownloadNow()) return
        val today = LocalDate.now()
        val pending = clips.filter { it.localDate == today && !offline.isDownloaded(it) }
        if (pending.isEmpty()) return
        viewModelScope.launch {
            val token = runCatching { tokenProvider() }.getOrNull() ?: return@launch
            pending.forEach { clip ->
                if (runCatching { offline.download(clip, token) }.getOrDefault(false)) offlineVersion++
            }
        }
    }

    /** True while the last successful load is recent enough that its status.json data may be judged
     *  against the current clock (older than this we show a neutral "not refreshed" state instead of
     *  a possibly-false "not reporting" alarm). */
    fun isDataFresh(nowSec: Long): Boolean = lastLoadOk > 0 && nowSec - lastLoadOk <= DATA_FRESH_MAX_AGE_SEC

    /** Seconds since the last successful load, or null if none has succeeded yet. */
    fun dataAgeSeconds(nowSec: Long): Long? = if (lastLoadOk <= 0) null else (nowSec - lastLoadOk).coerceAtLeast(0)

    /** Whether returning to the foreground should auto-refresh: something loaded before, nothing is
     *  in flight, and the last good load is stale enough to be worth refetching. */
    fun shouldResumeRefresh(nowSec: Long): Boolean =
        loadedOnce && !loading && nowSec - lastLoadOk > RESUME_REFRESH_AFTER_SEC

    fun isNew(clip: Clip): Boolean = clip.id !in seenIds

    fun markSeen(id: String) {
        if (id in seenIds) return
        seen.markSeen(id)
        seenIds = seen.all()
    }

    /** How many clips from that day are still unseen. */
    fun newCountOf(dateKey: String): Int = clipsOf(dateKey).count { isNew(it) }

    fun load() {
        if (loading) return
        viewModelScope.launch {
            loading = true
            error = null
            try {
                clips = drive.listClips()
                cache.save(clips)
                // Backfill any id-only favorites (migrated / starred before we stored metadata) from
                // this fresh listing, then republish the marker so the NVR's purge honours them.
                favorites.backfill(clips)
                favoriteIds = favorites.all()
                syncFavoritesToDrive()
                cameraHealth = runCatching { drive.fetchCameraHealth() }.getOrDefault(emptyList())
                val health = cameraHealth
                withContext(Dispatchers.IO) { runCatching { followHosts(health) } }
                syncRegistry()
                recordBatterySamples()
                refreshCatalog()
                loadedOnce = true
                lastLoadOk = System.currentTimeMillis() / 1000
                if (autoDownloadMode != AutoDownloadMode.OFF) downloadTodaysClips()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    /** Rebuilds the local catalog from the fresh Drive listing + the full (permanent) metrics.csv,
     *  merged with the local archive / thumbnail archive / favorites, persists it, then kicks off a
     *  background thumbnail archive so the history stays visual after Drive purges the jpg. */
    private suspend fun refreshCatalog() {
        val metricRows = runCatching { drive.fetchAllMetrics() }.getOrDefault(emptyMap())
        // Off the main thread: the merge stats a local file for EVERY catalog record (thousands with two
        // cameras) and the save rewrites the whole JSON — on Main that froze the UI past the 5 s ANR
        // limit (2026-09-27, main thread in OfflineStore.downloadedPathForName -> File.length).
        val snapshot = clips
        val merged = withContext(Dispatchers.IO) {
            CatalogStore.merge(snapshot, metricRows, offline, favorites, thumbs).also { catalogStore.save(it) }
        }
        catalog = merged
        archiveThumbnails(merged)
    }

    /** Backfills the local thumbnail archive for clips still on Drive (the only place their jpg can
     *  come from) — Wi-Fi only (~106 KB each adds up), sequentially and capped per load so a first
     *  run over the whole Drive window trickles in over a few opens instead of one big burst. The
     *  history still shows the live Drive preview meanwhile, so this is purely for post-purge survival. */
    private fun archiveThumbnails(records: List<ClipRecord>) {
        if (!offline.isOnUnmeteredNetwork()) return
        val pending = records
            .filter { it.onDrive && it.thumbFileId != null && it.thumbLocalPath == null }
            .take(MAX_THUMB_ARCHIVE_PER_LOAD)
        if (pending.isEmpty()) return
        viewModelScope.launch {
            val token = runCatching { tokenProvider() }.getOrNull() ?: return@launch
            var any = false
            pending.forEach { r ->
                if (runCatching { thumbs.archive(r.name, r.thumbFileId!!, token) }.getOrDefault(false)) any = true
            }
            if (any) {
                // Point the in-memory catalog at the freshly-archived local jpgs and re-persist.
                catalog = catalog.map { it.copy(thumbLocalPath = thumbs.localPathOrNull(it.name)) }
                catalogStore.save(catalog)
            }
        }
    }

    /** Every catalog day (YYYYMMDD) -> that day's records, most recent first. The whole timeline,
     *  including metadata-only entries whose video is gone everywhere. */
    fun catalogByDay(): List<Pair<String, List<ClipRecord>>> =
        catalog.filter { it.dateKey != null && passesCameraFilter(it.camera) }
            .groupBy { it.dateKey!! }
            .toSortedMap(compareByDescending { it })
            .map { it.key to it.value.sortedByDescending { r -> r.name } }

    /** How many catalog entries are metadata-only (video gone everywhere) — for the History header. */
    fun catalogMetadataOnlyCount(): Int = catalog.count { it.state == ClipState.METADATA_ONLY }

    /** On-device footprint of the archived thumbnails (the History tier's storage cost). */
    fun thumbArchiveBytes(): Long = thumbs.totalSizeBytes()

    /** Persist a battery point for each reporting camera (deduped by heartbeat timestamp), backfilling
     *  the heartbeats the app missed from the NVR's battery.jsonl first. */
    private suspend fun recordBatterySamples() {
        val health = cameraHealth
        withContext(Dispatchers.IO) { com.famviva.camara.data.refreshBatteryHistory(battery, drive, health) }
        batteryVersion++
    }

    private fun passesDateFilter(clip: Clip): Boolean {
        val d = clip.localDate ?: return dateFilter == DateFilter.ALL
        val today = LocalDate.now()
        return when (dateFilter) {
            DateFilter.ALL -> true
            DateFilter.TODAY -> d == today
            DateFilter.YESTERDAY -> d == today.minusDays(1)
            DateFilter.WEEK -> !d.isBefore(today.minusDays(6))
        }
    }

    /** Every clip that has a day, grouped and sorted most-recent-first — unfiltered by [dateFilter]. */
    private fun allClipsGroupedByDay(): List<Pair<String, List<Clip>>> =
        clips.filter { it.dateKey != null && passesCameraFilter(it.camera) }
            .groupBy { it.dateKey!! }
            .toSortedMap(compareByDescending { it })
            .map { it.key to it.value }

    /** Days (YYYYMMDD) -> that day's clips, with [dateFilter] applied, most recent first. */
    fun clipsByDay(): List<Pair<String, List<Clip>>> =
        allClipsGroupedByDay()
            .map { (day, dayClips) -> day to dayClips.filter { passesDateFilter(it) } }
            .filter { it.second.isNotEmpty() }

    fun clipsOf(dateKey: String): List<Clip> =
        clips.filter { it.dateKey == dateKey && passesCameraFilter(it.camera) }

    fun find(id: String): Clip? =
        clips.firstOrNull { it.id == id }
            ?: favoriteClips().firstOrNull { it.id == id }
            // Fallback to the catalog so a locally-archived clip Drive has already purged is still
            // playable from the History view (there's no live Clip for it). Matched by Drive id or by
            // base name (History passes driveFileId ?: name); synthesized into a Clip whose local file
            // the player picks up via [localFileOrNull].
            ?: catalog.firstOrNull { it.driveFileId == id || it.name == id }?.let { clipFromRecord(it) }

    /** A playable [Clip] synthesized from a catalog [ClipRecord]. The id is the Drive id when the clip
     *  is still up there (so streaming works), else the base name; the name carries the `.mp4` so the
     *  offline lookup resolves the archived local file. */
    private fun clipFromRecord(r: ClipRecord): Clip = Clip(
        id = r.driveFileId ?: r.name,
        name = if (r.name.endsWith(".mp4")) r.name else "${r.name}.mp4",
        sizeBytes = r.sizeBytes,
        thumbFileId = r.thumbFileId,
        yavgMax = r.yavgMax,
        framesMov = r.framesMov,
        durationSec = r.durationSec,
    )

    /** Bytes of full video currently archived on the device (the heavy tier's footprint). */
    fun localVideoBytes(): Long { offlineVersion; return offline.totalSizeBytes() }

    /** Average clip bytes per day across the days on Drive — the recording rate, for the archive
     *  "N days ≈ X GB" projection. Null until there's a listing to measure. */
    fun avgClipBytesPerDay(): Long? {
        val byDay = clips.filter { it.dateKey != null }.groupBy { it.dateKey!! }
        if (byDay.isEmpty()) return null
        return byDay.values.sumOf { day -> day.sumOf { it.sizeBytes } } / byDay.size
    }

    companion object {
        /** On resume, refetch only if the last good load is older than this (avoids hammering Drive
         *  on every quick app switch, but still refreshes stale in-memory data). */
        const val RESUME_REFRESH_AFTER_SEC = 60L

        /** Health data older than this is treated as "not refreshed" rather than judged live. */
        const val DATA_FRESH_MAX_AGE_SEC = 300L

        /** Cap on thumbnails archived per load, so a first run over the whole Drive window trickles
         *  in over a few opens instead of firing thousands of downloads at once. */
        const val MAX_THUMB_ARCHIVE_PER_LOAD = 300
    }

    class Factory(
        private val drive: DriveClient,
        private val seen: SeenStore,
        private val offline: OfflineStore,
        private val cache: ClipListCache,
        private val battery: BatteryHistoryStore,
        private val favorites: FavoritesStore,
        private val catalogStore: CatalogStore,
        private val thumbs: ThumbArchive,
        private val registryStore: CameraRegistryStore,
        private val tokenProvider: suspend () -> String,
        private val followHosts: (List<CameraHealth>) -> Unit = {},
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(drive, seen, offline, cache, battery, favorites, catalogStore, thumbs, registryStore, tokenProvider, followHosts) as T
    }
}
