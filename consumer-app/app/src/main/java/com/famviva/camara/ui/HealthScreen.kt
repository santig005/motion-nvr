package com.famviva.camara.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.agoLabel
import com.famviva.camara.data.BlipCluster
import com.famviva.camara.data.BlipClusterEntry
import com.famviva.camara.data.BlipEntry
import com.famviva.camara.data.buildHealthTimeline
import com.famviva.camara.data.clusterHealthTimeline
import com.famviva.camara.data.DailyHealth
import com.famviva.camara.data.dateKeyOf
import com.famviva.camara.data.formatDurationSec
import com.famviva.camara.data.hourMinuteLabel
import com.famviva.camara.data.Outage
import com.famviva.camara.data.OutageEntry
import com.famviva.camara.data.OutageEvent
import com.famviva.camara.data.SyncStatus
import com.famviva.camara.data.clockLabel
import com.famviva.camara.data.prettyDate

/**
 * Health screen: current camera status (reused status card), sync-pipeline health, and an outage
 * timeline built from the NVR's events.jsonl. Fetches its own data on entry (in-memory only). All of
 * events.jsonl / sync_status.json may be absent while the NVR side ships in parallel, so every part
 * degrades to an empty state rather than an error.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HealthScreen(vm: MainViewModel, nav: NavHostController, drive: com.famviva.camara.data.DriveClient) {
    val context = LocalContext.current
    val now = System.currentTimeMillis() / 1000
    val dataFresh = vm.isDataFresh(now)

    var loading by remember { mutableStateOf(true) }
    var rawEvents by remember { mutableStateOf<List<OutageEvent>>(emptyList()) }
    var daily by remember { mutableStateOf<List<DailyHealth>>(emptyList()) }
    var sync by remember { mutableStateOf<SyncStatus?>(null) }
    var wifi by remember { mutableStateOf<List<com.famviva.camara.data.WifiSample>>(emptyList()) }
    var charger by remember { mutableStateOf<com.famviva.camara.data.ChargerStatus?>(null) }
    // Selected horizon for the coverage swimlane: 0=1h, 1=3h, 2=6h, 3=24h, 4=7d, 5=30d.
    var horizon by rememberSaveable { mutableStateOf(2) }   // default 6h (unchanged from before the 1h/3h zoom levels were added)
    // Selected window for the Wi-Fi/link chart: an index into WIFI_HORIZONS (default 6h).
    var wifiHorizon by rememberSaveable { mutableStateOf(1) }

    LaunchedEffect(Unit) {
        loading = true
        val raw = runCatching { drive.fetchOutageEvents() }.getOrDefault(emptyList())
        rawEvents = raw
        daily = runCatching { drive.fetchDailyHealth() }.getOrDefault(emptyList())
        sync = runCatching { drive.fetchSyncStatus() }.getOrNull()
        wifi = runCatching { drive.fetchWifiSamples() }.getOrDefault(emptyList())
        charger = runCatching { drive.fetchChargerStatus() }.getOrNull()
        loading = false
    }

    // Per-camera view: that camera's lines plus the camera-less (system) ones, e.g. sync. "All" keeps
    // everything, as before multi-camera.
    val sel = vm.effectiveCameraFilter
    val events = remember(rawEvents, sel) { if (sel == null) rawEvents else rawEvents.filter { it.cam == null || it.cam == sel } }
    val timelineSel = remember(events) { clusterHealthTimeline(buildHealthTimeline(events)) }
    val dailySel = remember(daily, sel) { if (sel == null) daily else daily.filter { it.cam == sel } }
    // One Wi-Fi/link chart PER camera: interleaving two cameras' samples in one series is meaningless.
    val wifiByCam = remember(wifi, sel) { wifi.filter { sel == null || it.cam == sel }.groupBy { it.cam.orEmpty() } }
    val camHealth = if (sel == null) vm.cameraHealth else vm.cameraHealth.filter { it.camera == sel }

    // Timeline entries are already newest-first, so groupBy yields days newest-first with each day's
    // entries newest-first too.
    val byDay = timelineSel.groupBy { dateKeyOf(it.ts) }

    Scaffold(
        topBar = {
            TopAppBar(
                // Top-level tab (Salud): no back arrow — switch tabs from the bottom bar.
                title = { Text(stringResource(R.string.health_title)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item { CameraFilterChips(vm) }
            // Current status (reuses the same card as the home screen; here it routes on to battery).
            item { HealthSectionHeader(stringResource(R.string.health_current_section)) }
            if (camHealth.isEmpty()) {
                item { HealthEmptyText(stringResource(R.string.health_no_camera_data)) }
            } else {
                items(camHealth, key = { "cam_${it.camera}" }) { h ->
                    CameraStatusCard(
                        h, name = vm.displayName(h.camera), disabled = !vm.isCameraEnabled(h.camera),
                        dataFresh = dataFresh,
                        onClick = if (h.battery != null) ({ nav.navigate("battery/${h.camera}") }) else null,
                    )
                }
            }

            // The phone charging itself through its smart plug. Phone-level, so it shows under any
            // camera filter; absent entirely when no plug is configured (no charger.json).
            charger?.let { c ->
                item {
                    Spacer(Modifier.height(6.dp))
                    HealthSectionHeader(stringResource(R.string.health_charger_section))
                }
                item(key = "charger") { ChargerCard(c, now) }
            }

            // Wi-Fi signal trend (the dense wifi.jsonl series): the RF dip that precedes a wedge is
            // visible here, where the single live value on the status card above can't show it. Only
            // shown once there are samples, so it doesn't sit empty while the series accrues.
            if (wifiByCam.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(6.dp))
                    HealthSectionHeader(stringResource(R.string.health_wifi_section))
                }
                item(key = "wifi_horizon") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        WIFI_HORIZONS.forEachIndexed { i, (_, res) ->
                            SegmentedButton(
                                selected = wifiHorizon == i,
                                onClick = { wifiHorizon = i },
                                shape = SegmentedButtonDefaults.itemShape(index = i, count = WIFI_HORIZONS.size),
                            ) { Text(stringResource(res)) }
                        }
                    }
                }
                val wifiFrom = now - WIFI_HORIZONS[wifiHorizon].first
                wifiByCam.forEach { (cam, samples) ->
                    if (wifiByCam.size > 1 && cam.isNotEmpty()) {
                        item(key = "wifi_label_$cam") {
                            Text(
                                vm.displayName(cam),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }
                    item(key = "wifi_$cam") { WifiTrendCard(samples, wifiFrom, now) }
                }
            }

            // Per-service coverage swimlane (24h/7d from events.jsonl, 30d from daily_health.jsonl).
            // Sits ABOVE the outage timeline; the timeline + sync card below are its drill-down.
            item {
                Spacer(Modifier.height(6.dp))
                HealthSectionHeader(stringResource(R.string.health_coverage_section))
            }
            item {
                if (loading) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    ServiceCoverageSection(
                        horizon = horizon,
                        onHorizonChange = { horizon = it },
                        events = events,
                        daily = dailySel,
                        nowSec = now,
                    )
                }
            }

            // Camera-wedge KPI: a wedge answers ping but serves no video on any channel and only a
            // physical power-cycle clears it. This exists to decide whether a smart plug is worth it.
            item {
                Spacer(Modifier.height(6.dp))
                HealthSectionHeader(stringResource(R.string.health_wedge_section))
            }
            item {
                if (!loading) {
                    WedgeKpiCard(
                        events,
                        dailySel,
                        now,
                        camHealth.firstOrNull { it.wedgedSince != null }?.wedgedSince,
                    )
                }
            }

            // Trends. The swimlane above answers "what happened"; this answers "is it getting better
            // or worse", which is the question that actually follows an incident.
            item {
                Spacer(Modifier.height(6.dp))
                HealthSectionHeader(stringResource(R.string.health_trend_section))
            }
            item { if (!loading) HealthTrendSection(dailySel) }

            // Sync pipeline.
            item {
                Spacer(Modifier.height(6.dp))
                HealthSectionHeader(stringResource(R.string.health_sync_section))
            }
            item { SyncCard(sync, now) }

            // Outage timeline.
            item {
                Spacer(Modifier.height(6.dp))
                HealthSectionHeader(stringResource(R.string.health_timeline_section))
            }
            when {
                loading -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                timelineSel.isEmpty() -> item { HealthEmptyText(stringResource(R.string.health_events_empty)) }
                else -> byDay.forEach { (day, dayEvents) ->
                    item { HealthDayHeader(prettyDate(context, day)) }
                    items(dayEvents) { entry ->
                        when (entry) {
                            is OutageEntry -> OutageCard(entry.outage, vm::displayName)
                            is BlipEntry -> BlipRow(entry.event, vm::displayName)
                            is BlipClusterEntry -> BlipClusterRow(entry.cluster, vm::displayName)
                        }
                    }
                }
            }
        }
    }
}

/** Localized service name for an events.jsonl `svc` (falls back to the raw token if unknown). */
@Composable
internal fun serviceName(svc: String): String = when (svc) {
    "recording" -> stringResource(R.string.health_svc_recording)
    "segmenter" -> stringResource(R.string.health_svc_segmenter)
    "detector" -> stringResource(R.string.health_svc_detector)
    "sync" -> stringResource(R.string.health_svc_sync)
    "charger" -> stringResource(R.string.health_svc_charger)
    else -> svc
}

@Composable
private fun HealthSectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun HealthDayHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
internal fun HealthEmptyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
    )
}

/** Sync-pipeline health card. Colour + headline reflect severity: a full Drive or a stalled uploader
 *  reads red ("Drive full — clips aren't backing up"); a recent transient error reads amber; all good
 *  reads calm. The generic "why" (the reason code from the NVR) is spelled out, not left as a code. */
@Composable
private fun SyncCard(sync: SyncStatus?, now: Long) {
    val context = LocalContext.current
    if (sync == null) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text(
                    stringResource(R.string.health_sync_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    val hasErr = sync.hasRecentError(now)
    val reason = if (hasErr) syncReasonText(sync.lastError) else null
    val full = hasErr && sync.lastError == "storage_full"
    val stale = sync.isStale(now)
    val sev = when {
        full || stale -> Sev.CRITICAL
        reason != null -> Sev.WARNING
        else -> Sev.GOOD
    }
    val fg = sevOn(sev)
    // Headline = the most severe live condition. A full Drive is the loudest (backup is broken), so it
    // takes the headline; otherwise a stalled uploader, otherwise the all-good line.
    val headline = when {
        full -> reason!!
        stale -> stringResource(R.string.health_sync_stale, agoLabel(context, sync.updated, now))
        else -> stringResource(R.string.health_sync_ok, agoLabel(context, sync.updated, now))
    }
    Surface(color = sevContainer(sev), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                headline,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg,
            )
            // If the reason isn't already the headline (i.e. not a full Drive), show it underneath.
            if (reason != null && !full) {
                Spacer(Modifier.height(4.dp))
                Text(reason, style = MaterialTheme.typography.bodySmall, color = fg)
            }
            // The upload queue (all cameras, first finished = first uploaded) and its backstop audit.
            if (sync.queueLen >= 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    if (sync.queueLen == 0) stringResource(R.string.health_sync_queue_empty)
                    else stringResource(R.string.health_sync_queue, sync.queueLen, (sync.queueOldestS / 60).toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = fg,
                )
            }
            if (sync.backstopTotal > 0) {
                Text(
                    stringResource(R.string.health_sync_backstop, sync.backstopTotal),
                    style = MaterialTheme.typography.bodySmall,
                    color = fg,
                )
            }
        }
    }
}

/** The NVR phone's self-charging controller (charger.json): plug state and policy, the last switch,
 *  and any live fault. Red when the phone can't get power it needs (see [ChargerStatus.alertProblem])
 *  or the controller went silent; amber for a fault that isn't costing anything yet. */
@Composable
private fun ChargerCard(c: com.famviva.camara.data.ChargerStatus, now: Long) {
    val context = LocalContext.current
    val stale = c.isStale(now)
    val sev = when {
        stale || c.alertProblem(now) != null -> Sev.CRITICAL
        c.problem != null -> Sev.WARNING
        else -> Sev.GOOD
    }
    val fg = sevOn(sev)
    val state = when (c.plugOn) {
        true -> stringResource(R.string.charger_plug_on)
        false -> stringResource(R.string.charger_plug_off)
        null -> stringResource(R.string.charger_plug_unknown)
    }
    Surface(color = sevContainer(sev), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                "$state · ${stringResource(R.string.charger_policy, c.low, c.high)}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg,
            )
            val problem = when (c.problem) {
                "unreachable" -> R.string.charger_problem_unreachable
                "failed" -> R.string.charger_problem_failed
                "nocurrent" -> R.string.charger_problem_nocurrent
                "nobattery" -> R.string.charger_problem_nobattery
                else -> null
            }
            if (problem != null) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(problem), style = MaterialTheme.typography.bodySmall, color = fg)
            }
            val pct = c.lastActionPct
            if (c.lastActionTs > 0 && pct != null) {
                val res = if (c.lastAction == "on") R.string.charger_last_on else R.string.charger_last_off
                Spacer(Modifier.height(4.dp))
                Text(stringResource(res, clockLabel(c.lastActionTs), pct), style = MaterialTheme.typography.bodySmall, color = fg)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (stale) stringResource(R.string.charger_stale, clockLabel(c.updated))
                else stringResource(R.string.charger_updated, agoLabel(context, c.updated, now)),
                style = MaterialTheme.typography.labelSmall,
                color = fg,
            )
        }
    }
}

/** A paired outage span. Ongoing outages are critical (red); a resolved one still reads as notable
 *  (amber), and the title says what happened ("Stopped recording") rather than just the service. */
@Composable
private fun OutageCard(outage: Outage, labelOf: (String) -> String = { it }) {
    val context = LocalContext.current
    val ongoing = outage.ongoing
    val sev = if (ongoing) Sev.CRITICAL else Sev.WARNING
    val bg = sevContainer(sev)
    val fg = sevOn(sev)
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    outageTitle(outage.svc, ongoing) + (outage.cam?.let { " · ${labelOf(it)}" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    modifier = Modifier.weight(1f),
                )
                if (ongoing) {
                    Text(
                        stringResource(R.string.health_outage_ongoing),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                    )
                } else outage.durationSec?.let {
                    Text(
                        formatDurationSec(context, it),
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                    )
                }
            }
            val span = if (!ongoing && outage.endTs != null) {
                "${hourMinuteLabel(outage.startTs)} – ${hourMinuteLabel(outage.endTs)}"
            } else {
                hourMinuteLabel(outage.startTs)
            }
            Text(
                stringResource(R.string.health_outage_span, span),
                style = MaterialTheme.typography.bodySmall,
                color = fg,
            )
        }
    }
}

/** A minor blip (short 2K drop or a logged error) — smaller than an outage card. */
@Composable
private fun BlipRow(event: OutageEvent, labelOf: (String) -> String = { it }) {
    val label = when (event.ev) {
        "drop" -> stringResource(R.string.health_ev_drop)
        "error" -> stringResource(R.string.health_ev_error)
        // The phone's charger (phone-power.py): switched on/off, or couldn't.
        "on" -> stringResource(R.string.health_ev_charger_on)
        "off" -> stringResource(R.string.health_ev_charger_off)
        "failed", "unreachable" -> stringResource(R.string.health_ev_charger_failed)
        else -> event.ev
    }
    val isError = event.ev == "error" || event.ev == "failed" || event.ev == "unreachable"
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            hourMinuteLabel(event.ts),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${serviceName(event.svc)}${event.cam?.let { " · ${labelOf(it)}" } ?: ""} · $label",
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            event.msg?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A collapsed reconnect storm: one card standing in for many same-kind blips ("87 detector drops ·
 *  10:46–12:49"), so a flapping link doesn't bury the real outages. */
@Composable
private fun BlipClusterRow(cluster: BlipCluster, labelOf: (String) -> String = { it }) {
    val isError = cluster.ev == "error"
    val label = when (cluster.ev) {
        "drop" -> stringResource(R.string.health_cluster_drops, cluster.count, serviceName(cluster.svc))
        "error" -> stringResource(R.string.health_cluster_errors, cluster.count, serviceName(cluster.svc))
        else -> "${cluster.count}× ${serviceName(cluster.svc)}"
    }
    val span = "${hourMinuteLabel(cluster.firstTs)} – ${hourMinuteLabel(cluster.lastTs)}"
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                label + (cluster.cam?.let { " · ${labelOf(it)}" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.health_outage_span, span),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
