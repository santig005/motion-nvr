package com.famviva.camara.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.BatterySample
import com.famviva.camara.data.axisTimeLabel
import com.famviva.camara.data.clockLabel
import com.famviva.camara.data.epochLabel
import com.famviva.camara.data.estimateBatteryEtaMinutes
import com.famviva.camara.data.evaluateBatteryForecast
import com.famviva.camara.data.formatEta

/**
 * Battery-level over time, from the app's own local time series: every ~20-min NVR heartbeat, the
 * ones the app saw live plus the ones it backfilled from the NVR's battery.jsonl. Reachable by tapping
 * the camera status line. Holes (NVR silent, or history from before the backfill) show as breaks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BatteryScreen(vm: MainViewModel, nav: NavHostController, camera: String) {
    val context = LocalContext.current
    val samples = vm.batterySamples(camera)
    val health = vm.cameraHealth.firstOrNull { it.camera == camera }
    val nowPct = samples.lastOrNull()?.battery ?: health?.battery
    val charging = samples.lastOrNull()?.charging ?: (health?.charging == true)
    // Prefer the NVR's own ETA; fall back to an app-side estimate from the collected history so an
    // estimate appears even before the NVR's rolling regression is ready.
    val etaMin = health?.etaMinutes ?: estimateBatteryEtaMinutes(samples)
    val eta = etaMin?.let { formatEta(context, it) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.battery_title)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (nowPct != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.battery_now, nowPct),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(10.dp))
                    val suffix = when {
                        charging -> "⚡ " + stringResource(R.string.battery_charging)
                        eta != null -> "~$eta"
                        else -> null
                    }
                    if (suffix != null) {
                        Text(suffix, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                // Forecast clock time = last reading's timestamp + ETA (only while discharging).
                val lastEpoch = samples.lastOrNull()?.epochSec
                if (!charging && etaMin != null && lastEpoch != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.battery_forecast, clockLabel(lastEpoch + etaMin * 60L)),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(20.dp))
            }

            if (samples.size < 2) {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.battery_history_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                var rangeDays by rememberSaveable { mutableStateOf(1) }   // 1/3/7 days, 0 = all
                val nowS = System.currentTimeMillis() / 1000
                val chartSamples = if (rangeDays <= 0) samples
                    else samples.filter { it.epochSec >= nowS - rangeDays.toLong() * 86_400L }

                BatteryRangeChips(rangeDays) { rangeDays = it }
                Spacer(Modifier.height(8.dp))
                if (chartSamples.size < 2) {
                    Text(
                        stringResource(R.string.battery_history_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    BatteryGraph(chartSamples, Modifier.fillMaxWidth().height(240.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.battery_minmax, chartSamples.minOf { it.battery }, chartSamples.maxOf { it.battery }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Forecast accuracy is scored over the FULL history (not just the visible range).
                Spacer(Modifier.height(20.dp))
                ForecastAccuracyCard(evaluateBatteryForecast(samples))
            }
        }
    }
}

/**
 * How close the battery-life forecast has been. Scores each past NVR prediction against the discharge
 * that actually followed it (see [evaluateBatteryForecast]). Until enough predictions can be checked,
 * shows a "collecting" note so it's clear the data is being recorded now for later.
 */
@Composable
private fun ForecastAccuracyCard(accuracy: com.famviva.camara.data.ForecastAccuracy?) {
    val context = LocalContext.current
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.forecast_accuracy_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            if (accuracy == null) {
                Text(
                    stringResource(R.string.forecast_accuracy_collecting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Text(
                stringResource(R.string.forecast_accuracy_error, formatEta(context, accuracy.meanAbsErrorMin)),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                pluralStringResource(R.plurals.forecast_checked, accuracy.count, accuracy.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Direction of the bias, only when it's more than a rounding wobble (~10 min).
            val bias = accuracy.meanSignedErrorMin
            if (kotlin.math.abs(bias) >= 10) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(
                        if (bias > 0) R.string.forecast_accuracy_optimistic else R.string.forecast_accuracy_pessimistic,
                        formatEta(context, kotlin.math.abs(bias)),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            accuracy.improving?.let { improving ->
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(if (improving) R.string.forecast_accuracy_improving else R.string.forecast_accuracy_worsening),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (improving) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatteryRangeChips(selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            1 to R.string.battery_range_24h,
            3 to R.string.battery_range_3d,
            7 to R.string.battery_range_7d,
            0 to R.string.battery_range_all,
        ).forEach { (days, res) ->
            FilterChip(
                selected = selected == days,
                onClick = { onSelect(days) },
                label = { Text(stringResource(res)) },
            )
        }
    }
}

/** Finds the sample index nearest (by time) to a touch x within the plot area. */
private fun nearestSampleIndex(px: Float, width: Float, leftPad: Float, samples: List<BatterySample>, tMin: Long, span: Long): Int {
    val frac = ((px - leftPad) / (width - leftPad).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val target = tMin + (frac * span).toLong()
    return samples.indices.minByOrNull { kotlin.math.abs(samples[it].epochSec - target) } ?: 0
}

/**
 * Interactive battery-over-time graph: line + filled area, Y axis (0/50/100 %) and X axis (time
 * ticks) labels, and a scrub crosshair — drag across it to read the exact time + % of any point
 * (shown in the readout line above). Single series, so the title carries identity (no legend).
 */
@Composable
private fun BatteryGraph(samples: List<BatterySample>, modifier: Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val tMin = samples.first().epochSec
    val span = (samples.last().epochSec - tMin).coerceAtLeast(1L)
    val longSpan = span > 172_800L                      // > ~2 days -> date ticks instead of clock
    var selIdx by remember(samples) { mutableStateOf<Int?>(null) }

    Column(modifier) {
        val sel = selIdx?.let { samples.getOrNull(it) }
        Text(
            text = if (sel != null) "${epochLabel(sel.epochSec)} · ${sel.battery}%"
                else stringResource(R.string.battery_scrub_hint),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (sel != null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (sel != null) MaterialTheme.colorScheme.primary else labelColor,
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().weight(1f).pointerInput(samples) {
                awaitEachGesture {
                    val leftPad = 34.dp.toPx()
                    val w = size.width.toFloat()
                    val down = awaitFirstDown()
                    selIdx = nearestSampleIndex(down.position.x, w, leftPad, samples, tMin, span)
                    do {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { c ->
                            if (c.pressed) { selIdx = nearestSampleIndex(c.position.x, w, leftPad, samples, tMin, span); c.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                    selIdx = null
                }
            },
        ) {
            val leftPad = 34.dp.toPx()
            val topPad = 8.dp.toPx()
            val bottomPad = 18.dp.toPx()
            val plotW = (size.width - leftPad).coerceAtLeast(1f)
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            fun y(pct: Int) = topPad + plotH * (1f - pct / 100f)
            fun x(t: Long) = leftPad + plotW * ((t - tMin).toFloat() / span.toFloat())

            // Y gridlines + labels (0/50/100)
            listOf(0, 25, 50, 75, 100).forEach { g ->
                drawLine(gridColor, Offset(leftPad, y(g)), Offset(size.width, y(g)), strokeWidth = 1f)
            }
            listOf(0, 50, 100).forEach { g ->
                val tl = measurer.measure("$g", style = TextStyle(color = labelColor, fontSize = 9.sp))
                drawText(tl, topLeft = Offset(leftPad - tl.size.width - 4f, y(g) - tl.size.height / 2f))
            }
            // Area + line, one run per stretch of continuous data: a hole longer than BATTERY_GAP_SEC is
            // left empty rather than bridged by a straight line that looks like a real reading.
            val pts = samples.map { Offset(x(it.epochSec), y(it.battery)) }
            com.famviva.camara.data.splitAtGaps(samples.indices.toList(), com.famviva.camara.data.BATTERY_GAP_SEC) { samples[it].epochSec }
                .forEach { run ->
                    val rp = run.map { pts[it] }
                    if (rp.size == 1) { drawCircle(lineColor, radius = 2.dp.toPx(), center = rp[0]); return@forEach }
                    val area = Path().apply {
                        moveTo(rp.first().x, topPad + plotH); rp.forEach { lineTo(it.x, it.y) }
                        lineTo(rp.last().x, topPad + plotH); close()
                    }
                    drawPath(area, fillColor)
                    val line = Path().apply {
                        moveTo(rp.first().x, rp.first().y); rp.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    drawPath(line, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            // X axis time ticks (first / middle / last)
            listOf(0, samples.size / 2, samples.size - 1).distinct().forEach { i ->
                val s = samples[i]
                val tl = measurer.measure(axisTimeLabel(s.epochSec, longSpan), style = TextStyle(color = labelColor, fontSize = 9.sp))
                val tx = (x(s.epochSec) - tl.size.width / 2f).coerceIn(leftPad, size.width - tl.size.width)
                drawText(tl, topLeft = Offset(tx, size.height - bottomPad + 3f))
            }
            // Scrub crosshair + selected point, or the latest-point dot when idle
            val idx = selIdx
            if (idx != null && idx in pts.indices) {
                val p = pts[idx]
                drawLine(lineColor.copy(alpha = 0.5f), Offset(p.x, topPad), Offset(p.x, topPad + plotH), strokeWidth = 1.5.dp.toPx())
                drawCircle(lineColor, radius = 4.5.dp.toPx(), center = p)
                drawCircle(Color.White, radius = 2.dp.toPx(), center = p)
            } else {
                drawCircle(lineColor, radius = 3.dp.toPx(), center = pts.last())
            }
        }
    }
}
