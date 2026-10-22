package com.famviva.camara.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.navigation.NavHostController
import androidx.work.WorkInfo
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.Clip
import com.famviva.camara.data.DayPeriod
import com.famviva.camara.data.prettyDate
import com.famviva.camara.data.uploadDelayLabel
import com.famviva.camara.media.ClipActions
import com.famviva.camara.ui.theme.status
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClipsScreen(
    vm: MainViewModel,
    nav: NavHostController,
    day: String,
    tokenProvider: suspend () -> String,
) {
    val context = LocalContext.current
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var periodName by rememberSaveable { mutableStateOf<String?>(null) }
    var strongOnly by rememberSaveable { mutableStateOf(false) }
    var newOnly by rememberSaveable { mutableStateOf(false) }
    var peopleOnly by rememberSaveable { mutableStateOf(false) }
    val selectedPeriod = periodName?.let { name -> DayPeriod.entries.firstOrNull { it.name == name } }

    // Token to authorize thumbnail loading and downloads (Drive).
    var token by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { token = runCatching { tokenProvider() }.getOrNull() }

    // Clip selected with a long press (for the share/download menu).
    var actionClip by remember { mutableStateOf<Clip?>(null) }

    // Persisted people-detection verdicts for the 👤 badge. Read once per day view (a background label
    // pass or backfill shows up on the next entry — good enough; no need to observe live).
    val labels = remember(day) { com.famviva.camara.data.LabelStore(context).all() }
    // Live progress of a running history-labelling pass, so tapping "Label history" shows a moving bar
    // (newest clips first) instead of leaving the user wondering whether anything is happening.
    val backfillInfos by com.famviva.camara.notify.LabelBackfillWorker.progressFlow(context)
        .collectAsState(initial = emptyList())

    val dayClips = vm.clipsOf(day)
    val clips = dayClips
        .filter { selectedPeriod == null || it.period == selectedPeriod }
        .filter { !strongOnly || (it.intensityLevel ?: 0) >= 4 }
        .filter { !newOnly || vm.isNew(it) }
        // Only clips the on-device classifier tagged as a person. An unlabelled clip (not classified
        // yet) is treated as "not a person" here — the filter shows what was actually detected.
        .filter { !peopleOnly || labels[it.name.removeSuffix(".mp4")] == com.famviva.camara.data.ClipLabel.PERSON }
        .let { list -> if (newestFirst) list.sortedByDescending { it.name } else list.sortedBy { it.name } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(prettyDate(context, day)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = { newestFirst = !newestFirst }) {
                        Icon(
                            if (newestFirst) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                            contentDescription = stringResource(
                                if (newestFirst) R.string.sort_newest_first else R.string.sort_oldest_first,
                            ),
                        )
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            backfillInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }?.let { info ->
                BackfillProgress(
                    done = info.progress.getInt(com.famviva.camara.notify.LabelBackfillWorker.KEY_DONE, 0),
                    total = info.progress.getInt(com.famviva.camara.notify.LabelBackfillWorker.KEY_TOTAL, 0),
                )
            }
            CameraFilterChips(vm)
            ChipsRow {
                FilterChip(
                    selected = selectedPeriod == null,
                    onClick = { periodName = null },
                    label = { Text(stringResource(R.string.period_all)) },
                )
                Spacer(Modifier.width(8.dp))
                DayPeriod.entries.forEach { p ->
                    FilterChip(
                        selected = selectedPeriod == p,
                        onClick = { periodName = if (selectedPeriod == p) null else p.name },
                        label = { Text("${p.emoji} ${stringResource(p.labelRes)}") },
                    )
                    Spacer(Modifier.width(8.dp))
                }
                // Content filters (combine with the period filter): only strong motion / only unseen.
                FilterChip(
                    selected = strongOnly,
                    onClick = { strongOnly = !strongOnly },
                    label = { Text(stringResource(R.string.filter_strong_only)) },
                    leadingIcon = if (strongOnly) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = newOnly,
                    onClick = { newOnly = !newOnly },
                    label = { Text(stringResource(R.string.filter_new_only)) },
                    leadingIcon = if (newOnly) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                )
                Spacer(Modifier.width(8.dp))
                // People-only: the payoff of Phase-1 detection on the browsing side — hide the shadows/
                // insects/vegetation and show just the clips a person was actually in.
                FilterChip(
                    selected = peopleOnly,
                    onClick = { peopleOnly = !peopleOnly },
                    label = { Text(stringResource(R.string.filter_people_only)) },
                    leadingIcon = if (peopleOnly) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                )
            }

            // Day storyboard: a chronological thumbnail scrub of the whole day (ignores the filters/
            // sort above so it's always the full picture). Tap a frame to jump straight to its clip.
            if (dayClips.isNotEmpty()) {
                DayFilmstrip(dayClips, token) { clip -> nav.navigate("player/${clip.id}") }
            }

            PullToRefreshBox(
                isRefreshing = vm.loading,
                onRefresh = { vm.load() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (dayClips.isNotEmpty()) {
                        item(key = "__analytics__") {
                            DayAnalyticsCard(dayClips, selectedPeriod)
                        }
                    }
                    if (clips.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.no_events_period))
                            }
                        }
                    } else {
                        items(clips, key = { it.id }) { clip ->
                            ClipCard(
                                clip = clip,
                                token = token,
                                isNew = vm.isNew(clip),
                                isDownloaded = vm.isDownloaded(clip),
                                isFavorite = vm.isFavorite(clip),
                                label = labels[clip.name.removeSuffix(".mp4")],
                                camera = clip.camera.takeIf { vm.multiCamera }?.let(vm::displayName),
                                onClick = { nav.navigate("player/${clip.id}") },
                                onLongClick = { actionClip = clip },
                            )
                        }
                    }
                }
            }
        }
    }

    actionClip?.let { clip ->
        ClipActionsSheet(
            clip = clip,
            token = token,
            isDownloaded = vm.isDownloaded(clip),
            isFavorite = vm.isFavorite(clip),
            onToggleFavorite = { vm.toggleFavorite(clip) },
            onRemoveOffline = { vm.deleteOfflineCopy(clip) },
            onDismiss = { actionClip = null },
        )
    }
}

/**
 * Horizontal thumbnail filmstrip for a day: one small frame per clip in chronological order, a quick
 * visual scrub of the whole day. Reuses the exact Coil + Bearer-token thumbnail path the list rows
 * use (Drive's own jpg via [Clip.thumbUrl]); a clip with no thumbnail yet shows its HH:MM instead.
 * Tapping a frame opens that clip's player.
 */
@Composable
private fun DayFilmstrip(clips: List<Clip>, token: String?, onClipClick: (Clip) -> Unit) {
    val strip = remember(clips) { clips.sortedBy { it.name } }   // chronological, oldest -> newest
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(strip, key = { it.id }) { clip ->
            FilmstripFrame(clip, token) { onClipClick(clip) }
        }
    }
}

/** One filmstrip frame: a fixed 72x40 thumbnail (or a HH:MM placeholder) with the time caption. */
@Composable
private fun FilmstripFrame(clip: Clip, token: String?, onClick: () -> Unit) {
    val hhmm = clip.time.take(5)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            Modifier.width(72.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val thumb = clip.thumbUrl
            if (thumb != null && token != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(thumb)
                        .addHeader("Authorization", "Bearer $token")
                        .crossfade(true)
                        .build(),
                    contentDescription = hhmm,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    hhmm,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            hhmm,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Tiny 4-tuple helper so [ClipStateBadge] can destructure its per-state styling. */
internal data class Quad(val emoji: String, val labelRes: Int, val bg: Color, val fg: Color)

/** One hour bucket of a day: how many events happened and their average motion intensity (1..5). */
private data class HourBin(val hour: Int, val count: Int, val avgIntensity: Int?)

private fun binClipsByHour(clips: List<Clip>): List<HourBin> {
    val byHour = clips.filter { it.hour != null }.groupBy { it.hour!! }
    return (0..23).map { h ->
        val cs = byHour[h].orEmpty()
        val ints = cs.mapNotNull { it.intensityLevel }
        HourBin(h, cs.size, if (ints.isEmpty()) null else ints.average().roundToInt())
    }
}

/**
 * Per-day activity analytics: a 24-hour histogram of how events are distributed across the day.
 * Bar height = number of events that hour; bar colour = the hour's average motion intensity (the
 * app's faint→strong ramp). When a time-of-day period is selected, its hours stay lit and the rest
 * dim, so the chart doubles as context for the filter below.
 */
@Composable
private fun DayAnalyticsCard(dayClips: List<Clip>, selectedPeriod: DayPeriod?) {
    val context = LocalContext.current
    val bins = remember(dayClips) { binClipsByHour(dayClips) }
    val peak = bins.maxByOrNull { it.count }?.takeIf { it.count > 0 }
    val avgDelay = remember(dayClips) {
        dayClips.mapNotNull { it.uploadDelaySeconds }.let { if (it.isEmpty()) null else it.sum() / it.size }
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.analytics_activity_by_hour),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (peak != null) {
                Text(
                    stringResource(
                        R.string.analytics_peak,
                        context.getString(R.string.analytics_hour_range, peak.hour, (peak.hour + 1) % 24),
                        peak.count,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (avgDelay != null) {
                Text(
                    stringResource(R.string.avg_upload_delay_day, uploadDelayLabel(avgDelay)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            EventDistributionChart(bins, selectedPeriod, Modifier.fillMaxWidth().height(120.dp))
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(0, 6, 12, 18, 24).forEach {
                    Text(
                        "${it}h",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            IntensityLegend()
        }
    }
}

/** 24-bar histogram; height = event count, colour = average intensity, dimmed outside [selected]. */
@Composable
private fun EventDistributionChart(bins: List<HourBin>, selectedPeriod: DayPeriod?, modifier: Modifier) {
    val ramp = MaterialTheme.status.intensity
    val fallback = MaterialTheme.colorScheme.primary
    val baseline = MaterialTheme.colorScheme.outlineVariant
    val maxCount = (bins.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val slot = w / 24f
        val barW = slot * 0.6f
        drawLine(
            baseline,
            androidx.compose.ui.geometry.Offset(0f, h),
            androidx.compose.ui.geometry.Offset(w, h),
            strokeWidth = 1f,
        )
        bins.forEach { b ->
            if (b.count <= 0) return@forEach
            val inSel = selectedPeriod == null || b.hour in selectedPeriod.range
            val x = b.hour * slot + (slot - barW) / 2f
            val barH = (h - 2f) * (b.count.toFloat() / maxCount)
            val color = (b.avgIntensity?.let { ramp[(it - 1).coerceIn(0, 4)] } ?: fallback)
                .copy(alpha = if (inSel) 1f else 0.25f)
            drawRoundRect(
                color = color,
                topLeft = androidx.compose.ui.geometry.Offset(x, h - barH),
                size = androidx.compose.ui.geometry.Size(barW, barH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW * 0.4f, barW * 0.4f),
            )
        }
    }
}

/** Small faint→strong colour key so the intensity encoding on the histogram is decodable. */
@Composable
private fun IntensityLegend() {
    val ramp = MaterialTheme.status.intensity
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.intensity_low),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        ramp.forEach { c ->
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(c))
            Spacer(Modifier.width(3.dp))
        }
        Spacer(Modifier.width(3.dp))
        Text(
            stringResource(R.string.intensity_high),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Bottom sheet with actions (share / download) for a clip; shown on long press. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClipActionsSheet(
    clip: Clip,
    token: String?,
    isDownloaded: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onRemoveOffline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = { if (!working) onDismiss() }) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                "${prettyDate(context, clip.dateKey ?: "")} · ${clip.time}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            // Local-only, no token needed: star/unstar to protect it from batch deletes.
            SheetAction(
                stringResource(if (isFavorite) R.string.action_favorite_remove else R.string.action_favorite_add),
            ) {
                onToggleFavorite()
                onDismiss()
            }
            // Doesn't need a token: it only touches the local (device) copy, never Drive.
            if (isDownloaded) {
                SheetAction(stringResource(R.string.action_remove_offline)) {
                    onRemoveOffline()
                    onDismiss()
                }
            }
            if (working || token == null) {
                Row(
                    Modifier.fillMaxWidth().padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text(stringResource(if (token == null) R.string.authorizing else R.string.processing))
                }
            } else {
                val shareFailed = stringResource(R.string.share_failed)
                val downloadFailed = stringResource(R.string.download_failed)
                SheetAction(stringResource(R.string.action_share)) {
                    scope.launch {
                        working = true
                        val ok = ClipActions.shareClip(context, clip, token)
                        working = false
                        if (ok) onDismiss()
                        else Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
                    }
                }
                SheetAction(stringResource(R.string.action_download)) {
                    scope.launch {
                        working = true
                        val path = ClipActions.saveToGallery(context, clip, token)
                        working = false
                        Toast.makeText(
                            context,
                            if (path != null) context.getString(R.string.saved_to, path) else downloadFailed,
                            Toast.LENGTH_LONG,
                        ).show()
                        if (path != null) onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

/** A thin banner with a determinate bar while the history-labelling backfill runs (newest clips
 *  first). Shows "done/total" so a few-hundred-clip pass visibly moves instead of looking stuck; it
 *  disappears on its own when the worker finishes. */
@Composable
private fun BackfillProgress(done: Int, total: Int) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.backfill_running),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.weight(1f))
                if (total > 0) {
                    Text(
                        "$done/$total",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { done.toFloat() / total.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())   // indeterminate until total is known
            }
        }
    }
}
