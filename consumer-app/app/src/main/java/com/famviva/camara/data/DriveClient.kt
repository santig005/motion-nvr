package com.famviva.camara.data

import com.famviva.camara.auth.UnauthorizedException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Instant
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Access to the Google Drive REST API v3: read (list/stream clips, read status/metrics) plus a
 * single small write — the `favorites.json` marker ([uploadFavorites]) the NVR reads to keep
 * starred clips past its retention purge.
 * [tokenProvider] yields an OAuth access token (drive.readonly + drive.file); [onUnauthorized] is
 * called on a 401 to invalidate the cached token.
 */
class DriveClient(
    private val tokenProvider: suspend () -> String,
    private val onUnauthorized: () -> Unit,
) {
    private val http = OkHttpClient()

    /**
     * Lists the motion clips (mp4 "mt_") and pairs each with its own thumbnail (mt_*.jpg the NVR
     * uploads next to the video), matching by base name.
     */
    suspend fun listClips(): List<Clip> = withContext(Dispatchers.IO) {
        val clips = mutableListOf<Clip>()           // the mp4 files
        val thumbs = HashMap<String, String>()      // base name (no extension) -> jpg id
        val parentOf = HashMap<String, String>()    // mp4 id -> its (day) folder id, to resolve the camera
        var pageToken: String? = null
        do {
            val token = tokenProvider()
            val urlBuilder = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
                .addQueryParameter(
                    "q",
                    "name contains 'mt_' and (mimeType = 'video/mp4' or mimeType = 'image/jpeg') and trashed = false",
                )
                .addQueryParameter("orderBy", "name desc")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter(
                    "fields",
                    "nextPageToken, files(id, name, size, mimeType, parents, thumbnailLink, createdTime, modifiedTime, videoMediaMetadata(durationMillis))",
                )
                .addQueryParameter("spaces", "drive")
            pageToken?.let { urlBuilder.addQueryParameter("pageToken", it) }

            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (resp.code == 401) { onUnauthorized(); throw UnauthorizedException("Token rejected by Drive") }
                if (!resp.isSuccessful) error("Drive API ${resp.code}: ${resp.body?.string()?.take(200)}")
                val json = JSONObject(resp.body?.string() ?: "{}")
                val files = json.optJSONArray("files")
                if (files != null) {
                    for (i in 0 until files.length()) {
                        val f = files.getJSONObject(i)
                        val name = f.getString("name")
                        if (name.endsWith(".jpg", ignoreCase = true)) {
                            thumbs[name.removeSuffix(".jpg").removeSuffix(".JPG")] = f.getString("id")
                        } else if (f.optString("mimeType") == "video/mp4") {
                            val durMs = f.optJSONObject("videoMediaMetadata")
                                ?.optString("durationMillis")?.toLongOrNull()
                            // modifiedTime == the local file mtime rclone preserved (= recording
                            // finished); createdTime == server-assigned upload time. The gap is the
                            // real "recording done -> visible on Drive" latency. See project memory.
                            val modified = f.optString("modifiedTime").ifBlank { null }
                                ?.let { runCatching { Instant.parse(it) }.getOrNull() }
                            val created = f.optString("createdTime").ifBlank { null }
                                ?.let { runCatching { Instant.parse(it) }.getOrNull() }
                            f.optJSONArray("parents")?.optString(0)?.ifBlank { null }
                                ?.let { parentOf[f.getString("id")] = it }
                            clips += Clip(
                                id = f.getString("id"),
                                name = name,
                                sizeBytes = f.optString("size", "0").toLongOrNull() ?: 0L,
                                durationMillis = durMs,
                                thumbnailLink = f.optString("thumbnailLink").ifBlank { null },
                                driveModifiedTime = modified,
                                driveCreatedTime = created,
                            )
                        }
                    }
                }
                pageToken = json.optString("nextPageToken").ifBlank { null }
            }
        } while (pageToken != null)

        // One extra listing resolves every clip's camera from its folder chain. Fail-open: without it
        // clips are simply camera-less, exactly as before multi-camera.
        val folders = runCatching { fetchFolders(tokenProvider()) }.getOrDefault(emptyMap())
        val metrics = runCatching { fetchMetrics(tokenProvider(), folders) }.getOrDefault(emptyMap())

        clips
            .map { c ->
                val base = c.name.removeSuffix(".mp4")
                val m = metrics[base]
                c.copy(
                    camera = cameraOfFolder(parentOf[c.id], folders),
                    thumbFileId = thumbs[base],
                    yavgMax = m?.yavgMax,
                    framesMov = m?.framesMov,
                    durationSec = m?.durSec,
                )
            }
            .sortedByDescending { it.name }   // most recent first
    }

    /** Lightweight query: the most recent mp4 clips (id + name + size only, no thumbnails/metrics).
     *  For the background poll: new-clip notifications and auto-download both just need enough to
     *  compare names and, for downloads, build the streaming URL from the id. */
    suspend fun recentClips(limit: Int = 20): List<Clip> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val url = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name contains 'mt_' and mimeType = 'video/mp4' and trashed = false")
            .addQueryParameter("orderBy", "name desc")
            .addQueryParameter("pageSize", limit.toString())
            .addQueryParameter("fields", "files(id, name, size)")
            .build()
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 401) { onUnauthorized(); throw UnauthorizedException("Token rejected by Drive") }
            if (!resp.isSuccessful) error("Drive API ${resp.code}")
            val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                ?: return@withContext emptyList()
            (0 until files.length()).map { i ->
                val f = files.getJSONObject(i)
                Clip(id = f.getString("id"), name = f.getString("name"), sizeBytes = f.optString("size", "0").toLongOrNull() ?: 0L)
            }
        }
    }

    /**
     * Publishes the favorited clip basenames to a small `favorites.json` at the Drive root, so the
     * NVR's cloud-sync can exclude them from its 30-day purge (keeping the Drive original of a
     * starred clip). Best-effort — returns false on any failure.
     */
    suspend fun uploadFavorites(names: List<String>): Boolean =
        uploadRootJson("favorites.json", JSONObject().put("favorites", JSONArray(names)).toString())

    /** Publishes the camera registry (`cameras.json`: enabled + label per camera). The NVR's watchdog
     *  reads it to start/stop each camera; see [CameraRegistry]. Best-effort — false on any failure. */
    suspend fun uploadCameraRegistry(json: String): Boolean = uploadRootJson("cameras.json", json)

    /** The registry as last published, or null when there is none yet / on any failure. */
    suspend fun fetchCameraRegistry(): String? = fetchRootJson("cameras.json")

    /** Id of an app-written file at the Drive root (with drive.file the listing only returns files
     *  this app created), or null. */
    private fun findRootJson(name: String, token: String): String? {
        val findUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = '$name' and trashed = false")
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id)")
            .build()
        http.newCall(Request.Builder().url(findUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (resp.code == 401) { onUnauthorized(); throw UnauthorizedException("Token rejected by Drive") }
                if (!resp.isSuccessful) return null
                return JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?.takeIf { it.length() > 0 }?.getJSONObject(0)?.getString("id")
            }
    }

    private suspend fun fetchRootJson(name: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val token = tokenProvider()
            val id = findRootJson(name, token) ?: return@runCatching null
            http.newCall(
                Request.Builder().url("https://www.googleapis.com/drive/v3/files/$id?alt=media")
                    .header("Authorization", "Bearer $token").get().build(),
            ).execute().use { resp -> if (resp.isSuccessful) resp.body?.string() else null }
        }.getOrNull()
    }

    /** Writes [body] to the app's own `name` at the Drive root: creates the file on first use, then
     *  rewrites it in place (media PATCH). Best-effort — returns false on any failure. */
    private suspend fun uploadRootJson(name: String, body: String): Boolean = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val jsonType = "application/json".toMediaType()
        var fileId: String? = findRootJson(name, token)

        // Create the metadata-only file first if it's missing, then upload the content via media PATCH.
        if (fileId == null) {
            val meta = JSONObject().put("name", name).put("mimeType", "application/json")
            http.newCall(
                Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files")
                    .header("Authorization", "Bearer $token")
                    .post(meta.toString().toRequestBody(jsonType))
                    .build(),
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                fileId = JSONObject(resp.body?.string() ?: "{}").optString("id").ifBlank { null }
            }
        }
        val id = fileId ?: return@withContext false
        http.newCall(
            Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media")
                .header("Authorization", "Bearer $token")
                .patch(body.toRequestBody(jsonType))
                .build(),
        ).execute().use { resp -> resp.isSuccessful }
    }

    /** Downloads the NVR's own preview jpg (the `mt_*.jpg` sibling written next to the clip) and
     *  decodes it to a bitmap, for a rich (BigPicture) new-clip notification. Two light calls
     *  (locate + fetch); returns null if there's no sibling or anything fails. */
    suspend fun fetchClipThumbnail(clip: Clip): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        val base = clip.name.removeSuffix(".mp4")
        val token = tokenProvider()
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = '$base.jpg' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "1")
            .build()
        val id = http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?.optJSONObject(0)?.optString("id")?.ifBlank { null }
            } ?: return@withContext null
        val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
        http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val bytes = resp.body?.bytes() ?: return@withContext null
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
    }

    /** Reads the status.json files across the tree and returns each camera's health. */
    suspend fun fetchCameraHealth(): List<CameraHealth> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = 'status.json' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "100")
            .build()
        val ids = mutableListOf<String>()
        http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?: return@withContext emptyList()
                for (i in 0 until files.length()) ids += files.getJSONObject(i).getString("id")
            }
        val out = mutableListOf<CameraHealth>()
        for (id in ids) {
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
            http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    runCatching {
                        val j = JSONObject(resp.body?.string() ?: "{}")
                        out += CameraHealth(
                            camera = j.optString("camera", "cam"),
                            disabled = j.optBoolean("disabled", false),
                            ok = j.optBoolean("recording_ok", j.optBoolean("ok", true)),
                            updated = j.optLong("updated", 0L),
                            battery = if (j.has("battery")) j.optInt("battery") else null,
                            charging = if (j.has("charging")) j.optBoolean("charging") else null,
                            dischargePctPerHour = if (j.has("discharge_pct_per_h")) j.optDouble("discharge_pct_per_h") else null,
                            etaMinutes = if (j.has("eta_minutes")) j.optInt("eta_minutes") else null,
                            recMode = if (j.has("rec_mode")) j.optString("rec_mode") else null,
                            rec2kDropsLastHour = if (j.has("rec_2k_drops_1h")) j.optInt("rec_2k_drops_1h") else null,
                            diskFreeMb = if (j.has("disk_free_mb")) j.optInt("disk_free_mb") else null,
                            batteryUnknown = j.optBoolean("battery_unknown", false),
                            detectorOk = if (j.has("detector_ok")) j.optBoolean("detector_ok") else null,
                            detectorDownSince = if (j.has("detector_down_since")) j.optLong("detector_down_since") else null,
                            cameraWedged = j.optBoolean("camera_wedged", false),
                            wedgedSince = if (j.has("wedged_since")) j.optLong("wedged_since") else null,
                            rssi = if (j.has("rssi")) j.optInt("rssi") else null,
                            wifiFreqMhz = if (j.has("wifi_freq_mhz")) j.optInt("wifi_freq_mhz") else null,
                            linkLossPct = if (j.has("link_loss_pct")) j.optInt("link_loss_pct") else null,
                            linkMedMs = if (j.has("link_med_ms")) j.optInt("link_med_ms") else null,
                            linkP90Ms = if (j.has("link_p90_ms")) j.optInt("link_p90_ms") else null,
                            canUnplug = j.optBoolean("can_unplug", false),
                            camHost = j.optString("cam_host", "").takeIf { it.isNotBlank() },
                            cameraMoved = j.optBoolean("camera_moved", false),
                            netDegraded = j.optBoolean("net_degraded", false),
                            netDegradedSince = if (j.has("net_degraded_since")) j.optLong("net_degraded_since") else null,
                        )
                    }
                }
        }
        out
    }

    /** Reads the NVR's events.jsonl outage log(s) and returns every parseable line, merged across
     *  files. Absent file / 404 / any failure yields an empty list (the screen shows a "no data yet"
     *  state). Parsed defensively line-by-line so one bad line never drops the rest. */
    suspend fun fetchOutageEvents(): List<OutageEvent> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = 'events.jsonl' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "100")
            .build()
        val ids = mutableListOf<String>()
        http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?: return@withContext emptyList()
                for (i in 0 until files.length()) ids += files.getJSONObject(i).getString("id")
            }
        val events = mutableListOf<OutageEvent>()
        for (id in ids) {
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
            http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    resp.body?.string()?.lineSequence()?.forEach { line ->
                        parseOutageLine(line)?.let { events += it }
                    }
                }
        }
        events
    }

    /** Reads the NVR's daily_health.jsonl rollup(s) (one line per day per camera) for the 30-day
     *  horizon of the service timeline. Merged across files, parsed defensively line-by-line. Absent
     *  file / 404 / any failure yields an empty list (the 30d tab then shows the honest "not yet
     *  available" note while the NVR side ships in parallel). */
    suspend fun fetchDailyHealth(): List<DailyHealth> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = 'daily_health.jsonl' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "100")
            .build()
        val ids = mutableListOf<String>()
        http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?: return@withContext emptyList()
                for (i in 0 until files.length()) ids += files.getJSONObject(i).getString("id")
            }
        val days = mutableListOf<DailyHealth>()
        for (id in ids) {
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
            http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    resp.body?.string()?.lineSequence()?.forEach { line ->
                        parseDailyHealthLine(line)?.let { days += it }
                    }
                }
        }
        days
    }

    /** Reads the NVR's wifi.jsonl (a dense Wi-Fi RF sample every ~2 min) for the signal trend chart.
     *  Merged across files, parsed defensively line-by-line. Absent file / 404 / any failure yields an
     *  empty list (the chart then shows its own "no data yet" note). */
    suspend fun fetchWifiSamples(): List<WifiSample> =
        fetchJsonlLines("wifi.jsonl").mapNotNull(::parseWifiLine).sortedBy { it.ts }

    /** Reads every camera's battery.jsonl (one reading per ~20-min NVR heartbeat) as (camera, sample),
     *  oldest first. The app merges it into its own history so readings it never fetched live (Android
     *  defers background polls by hours) still reach the graph. Empty on absence / any failure. */
    suspend fun fetchBatterySamples(): List<Pair<String, BatterySample>> =
        fetchJsonlLines("battery.jsonl").mapNotNull(::parseBatteryLine).sortedBy { it.second.epochSec }

    /** Every line of every non-trashed Drive file called [name] (one per camera folder). Files that
     *  fail to download are skipped; a failed listing yields nothing. */
    private suspend fun fetchJsonlLines(name: String): List<String> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = '$name' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "100")
            .build()
        val ids = mutableListOf<String>()
        http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?: return@withContext emptyList()
                for (i in 0 until files.length()) ids += files.getJSONObject(i).getString("id")
            }
        val lines = mutableListOf<String>()
        for (id in ids) {
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
            http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    resp.body?.string()?.lineSequence()?.forEach { lines += it }
                }
        }
        lines
    }

    /** Reads the NVR's sync_status.json (the cloud-sync pipeline heartbeat). If several exist the
     *  freshest (highest `updated`) wins. Null on absence / 404 / parse failure. */
    suspend fun fetchSyncStatus(): SyncStatus? = withContext(Dispatchers.IO) {
        val token = tokenProvider()
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = 'sync_status.json' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "10")
            .build()
        val ids = mutableListOf<String>()
        http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                    ?: return@withContext null
                for (i in 0 until files.length()) ids += files.getJSONObject(i).getString("id")
            }
        var best: SyncStatus? = null
        for (id in ids) {
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
            http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    parseSyncStatus(resp.body?.string().orEmpty())?.let { s ->
                        if (best == null || s.updated > best!!.updated) best = s
                    }
                }
        }
        best
    }

    /** Reads the NVR phone's charger.json (its self-charging controller; one JSON line). If several
     *  copies exist the freshest wins. Null when absent (no smart plug configured) or on any failure. */
    suspend fun fetchChargerStatus(): ChargerStatus? =
        fetchJsonlLines("charger.json").filter { it.isNotBlank() }.mapNotNull(::parseChargerStatus).maxByOrNull { it.updated }

    /** Public wrapper for the background poll: clip base-name -> metrics, so the alert-gating can
     *  classify a new clip's motion intensity ([recentClips] omits metrics to stay lightweight). */
    suspend fun recentMetrics(): Map<String, ClipMetric> = fetchAllMetrics()

    /** Full metrics.csv (every clip's row) as base-name -> metric, for the local catalog seed. The
     *  whole file is tiny (~3 MB/yr) and never purged, so this is the complete motion history — clips
     *  long gone from Drive still contribute a metadata-only entry. */
    suspend fun fetchAllMetrics(): Map<String, ClipMetric> = withContext(Dispatchers.IO) {
        runCatching {
            val token = tokenProvider()
            fetchMetrics(token, runCatching { fetchFolders(token) }.getOrDefault(emptyMap()))
        }.getOrDefault(emptyMap())
    }

    /** Every folder visible to the app (id -> name + parent), paginated: the input to
     *  [cameraOfFolder]. The camera tree is small (cameras x a few dozen date folders). */
    private fun fetchFolders(token: String): Map<String, DriveFolder> {
        val out = HashMap<String, DriveFolder>()
        var pageToken: String? = null
        do {
            val b = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", "mimeType = 'application/vnd.google-apps.folder' and trashed = false")
                .addQueryParameter("fields", "nextPageToken, files(id, name, parents)")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("spaces", "drive")
            pageToken?.let { b.addQueryParameter("pageToken", it) }
            http.newCall(Request.Builder().url(b.build()).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) error("Drive folders ${resp.code}")
                    val json = JSONObject(resp.body?.string() ?: "{}")
                    val files = json.optJSONArray("files")
                    if (files != null) for (i in 0 until files.length()) {
                        val f = files.getJSONObject(i)
                        out[f.getString("id")] = DriveFolder(
                            name = f.optString("name"),
                            parent = f.optJSONArray("parents")?.optString(0)?.ifBlank { null },
                        )
                    }
                    pageToken = json.optString("nextPageToken").ifBlank { null }
                }
        } while (pageToken != null)
        return out
    }

    /** Downloads the metrics.csv files across the tree and returns: clip_name -> metrics (yavg_max, frames, dur_s). */
    private fun fetchMetrics(token: String, folders: Map<String, DriveFolder>): Map<String, ClipMetric> {
        val out = HashMap<String, ClipMetric>()
        // Locate the metrics.csv files (one per camera folder); the parent says whose rows they are.
        val listUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = 'metrics.csv' and trashed = false")
            .addQueryParameter("fields", "files(id, parents)")
            .addQueryParameter("pageSize", "100")
            .build()
        val files = mutableListOf<Pair<String, String?>>()   // file id -> camera
        http.newCall(Request.Builder().url(listUrl).header("Authorization", "Bearer $token").get().build())
            .execute().use { resp ->
                if (!resp.isSuccessful) return emptyMap()
                val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files") ?: return emptyMap()
                for (i in 0 until arr.length()) {
                    val f = arr.getJSONObject(i)
                    val parent = f.optJSONArray("parents")?.optString(0)?.ifBlank { null }
                    files += f.getString("id") to cameraOfFolder(parent, folders)
                }
            }
        for ((id, camera) in files) {
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media"
            http.newCall(Request.Builder().url(mediaUrl).header("Authorization", "Bearer $token").get().build())
                .execute().use { resp ->
                    if (resp.isSuccessful) parseMetricsCsv(resp.body?.string().orEmpty(), camera, out)
                }
        }
        return out
    }

    private fun parseMetricsCsv(csv: String, camera: String?, into: MutableMap<String, ClipMetric>) {
        // Header: clip,datetime,dur_s,size_kb,yavg_max,yavg_mean,motion_frames
        csv.lineSequence().drop(1).forEach { line ->
            if (line.isBlank()) return@forEach
            val c = line.split(",")
            if (c.size >= 7) {
                val name = c[0].trim()
                val durSec = c[2].trim().toDoubleOrNull()
                val sizeKb = c[3].trim().toDoubleOrNull()?.toLong()
                val yavg = c[4].trim().toDoubleOrNull()
                val frames = c[6].trim().toIntOrNull()
                if (name.isNotEmpty() && yavg != null) {
                    into[name] = ClipMetric(yavgMax = yavg, framesMov = frames ?: 0, durSec = durSec, sizeKb = sizeKb, camera = camera)
                }
            }
        }
    }
}
