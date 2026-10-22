package com.famviva.camara.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.famviva.camara.R
import com.famviva.camara.data.axisTimeLabel

/** Wi-Fi chart windows: (span in seconds, label). The NVR keeps ~2.8 days of wifi.jsonl, so 3 days
 *  is everything there is. */
internal val WIFI_HORIZONS = listOf(
    3_600L to R.string.health_horizon_1h,
    6L * 3_600L to R.string.health_horizon_6h,
    86_400L to R.string.health_horizon_24h,
    3L * 86_400L to R.string.health_horizon_3d,
)

/** The Wi-Fi trend card over the window [fromSec]..[toSec]. Prefers the ping probe (see
 *  [LinkTrendCard]) as soon as any sample in the window carries it; falls back to the legacy RSSI
 *  sparkline for NVR builds without the probe. */
@Composable
internal fun WifiTrendCard(samples: List<com.famviva.camara.data.WifiSample>, fromSec: Long, toSec: Long) {
    val inWindow = remember(samples, fromSec) { samples.filter { it.ts >= fromSec } }
    val link = remember(inWindow) { inWindow.filter { it.linkLossPct != null } }
    when {
        link.isNotEmpty() -> LinkTrendCard(link, fromSec, toSec)
        inWindow.any { it.rssi != null } -> RssiTrendCard(inWindow, fromSec, toSec)
        else -> {
            HealthEmptyText(stringResource(R.string.wifi_trend_empty_range))
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** x position of [ts] in a chart [width] wide spanning [fromSec]..[toSec] (newest at the right). */
private fun timeX(ts: Long, fromSec: Long, toSec: Long, width: Float): Float =
    ((ts - fromSec).toFloat() / (toSec - fromSec).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f) * width

/** Phone->camera link trend: p90 latency on a log scale with loss marks along the bottom — the two
 *  things that actually preceded the 2026-09-22 drop storm (the RSSI stayed flat through it). */
@Composable
private fun LinkTrendCard(recent: List<com.famviva.camara.data.WifiSample>, fromSec: Long, toSec: Long) {
    val last = recent.last()
    val dash = "—"
    val worstP90 = recent.maxOfOrNull { if (it.linkLossPct == 100) Int.MAX_VALUE else it.linkP90Ms ?: 0 }
    val lossy = recent.count { (it.linkLossPct ?: 0) > 0 }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                stringResource(
                    R.string.wifi_link_trend_stats,
                    last.linkP90Ms?.let { "$it ms" } ?: dash,
                    last.linkLossPct ?: 0,
                    worstP90?.let { if (it == Int.MAX_VALUE) dash else "$it ms" } ?: dash,
                    lossy,
                    recent.size,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            LinkSparkline(recent, fromSec, toSec, Modifier.fillMaxWidth().height(96.dp))
            WifiTimeAxis(fromSec, toSec)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.wifi_link_trend_caption, recent.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(10.dp))
}

/** p90 sparkline on a fixed log scale 1..1000 ms (a healthy 5 ms and a bad 370 ms both stay legible),
 *  on a real time axis (newest at the right), with a reference line at the 150 ms weak threshold. A
 *  sample with no reply at all pins to the top. Loss draws as red bars up from the bottom, height ∝ %
 *  lost. Stretches with no samples (NVR down, phone off) are left empty, not bridged. */
@Composable
private fun LinkSparkline(samples: List<com.famviva.camara.data.WifiSample>, fromSec: Long, toSec: Long, modifier: Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val weakColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
    val lossColor = MaterialTheme.colorScheme.error
    androidx.compose.foundation.Canvas(modifier) {
        fun y(ms: Int?): Float {
            val v = (ms ?: 1000).coerceIn(1, 1000)
            return (1f - kotlin.math.log10(v.toFloat()) / 3f) * size.height
        }
        fun x(s: com.famviva.camara.data.WifiSample) = timeX(s.ts, fromSec, toSec, size.width)
        val yWeak = y(150)
        drawLine(weakColor, Offset(0f, yWeak), Offset(size.width, yWeak), strokeWidth = 2f)
        samples.forEach { s ->
            val loss = s.linkLossPct ?: 0
            if (loss > 0) {
                val h = size.height * 0.35f * (loss.coerceAtMost(100) / 100f).coerceAtLeast(0.12f)
                drawLine(lossColor, Offset(x(s), size.height), Offset(x(s), size.height - h), strokeWidth = 3f)
            }
        }
        com.famviva.camara.data.splitAtGaps(samples, com.famviva.camara.data.WIFI_GAP_SEC) { it.ts }.forEach { run ->
            val pts = run.map { Offset(x(it), y(if (it.linkLossPct == 100) null else it.linkP90Ms)) }
            if (pts.size == 1) { drawCircle(lineColor, radius = 2.5f, center = pts[0]); return@forEach }
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, lineColor, style = Stroke(width = 3f))
        }
    }
}

/** Start / end labels under a Wi-Fi sparkline, so a 1 h window and a 3-day one don't look alike. */
@Composable
private fun WifiTimeAxis(fromSec: Long, toSec: Long) {
    val long = toSec - fromSec > 86_400L
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(fromSec, toSec).forEach {
            Text(
                axisTimeLabel(it, long),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Legacy trend for NVR builds without the ping probe: a sparkline of rssi (dBm) over the window,
 *  with now/min/max and a reference line at the weak threshold (−70 dBm). */
@Composable
private fun RssiTrendCard(samples: List<com.famviva.camara.data.WifiSample>, fromSec: Long, toSec: Long) {
    val recent = remember(samples) { samples.filter { it.rssi != null } }
    val rssis = recent.mapNotNull { it.rssi }
    val cur = rssis.lastOrNull() ?: 0
    val mn = rssis.minOrNull() ?: 0
    val mx = rssis.maxOrNull() ?: 0
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                stringResource(R.string.wifi_trend_stats, cur, mn, mx),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            WifiSparkline(recent, fromSec, toSec, Modifier.fillMaxWidth().height(96.dp))
            WifiTimeAxis(fromSec, toSec)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.wifi_trend_caption, recent.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(10.dp))
}

/** rssi sparkline on a fixed −90..−40 dBm scale (so two days are comparable), on a real time axis
 *  (newest at the right), with a thin reference line at the −70 dBm weak threshold. Holes stay empty. */
@Composable
private fun WifiSparkline(samples: List<com.famviva.camara.data.WifiSample>, fromSec: Long, toSec: Long, modifier: Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val weakColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
    androidx.compose.foundation.Canvas(modifier) {
        val minR = -90f
        val maxR = -40f
        fun y(r: Int): Float =
            (1f - ((r.coerceIn(-90, -40) - minR) / (maxR - minR))) * size.height
        // Weak-threshold reference at −70 dBm.
        val yWeak = y(-70)
        drawLine(weakColor, Offset(0f, yWeak), Offset(size.width, yWeak), strokeWidth = 2f)
        com.famviva.camara.data.splitAtGaps(samples, com.famviva.camara.data.WIFI_GAP_SEC) { it.ts }.forEach { run ->
            val pts = run.map { Offset(timeX(it.ts, fromSec, toSec, size.width), y(it.rssi ?: -90)) }
            if (pts.size == 1) { drawCircle(lineColor, radius = 2.5f, center = pts[0]); return@forEach }
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, lineColor, style = Stroke(width = 3f))
        }
    }
}
