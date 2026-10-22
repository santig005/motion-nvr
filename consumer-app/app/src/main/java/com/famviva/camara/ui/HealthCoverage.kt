package com.famviva.camara.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.famviva.camara.R
import com.famviva.camara.data.buildServiceTimeline
import com.famviva.camara.data.buildDailyTimeline
import com.famviva.camara.data.DailyHealth
import com.famviva.camara.data.DayCell
import com.famviva.camara.data.LaneState
import com.famviva.camara.data.LaneSummary
import com.famviva.camara.data.ServiceDayLane
import com.famviva.camara.data.ServiceDailyTimeline
import com.famviva.camara.data.ServiceLane
import com.famviva.camara.data.ServiceTimeline
import com.famviva.camara.data.SummaryTone
import com.famviva.camara.data.TimelineSpan
import com.famviva.camara.data.formatDurationSec
import com.famviva.camara.data.hourMinuteLabel
import com.famviva.camara.data.OutageEvent
import com.famviva.camara.data.axisTimeLabel
import com.famviva.camara.data.prettyDate
import com.famviva.camara.ui.theme.status

// ==============================================================================================
// "Cobertura por servicio" — the per-service health swimlane at the top of the Salud screen.
// Fixed status hexes (identical in light & dark, from the approved mockup). MaterialTheme.status has
// no dedicated saturated good/warn/crit fill trio, so these are used for the segment fills; the card
// chrome (track, labels, dividers) uses MaterialTheme colours so it still respects light/dark.
// ==============================================================================================
internal val TL_OK = Color(0xFF0CA30C)       // grabando 2K
internal val TL_WARN = Color(0xFFFAB219)     // 360p degradado / fallo transitorio
private val TL_SERIOUS = Color(0xFFEC835A)  // parpadeo (moderado)
internal val TL_CRIT = Color(0xFFD03B3B)     // caído / parpadeo fuerte
private val LANE_LABEL_W = 92.dp

private fun laneColor(state: LaneState): Color = when (state) {
    LaneState.OK -> TL_OK
    LaneState.DEGRADED -> TL_WARN
    LaneState.DOWN -> TL_CRIT
    LaneState.FLAP_SERIOUS -> TL_SERIOUS
    LaneState.FLAP_CRITICAL -> TL_CRIT
    LaneState.SYNC_WARN -> TL_WARN
}

private fun isFlapState(state: LaneState): Boolean =
    state == LaneState.FLAP_SERIOUS || state == LaneState.FLAP_CRITICAL

/** Short lane label (fits the 92dp column). Reuses serviceName() except detector, whose full name
 *  ("Detector de movimiento") is too long here. */
@Composable
internal fun laneShortName(svc: String): String = when (svc) {
    "detector" -> stringResource(R.string.health_lane_name_detector)
    "wedge" -> stringResource(R.string.health_lane_name_wedge)
    else -> serviceName(svc)
}

@Composable
private fun laneSub(svc: String): String = stringResource(
    when (svc) {
        "recording" -> R.string.health_lane_sub_recording
        "detector" -> R.string.health_lane_sub_detector
        "segmenter" -> R.string.health_lane_sub_segmenter
        else -> R.string.health_lane_sub_sync
    },
)

/** Localized state label; for the sync lane, OK reads "Subiendo a Drive" rather than "Grabando 2K". */
@Composable
private fun stateLabel(svc: String, state: LaneState): String = stringResource(
    when {
        state == LaneState.OK && svc == "sync" -> R.string.health_state_sync_ok
        state == LaneState.OK -> R.string.health_state_ok
        state == LaneState.DEGRADED -> R.string.health_state_degraded
        state == LaneState.DOWN -> R.string.health_state_down
        state == LaneState.FLAP_SERIOUS -> R.string.health_state_flap
        state == LaneState.FLAP_CRITICAL -> R.string.health_state_flap_heavy
        else -> R.string.health_state_sync_warn
    },
)

/** Severity of a health card, so what needs attention reads at a glance by colour (not just text). */
internal enum class Sev { GOOD, WARNING, CRITICAL }

@Composable internal fun sevContainer(sev: Sev): Color = when (sev) {
    Sev.CRITICAL -> MaterialTheme.colorScheme.errorContainer
    Sev.WARNING -> MaterialTheme.status.warningContainer
    Sev.GOOD -> MaterialTheme.colorScheme.surfaceVariant
}
@Composable internal fun sevOn(sev: Sev): Color = when (sev) {
    Sev.CRITICAL -> MaterialTheme.colorScheme.onErrorContainer
    Sev.WARNING -> MaterialTheme.status.onWarningContainer
    Sev.GOOD -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Event-phrased outage title — says what HAPPENED ("Stopped recording"), not just the service name
 *  ("Recording"), so the user grasps it at a glance. Ongoing vs resolved changes the wording. */
@Composable
internal fun outageTitle(svc: String, ongoing: Boolean): String = stringResource(
    when (svc) {
        "recording" -> if (ongoing) R.string.health_ev_recording_down_now else R.string.health_ev_recording_past
        "detector" -> R.string.health_ev_detector_down
        "segmenter" -> R.string.health_ev_segmenter_down
        "sync" -> R.string.health_ev_sync_down
        else -> R.string.health_svc_recording
    },
)

/** Maps the NVR's sync-failure reason CODE (sync_status.json last_error) to a clear message. Older
 *  NVR builds wrote a descriptive string instead of a code — show that raw (else branch). */
@Composable
internal fun syncReasonText(code: String?): String? = when (code) {
    null, "" -> null
    "storage_full" -> stringResource(R.string.health_sync_reason_full)
    "rate_limit" -> stringResource(R.string.health_sync_reason_rate)
    "network" -> stringResource(R.string.health_sync_reason_net)
    "auth" -> stringResource(R.string.health_sync_reason_auth)
    "error" -> null
    else -> code
}

/**
 * The horizon selector + coverage swimlane + per-service summary. 24h/7d reconstruct live spans from
 * events.jsonl; 30d aggregates daily_health.jsonl (honest empty state while the NVR side ships).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServiceCoverageSection(
    horizon: Int,
    onHorizonChange: (Int) -> Unit,
    events: List<OutageEvent>,
    daily: List<DailyHealth>,
    nowSec: Long,
) {
    Column {
        // The finer horizons exist because clustering alone cannot separate a burst: at 24h a 3dp band
        // is ~14 min of real time, so overlapping incidents stay one cluster however well they are
        // drawn. Zooming in is the only thing that actually pulls them apart — 1h and 3h were added for
        // exactly the "incidents overlap in Recording" case, where 6h still wasn't tight enough.
        val labels = listOf(
            R.string.health_horizon_1h,
            R.string.health_horizon_3h,
            R.string.health_horizon_6h,
            R.string.health_horizon_24h,
            R.string.health_horizon_7d,
            R.string.health_horizon_30d,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, res ->
                SegmentedButton(
                    selected = horizon == i,
                    onClick = { onHorizonChange(i) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = labels.size),
                ) { Text(stringResource(res)) }
            }
        }
        Spacer(Modifier.height(10.dp))
        when (horizon) {
            0, 1, 2, 3, 4 -> {
                val spanSec = when (horizon) {
                    0 -> 3_600L
                    1 -> 3L * 3_600L
                    2 -> 6L * 3_600L
                    3 -> 86_400L
                    else -> 7L * 86_400L
                }
                val timeline = remember(events, horizon) {
                    buildServiceTimeline(events, nowSec - spanSec, nowSec)
                }
                LiveSwimlane(timeline, horizon)
            }
            else -> {
                val dailyTl = remember(daily) { buildDailyTimeline(daily) }
                DailySwimlane(dailyTl)
            }
        }
    }
}

/** The 24h/7d swimlane card (proportional Canvas spans) + its summary card. */
@Composable
private fun LiveSwimlane(timeline: ServiceTimeline, horizon: Int) {
    // horizon: 0=1h, 1=3h, 2=6h, 3=24h, 4=7d. Only the 7d view needs day-stamped axis labels; the
    // rest all use intraday HH:MM ticks.
    val is24h = horizon <= 3
    var selSvc by remember(timeline) { mutableStateOf<String?>(null) }
    var selSpan by remember(timeline) { mutableStateOf<List<TimelineSpan>?>(null) }
    val windowSpan = (timeline.windowEnd - timeline.windowStart).coerceAtLeast(1L)

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                stringResource(
                    when (horizon) {
                        0 -> R.string.health_win_note_1h
                        1 -> R.string.health_win_note_3h
                        2 -> R.string.health_win_note_6h
                        3 -> R.string.health_win_note_24h
                        else -> R.string.health_win_note_7d
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(LANE_LABEL_W))
                TimelineAxis(timeline.windowStart, windowSpan, is24h, Modifier.weight(1f))
            }
            timeline.lanes.forEach { lane ->
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LaneLabel(lane.svc, Modifier.width(LANE_LABEL_W))
                    SpanLane(
                        lane = lane,
                        windowStart = timeline.windowStart,
                        windowSpan = windowSpan,
                        selected = if (selSvc == lane.svc) selSpan else null,
                        modifier = Modifier.weight(1f),
                    ) { svc, span -> selSvc = svc; selSpan = span }
                }
            }
            Spacer(Modifier.height(12.dp))
            CoverageLegend()
            HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 8.dp))
            val span = selSpan
            val svc = selSvc
            if (span != null && svc != null) {
                // Step through the selected lane's incidents (its non-OK spans) with prev/next, so a
                // selection can be walked forward and back instead of hunting for the next coloured
                // band — the point being exactly the crowded windows where bands overlap. Tapping an OK
                // stretch leaves the index at -1, and ▶ then jumps to the first incident.
                val incidents = timeline.lanes.firstOrNull { it.svc == svc }
                    ?.spans?.filter { it.state != LaneState.OK } ?: emptyList()
                val curTs = (span.firstOrNull { it.state != LaneState.OK } ?: span.first()).startTs
                val idx = incidents.indexOfFirst { it.startTs == curTs }
                if (incidents.isNotEmpty()) {
                    IncidentNav(
                        index = idx,
                        total = incidents.size,
                        onPrev = { if (idx > 0) selSpan = listOf(incidents[idx - 1]) },
                        onNext = {
                            val n = if (idx < 0) 0 else idx + 1
                            if (n < incidents.size) selSpan = listOf(incidents[n])
                        },
                    )
                }
                SelectedSpanDetail(svc, span)
            } else {
                Text(
                    stringResource(R.string.health_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    SummaryCard(timeline.summaries, is30d = false)
}

/** Prev/next stepper over the selected lane's incidents. Arrows disable at the ends; the counter shows
 *  the position ("Incident 2/5"), or the total with a ▶ hint when the current pick is an OK stretch
 *  (index -1) so the first press jumps onto the first real incident. */
@Composable
private fun IncidentNav(index: Int, total: Int, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev, enabled = index > 0, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.health_incident_prev),
            )
        }
        Text(
            if (index >= 0) stringResource(R.string.health_incident_counter, index + 1, total)
            else stringResource(R.string.health_incident_total, total),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext, enabled = index < total - 1, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.health_incident_next),
            )
        }
    }
}

/** The 30d swimlane card (one cell per day) + summary, or the honest empty state if the NVR hasn't
 *  started writing daily_health.jsonl yet. */
@Composable
private fun DailySwimlane(timeline: ServiceDailyTimeline) {
    if (timeline.dayCount == 0) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text(
                    stringResource(R.string.health_win_note_30d),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.health_30d_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    var selSvc by remember(timeline) { mutableStateOf<String?>(null) }
    var selCell by remember(timeline) { mutableStateOf<DayCell?>(null) }
    val dates = timeline.lanes.firstOrNull()?.cells?.map { it.date } ?: emptyList()

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                stringResource(R.string.health_win_note_30d),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(LANE_LABEL_W))
                DailyAxis(dates, Modifier.weight(1f))
            }
            timeline.lanes.forEach { lane ->
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LaneLabel(lane.svc, Modifier.width(LANE_LABEL_W))
                    DayLane(
                        lane = lane,
                        selected = if (selSvc == lane.svc) selCell else null,
                        modifier = Modifier.weight(1f),
                    ) { svc, cell -> selSvc = svc; selCell = cell }
                }
            }
            Spacer(Modifier.height(12.dp))
            CoverageLegend(showOff = true)
            HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 8.dp))
            val cell = selCell
            val svc = selSvc
            if (cell != null && svc != null) {
                SelectedDayDetail(svc, cell)
            } else {
                Text(
                    stringResource(R.string.health_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    SummaryCard(timeline.summaries, is30d = true)
}

/** Two-line lane label (name + faint sub-caption) filling the fixed left column. */
@Composable
private fun LaneLabel(svc: String, modifier: Modifier) {
    Column(modifier.padding(end = 8.dp)) {
        Text(
            laneShortName(svc),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            laneSub(svc),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Time axis for the live horizons: evenly spaced ticks (HH:MM for 24h, DD/MM for 7d). */
@Composable
private fun TimelineAxis(windowStart: Long, windowSpan: Long, is24h: Boolean, modifier: Modifier) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val measurer = rememberTextMeasurer()
    val ticks = if (is24h) 5 else 8
    androidx.compose.foundation.Canvas(modifier.height(15.dp)) {
        val w = size.width
        val h = size.height
        drawLine(gridColor, Offset(0f, h - 1f), Offset(w, h - 1f), strokeWidth = 1f)
        for (i in 0 until ticks) {
            val frac = i.toFloat() / (ticks - 1)
            val ts = windowStart + (frac * windowSpan).toLong()
            val tl = measurer.measure(axisTimeLabel(ts, longSpan = !is24h), style = TextStyle(color = labelColor, fontSize = 9.sp))
            val cx = frac * w
            val tx = (cx - tl.size.width / 2f).coerceIn(0f, (w - tl.size.width).coerceAtLeast(0f))
            drawText(tl, topLeft = Offset(tx, 0f))
            drawLine(gridColor, Offset(cx.coerceIn(0.5f, w - 0.5f), h - 4f), Offset(cx.coerceIn(0.5f, w - 0.5f), h), strokeWidth = 1f)
        }
    }
}

/** Day axis for the 30d horizon: first / middle / last date labels (DD/MM), aligned to cell centres. */
@Composable
private fun DailyAxis(dates: List<String>, modifier: Modifier) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val measurer = rememberTextMeasurer()
    androidx.compose.foundation.Canvas(modifier.height(15.dp)) {
        val w = size.width
        val h = size.height
        val n = dates.size.coerceAtLeast(1)
        drawLine(gridColor, Offset(0f, h - 1f), Offset(w, h - 1f), strokeWidth = 1f)
        listOf(0, n / 2, n - 1).distinct().forEach { i ->
            val d = dates.getOrNull(i) ?: return@forEach
            val label = if (d.length >= 8) "${d.substring(6, 8)}/${d.substring(4, 6)}" else d
            val tl = measurer.measure(label, style = TextStyle(color = labelColor, fontSize = 9.sp))
            val cx = (i + 0.5f) / n * w
            val tx = (cx - tl.size.width / 2f).coerceIn(0f, (w - tl.size.width).coerceAtLeast(0f))
            drawText(tl, topLeft = Offset(tx, 0f))
        }
    }
}

/** One live lane: proportional segments on a rounded track; flapping windows are diagonally hatched.
 *  Tap a segment to select it (detail shown below the chart). */
@Composable
private fun SpanLane(
    lane: ServiceLane,
    windowStart: Long,
    windowSpan: Long,
    selected: List<TimelineSpan>?,
    modifier: Modifier,
    onSelect: (String, List<TimelineSpan>) -> Unit,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val outline = MaterialTheme.colorScheme.onSurface
    val spans = lane.spans
    val density = LocalDensity.current
    val minPx = with(density) { 3.dp.toPx() }
    androidx.compose.foundation.Canvas(
        modifier.height(26.dp).pointerInput(spans, windowStart, windowSpan) {
            detectTapGestures { off ->
                val w = size.width.toFloat().coerceAtLeast(1f)
                val bands = layoutBands(spans, windowStart, windowSpan, w, minPx)
                // Hit-test the PAINTED geometry, then fall back to the nearest band: a 3dp target is
                // far below the ~48dp a fingertip covers, so "nearest" is what makes the lane usable.
                val hit = bands.firstOrNull { off.x >= it.left && off.x <= it.left + it.width }
                    ?: bands.minByOrNull { kotlin.math.abs((it.left + it.width / 2f) - off.x) }
                hit?.let { onSelect(lane.svc, it.spans) }
            }
        },
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(trackColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx(), 6.dp.toPx()))
        val top = 3.dp.toPx()
        val segH = h - 2 * top
        val corner = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx())
        layoutBands(spans, windowStart, windowSpan, w, minPx).forEach { b ->
            drawRoundRect(
                color = laneColor(b.state),
                topLeft = Offset(b.left, top),
                size = androidx.compose.ui.geometry.Size(b.width, segH),
                cornerRadius = corner,
            )
            if (isFlapState(b.state)) drawHatch(b.left, top, b.width, segH)
            // A cluster gets a notch on top, so "this is several events" is visible without tapping.
            if (b.spans.size > 1) {
                val notch = minOf(b.width, 2.dp.toPx())
                drawRoundRect(
                    color = outline.copy(alpha = 0.75f),
                    topLeft = Offset(b.left + (b.width - notch) / 2f, top - 2.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(notch, 2.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }
            // Compare by first member, not by list identity: layoutBands rebuilds its lists on every
            // draw pass, so the selected list is never the same object twice.
            if (selected != null && selected.firstOrNull() == b.spans.firstOrNull()) {
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(b.left, top),
                    size = androidx.compose.ui.geometry.Size(b.width, segH),
                    cornerRadius = corner,
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
    }
}

/** One 30d lane: a fixed grid of day cells (one per day), coloured by that day's worst state. */
@Composable
private fun DayLane(
    lane: ServiceDayLane,
    selected: DayCell?,
    modifier: Modifier,
    onSelect: (String, DayCell) -> Unit,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val outline = MaterialTheme.colorScheme.onSurface
    val offColor = MaterialTheme.colorScheme.outline
    val isRec = lane.svc == "recording"
    val cells = lane.cells
    androidx.compose.foundation.Canvas(
        modifier.height(26.dp).pointerInput(cells) {
            detectTapGestures { off ->
                val w = size.width.toFloat().coerceAtLeast(1f)
                val idx = ((off.x / w) * cells.size).toInt().coerceIn(0, cells.size - 1)
                cells.getOrNull(idx)?.let { onSelect(lane.svc, it) }
            }
        },
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(trackColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx(), 6.dp.toPx()))
        val n = cells.size.coerceAtLeast(1)
        val slot = w / n
        val gap = (slot * 0.14f).coerceAtMost(2.dp.toPx())
        val top = 3.dp.toPx()
        val segH = h - 2 * top
        val corner = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())
        cells.forEachIndexed { i, c ->
            val left = i * slot + gap / 2f
            val cw = (slot - gap).coerceAtLeast(1f)
            val frac = c.coveredFrac.toFloat()
            if (isRec && frac < 0.999f) {
                // Grey base = the hours the NVR was OFF (no footage); the day's recording state fills
                // up from the bottom in proportion to how much of the 24 h it was actually covering —
                // so a night powered off reads as a half-empty cell, not a full green one.
                drawRoundRect(offColor, topLeft = Offset(left, top), size = androidx.compose.ui.geometry.Size(cw, segH), cornerRadius = corner)
                val ch = segH * frac.coerceIn(0f, 1f)
                if (ch > 0f) drawRoundRect(
                    color = laneColor(c.state),
                    topLeft = Offset(left, top + (segH - ch)),
                    size = androidx.compose.ui.geometry.Size(cw, ch),
                    cornerRadius = corner,
                )
            } else {
                drawRoundRect(
                    color = laneColor(c.state),
                    topLeft = Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(cw, segH),
                    cornerRadius = corner,
                )
            }
            if (isFlapState(c.state)) drawHatch(left, top, cw, segH)
            if (selected == c) {
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(cw, segH),
                    cornerRadius = corner,
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
    }
}

/** Diagonal 45° hatch fill inside a segment rect — the "flapping (reconnect storm)" texture. Clipped
 *  to the rect so lines never bleed past it. Black at low alpha (fixed in both themes, as the mockup). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHatch(
    left: Float, top: Float, segW: Float, segH: Float,
) {
    val period = 5.dp.toPx()
    val lw = 1.6.dp.toPx()
    val hatch = Color.Black.copy(alpha = 0.30f)
    clipRect(left, top, left + segW, top + segH) {
        var x0 = left - segH
        while (x0 < left + segW) {
            drawLine(hatch, Offset(x0, top + segH), Offset(x0 + segH, top), strokeWidth = lw)
            x0 += period
        }
    }
}

/** Colour key so the segment encoding stays decodable (identity never by colour alone). [showOff]
 *  adds the grey "NVR off" key, only meaningful on the 30d recording lane. */
@Composable
private fun CoverageLegend(showOff: Boolean = false) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        LegendKey(TL_OK, stringResource(R.string.health_legend_ok), hatched = false)
        Spacer(Modifier.width(14.dp))
        LegendKey(TL_WARN, stringResource(R.string.health_legend_degraded), hatched = false)
        Spacer(Modifier.width(14.dp))
        LegendKey(TL_CRIT, stringResource(R.string.health_legend_down), hatched = false)
        Spacer(Modifier.width(14.dp))
        LegendKey(TL_SERIOUS, stringResource(R.string.health_legend_flap), hatched = true)
        if (showOff) {
            Spacer(Modifier.width(14.dp))
            LegendKey(MaterialTheme.colorScheme.outline, stringResource(R.string.health_legend_off), hatched = false)
        }
    }
}

@Composable
private fun LegendKey(color: Color, label: String, hatched: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(13.dp)) {
            drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx()))
            if (hatched) drawHatch(0f, 0f, size.width, size.height)
        }
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Detail line for a tapped live segment: coloured swatch + "service · state" and the time range /
 *  duration (or reconnect count for flap windows). */
@Composable
private fun SelectedSpanDetail(svc: String, spans: List<TimelineSpan>) {
    val context = LocalContext.current
    val span = spans.first()
    // A cluster is several events too close to draw apart. Report the whole group honestly — how many
    // there were and the period they cover — instead of silently showing only the first one, which is
    // the behaviour this replaced (and which made the other events unreachable altogether).
    if (spans.size > 1) {
        val worst = spans.maxByOrNull { severityRank(it.state) } ?: span
        val from = spans.minOf { it.startTs }
        val to = spans.maxOf { it.endTs }
        val downCount = spans.count { it.state == LaneState.DOWN }
        val flapDrops = spans.filter { isFlapState(it.state) }.sumOf { it.flapCount }
        DetailBody(
            laneColor(worst.state),
            isFlapState(worst.state),
            "${laneShortName(svc)} · " + stringResource(R.string.health_cluster_title, spans.size),
            buildString {
                append(stringResource(R.string.health_outage_span, "${hourMinuteLabel(from)} – ${hourMinuteLabel(to)}"))
                if (downCount > 0) append(" · " + stringResource(R.string.health_cluster_outages, downCount))
                if (flapDrops > 0) append(" · " + stringResource(R.string.health_detail_flap, flapDrops))
            },
        )
        return
    }
    val dur = span.endTs - span.startTs
    val range = if (dur > 60) "${hourMinuteLabel(span.startTs)} – ${hourMinuteLabel(span.endTs)}" else hourMinuteLabel(span.startTs)
    val extra = when {
        isFlapState(span.state) -> stringResource(R.string.health_detail_flap, span.flapCount)
        span.state == LaneState.DOWN || span.state == LaneState.DEGRADED -> formatDurationSec(context, dur)
        else -> null
    }
    DetailBody(laneColor(span.state), isFlapState(span.state), "${laneShortName(svc)} · ${stateLabel(svc, span.state)}", buildString {
        append(stringResource(R.string.health_outage_span, range))
        if (extra != null) append(" · $extra")
    })
}

/** Detail line for a tapped 30d day cell: coloured swatch + "service · state" and the date plus the
 *  day's headline metric (coverage for recording, drop / error count otherwise). */
@Composable
private fun SelectedDayDetail(svc: String, cell: DayCell) {
    val context = LocalContext.current
    val metricText = when (svc) {
        "recording" -> cell.coveragePct?.let { "%.1f%%".format(it) }
        "detector", "segmenter" -> if (cell.metric > 0) stringResource(R.string.health_detail_flap, cell.metric) else null
        else -> if (cell.metric > 0) stringResource(R.string.health_sum_sync_errors, cell.metric) else null
    }
    // Recording: if the NVR was off part of the day, say how much of the 24 h it actually covered —
    // an off stretch is a real footage gap, not "OK coverage".
    val coverNote = if (svc == "recording" && cell.coveredFrac < 0.98)
        stringResource(R.string.health_day_cover, formatDurationSec(context, (cell.coveredFrac * 86_400).toLong()))
    else null
    DetailBody(laneColor(cell.state), isFlapState(cell.state), "${laneShortName(svc)} · ${stateLabel(svc, cell.state)}", buildString {
        append(prettyDate(context, cell.date))
        if (coverNote != null) append(" · $coverNote")
        if (metricText != null) append(" · $metricText")
    })
}

@Composable
internal fun DetailBody(swatch: Color, hatched: Boolean, title: String, sub: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(14.dp)) {
            drawRoundRect(swatch, cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx()))
            if (hatched) drawHatch(0f, 0f, size.width, size.height)
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Per-service summary card: one row per lane with a tone-coloured headline stat + a detail caption. */
@Composable
private fun SummaryCard(summaries: List<LaneSummary>, is30d: Boolean) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(
                stringResource(R.string.health_summary_section),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            summaries.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SummaryRow(s, is30d)
            }
        }
    }
}

@Composable
private fun SummaryRow(s: LaneSummary, is30d: Boolean) {
    val context = LocalContext.current
    val tone = when (s.tone) {
        SummaryTone.GOOD -> TL_OK
        SummaryTone.MID -> TL_SERIOUS
        SummaryTone.BAD -> TL_CRIT
    }
    val stat: String
    val detail: String
    when (s.svc) {
        "recording" -> {
            stat = s.coveragePct?.let { "%.1f%%".format(it) } ?: stringResource(R.string.health_stat_nodata)
            detail = when {
                is30d && s.worstDate != null ->
                    stringResource(R.string.health_sum_worst_day, prettyDate(context, s.worstDate!!), formatDurationSec(context, s.worstOutageSec))
                s.outageCount > 0 ->
                    stringResource(R.string.health_sum_rec_outages, s.outageCount, formatDurationSec(context, s.worstOutageSec))
                else -> stringResource(R.string.health_sum_rec_none)
            }
        }
        // The capture lanes and sync now lead with an uptime too, and keep their own count as the
        // caption. Reporting only "128 drops" left the two questions that matter unanswerable: how
        // long was it actually broken, and is that better or worse than yesterday?
        "detector", "segmenter" -> {
            stat = s.uptimePct?.let { "%.1f%%".format(it) } ?: stringResource(R.string.health_stat_nodata)
            val flap = if (s.flapDrops > 0)
                stringResource(R.string.health_sum_flap_drops, s.flapDrops)
            else stringResource(R.string.health_sum_flap_stable)
            detail = if (s.outageCount > 0)
                stringResource(R.string.health_sum_svc_outages, s.outageCount, formatDurationSec(context, s.worstOutageSec)) + " · " + flap
            else flap
        }
        else -> {
            stat = s.uptimePct?.let { "%.1f%%".format(it) } ?: stringResource(R.string.health_stat_nodata)
            val errs = if (s.syncErrors > 0)
                stringResource(R.string.health_sum_sync_errors, s.syncErrors)
            else stringResource(R.string.health_sum_sync_ok)
            detail = if (s.outageCount > 0)
                stringResource(R.string.health_sum_svc_outages, s.outageCount, formatDurationSec(context, s.worstOutageSec)) + " · " + errs
            else errs
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            laneShortName(s.svc),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(LANE_LABEL_W),
        )
        // An absent number must not wear a verdict. Tone-colouring "no data" made the same missing
        // value read as alarming on one row and reassuring on the next, purely from the lane's OTHER
        // metric -- which is exactly the kind of confident-looking nonsense this screen is meant to stop.
        val noData = if (s.svc == "recording") s.coveragePct == null else s.uptimePct == null
        Text(
            stat,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (noData) MaterialTheme.colorScheme.onSurfaceVariant else tone,
        )
        Spacer(Modifier.weight(1f))
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}
