package com.famviva.camara.data

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** One battery reading the app observed from the NVR's status.json heartbeat. [etaMinutes] is the
 *  NVR's live battery-life forecast *at that moment* (minutes to ~5%), recorded so we can later score
 *  how accurate the forecast was against the discharge that actually followed. Null when the NVR had
 *  no estimate yet (e.g. right after a charge) or while charging. */
data class BatterySample(
    val epochSec: Long,
    val battery: Int,
    val charging: Boolean,
    val etaMinutes: Int? = null,
)

/**
 * App-private, longer-lived battery time series. The NVR's own battery-history file is ephemeral
 * (a rolling ~4h window, reset on every charging transition), so instead of depending on it, the
 * app records each `battery`/`charging` observation it sees from [CameraHealth] over time — keyed by
 * the heartbeat's `updated` timestamp so repeated app loads within the same ~20min heartbeat don't
 * duplicate a point. Resolution is bounded by how often the app actually checks the camera.
 */
class BatteryHistoryStore(context: Context) {
    private val file = File(context.filesDir, "battery_history.json")
    private val backfillFile = File(context.filesDir, "battery_backfill_at")
    private val cap = 2000  // ~a month at a 20-min cadence; oldest points drop past this

    /** Appends one reading for [camera], unless a point already exists at this heartbeat timestamp. */
    fun record(camera: String, epochSec: Long, battery: Int, charging: Boolean, etaMinutes: Int? = null) {
        if (epochSec <= 0) return
        val all = loadRaw().toMutableList()
        if (all.any { it.first == camera && it.second.epochSec == epochSec }) return
        all += camera to BatterySample(epochSec, battery, charging, etaMinutes)
        val trimmed = if (all.size > cap) all.sortedBy { it.second.epochSec }.takeLast(cap) else all
        save(trimmed)
    }

    /** Merges a batch of readings (the NVR's battery.jsonl) in one read-modify-write, skipping any
     *  already recorded at the same heartbeat timestamp. Returns how many were new. */
    fun recordAll(items: List<Pair<String, BatterySample>>): Int {
        if (items.isEmpty()) return 0
        val all = loadRaw().toMutableList()
        val have = all.mapTo(HashSet()) { it.first to it.second.epochSec }
        var added = 0
        items.forEach { (cam, s) ->
            if (s.epochSec > 0 && have.add(cam to s.epochSec)) { all += cam to s; added++ }
        }
        if (added == 0) return 0
        val sorted = all.sortedBy { it.second.epochSec }
        save(if (sorted.size > cap) sorted.takeLast(cap) else sorted)
        return added
    }

    /** True when [camera]'s newest recorded reading is more than [BATTERY_GAP_SEC] older than
     *  [latestEpoch] (or there is none): the app missed heartbeats and should backfill from the NVR. */
    fun hasGapBefore(camera: String, latestEpoch: Long): Boolean {
        val newest = samples(camera).lastOrNull()?.epochSec ?: return true
        return latestEpoch - newest > BATTERY_GAP_SEC
    }

    /** Whether to pull the NVR's battery.jsonl now: right away when the app has missed heartbeats since
     *  a camera's newest reading ([latest] = camera -> its current heartbeat epoch), otherwise at most
     *  every [BACKFILL_EVERY_SEC] -- which also re-covers a backfill that failed last time. */
    fun backfillDue(latest: Map<String, Long>, nowSec: Long): Boolean =
        latest.any { (cam, t) -> hasGapBefore(cam, t) } || nowSec - lastBackfill() >= BACKFILL_EVERY_SEC

    fun markBackfilled(nowSec: Long) { runCatching { backfillFile.writeText(nowSec.toString()) } }

    private fun lastBackfill(): Long = runCatching { backfillFile.readText().trim().toLong() }.getOrDefault(0L)

    /** That camera's readings, oldest first. */
    fun samples(camera: String): List<BatterySample> =
        loadRaw().filter { it.first == camera }.map { it.second }.sortedBy { it.epochSec }

    private fun loadRaw(): List<Pair<String, BatterySample>> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val eta = if (o.has("e")) o.getInt("e") else null
                o.optString("cam") to BatterySample(o.getLong("t"), o.getInt("b"), o.optBoolean("c"), eta)
            }
        }.getOrDefault(emptyList())
    }

    private fun save(items: List<Pair<String, BatterySample>>) {
        val arr = JSONArray()
        items.forEach { (cam, s) ->
            arr.put(
                JSONObject().apply {
                    put("cam", cam)
                    put("t", s.epochSec)
                    put("b", s.battery)
                    put("c", s.charging)
                    s.etaMinutes?.let { put("e", it) }
                },
            )
        }
        runCatching { file.writeText(arr.toString()) }
    }
}

private const val BACKFILL_EVERY_SEC = 3_600L

/**
 * One battery refresh, shared by the app and its background poll: backfill from the NVR's
 * battery.jsonl when due (see [BatteryHistoryStore.backfillDue]), then record the live reading of each
 * camera in [health]. Before the backfill existed, the history held only the readings the app happened
 * to fetch live, and Android stretches a background app's 15-min poll to 1-2 h, so most heartbeats
 * were lost and the graph bridged the holes with straight lines.
 */
suspend fun refreshBatteryHistory(store: BatteryHistoryStore, drive: DriveClient, health: List<CameraHealth>) {
    val live = health.filter { it.battery != null && it.updated > 0 }
    val nowSec = System.currentTimeMillis() / 1000
    if (store.backfillDue(live.associate { it.camera to it.updated }, nowSec)) {
        runCatching { drive.fetchBatterySamples() }.onSuccess { nvr ->
            store.recordAll(nvr)
            store.markBackfilled(nowSec)
        }
    }
    live.forEach { h -> store.record(h.camera, h.updated, h.battery!!, h.charging == true, h.etaMinutes) }
}
