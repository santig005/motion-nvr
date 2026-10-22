package com.famviva.camara.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.navigation.NavHostController
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.ArchiveStore
import com.famviva.camara.data.Clip
import com.famviva.camara.data.humanSize
import com.famviva.camara.data.prettyDate
import com.famviva.camara.notify.ArchiveWorker
import com.famviva.camara.ui.theme.status
import kotlin.math.atan2
import kotlin.math.sqrt

/** Which storage footprint the screen is showing: the local (downloaded) cache or the full Drive
 *  footprint. Passed through navigation to the day-detail screen, so it must be a stable name. */
enum class StorageSection { LOCAL, DRIVE }

/** One donut arc. [day] is the YYYYMMDD it maps to for tap-to-open, or null for the folded "Other"
 *  wedge (which spans several days and so isn't individually navigable). */
private data class DonutSlice(val value: Long, val color: Color, val day: String?)

/**
 * Storage overview with two switchable sections:
 *  - LOCAL: what's downloaded on this device (deletable here, never touches Drive).
 *  - DRIVE: the full cloud footprint across every clip (read-only from the app).
 * Each section shows a per-day donut (top days by size, the rest folded into "Other") with a
 * labelled legend — tapping a day opens its clips, sortable by size or time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorageScreen(vm: MainViewModel, nav: NavHostController) {
    val context = LocalContext.current
    var section by rememberSaveable { mutableStateOf(StorageSection.LOCAL) }
    val palette = MaterialTheme.status.chart
    val otherColor = MaterialTheme.status.chartOther

    val isLocal = section == StorageSection.LOCAL
    val byDay = if (isLocal) vm.offlineSizeByDay() else vm.driveSizeByDay()
    val totalBytes = if (isLocal) vm.offlineTotalBytes() else vm.driveTotalBytes()

    // Largest days keep a categorical hue (fixed slot order); everything past the palette folds
    // into a single neutral "Other" slice so the donut never sprouts dozens of thin wedges.
    val ranked = byDay.sortedByDescending { it.second }
    val head = ranked.take(palette.size)
    val tailBytes = ranked.drop(palette.size).sumOf { it.second }
    val slices = buildList {
        head.forEachIndexed { i, (day, bytes) -> add(DonutSlice(bytes, palette[i], day)) }
        if (tailBytes > 0) add(DonutSlice(tailBytes, otherColor, null))
    }

    var confirmDeleteAll by remember { mutableStateOf(false) }
    var confirmDeleteDay by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.storage_title)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            StorageSectionSelector(section) { section = it }
            CameraFilterChips(vm)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(
                    if (isLocal) R.string.storage_offline_hint else R.string.storage_drive_hint,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            // Local-archive retention (Phase B): pick how many days of full video to keep on this
            // phone, see the footprint + projection, and trigger/prune the archive. On-device only.
            if (isLocal) {
                LocalArchiveCard(vm)
                Spacer(Modifier.height(12.dp))
            }

            val emptyMsg = if (isLocal) R.string.storage_empty else R.string.storage_drive_empty
            if (byDay.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(emptyMsg), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    StorageDonut(
                        slices = slices,
                        centerTop = humanSize(totalBytes),
                        centerBottom = stringResource(
                            if (isLocal) R.string.storage_section_local else R.string.storage_section_drive,
                        ),
                        // A tapped slice opens that day's clips — same destination as its legend row.
                        onSliceTap = { day -> nav.navigate("storage_day/${section.name}/$day") },
                    )
                }
                Spacer(Modifier.height(8.dp))

                // Honest headroom: average per day across the days shown, extrapolated to a month.
                // Coarse on purpose (no fake precision) — it's a "roughly this much" sense of the rate.
                val dayCount = ranked.size
                if (dayCount > 0 && totalBytes > 0) {
                    val avgPerDay = totalBytes / dayCount
                    Text(
                        stringResource(R.string.storage_headroom, humanSize(avgPerDay), humanSize(avgPerDay * 30)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                }

                // The donut folds days past the palette into a single "Other" wedge, but the legend
                // lists every day individually (each tappable/deletable). Days beyond the palette
                // share the neutral "Other" hue — they're the "Other" wedge, broken out by day.
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(ranked, key = { _, it -> it.first }) { i, (day, bytes) ->
                        StorageLegendRow(
                            color = if (i < palette.size) palette[i] else otherColor,
                            label = prettyDate(context, day),
                            bytes = bytes,
                            percent = percentLabel(context, bytes, totalBytes),
                            onClick = { nav.navigate("storage_day/${section.name}/$day") },
                            onDelete = if (isLocal) ({ confirmDeleteDay = day }) else null,
                        )
                    }
                }

                if (isLocal) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { confirmDeleteAll = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.storage_delete_all))
                    }
                } else {
                    Text(
                        stringResource(R.string.storage_drive_readonly),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }
    }

    if (confirmDeleteAll) {
        ConfirmDialog(
            title = stringResource(R.string.storage_delete_all_title),
            body = stringResource(R.string.storage_delete_all_body),
            onConfirm = { vm.deleteAllOffline(); confirmDeleteAll = false },
            onDismiss = { confirmDeleteAll = false },
        )
    }
    confirmDeleteDay?.let { day ->
        ConfirmDialog(
            title = stringResource(R.string.storage_delete_day_title, prettyDate(context, day)),
            body = stringResource(R.string.storage_delete_day_body),
            onConfirm = { vm.deleteOfflineDay(day); confirmDeleteDay = null },
            onDismiss = { confirmDeleteDay = null },
        )
    }
}

/**
 * Local-archive retention control (Phase B): a horizon picker (Off / 30..360 days) that governs how
 * much full video [com.famviva.camara.notify.ArchiveWorker] keeps on this phone — independent of
 * Drive's 30-day rotation — plus the current footprint (video + thumbnails), a rough size projection,
 * an "archive now" trigger and the single-copy caveat. Reads/writes [ArchiveStore] directly (no VM
 * plumbing), the same pattern the overflow menu uses for its own stores.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalArchiveCard(vm: MainViewModel) {
    val context = LocalContext.current
    val store = remember { ArchiveStore(context) }
    var horizon by remember { mutableStateOf(store.horizonDays) }

    fun pick(days: Int) {
        if (days == horizon) return
        store.horizonDays = days
        horizon = days
        if (days > 0) {
            ArchiveWorker.schedule(context)   // periodic catch-up
            ArchiveWorker.runNow(context)     // and start now
        } else {
            ArchiveWorker.cancel(context)     // off: stop archiving (existing local copies stay)
        }
    }

    val videoBytes = vm.localVideoBytes()
    val thumbBytes = vm.thumbArchiveBytes()
    val avgPerDay = vm.avgClipBytesPerDay()

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.archive_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.archive_horizon_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = horizon == 0,
                    onClick = { pick(0) },
                    label = { Text(stringResource(R.string.archive_off)) },
                )
                Spacer(Modifier.width(8.dp))
                ArchiveStore.HORIZONS.forEach { d ->
                    FilterChip(
                        selected = horizon == d,
                        onClick = { pick(d) },
                        label = { Text(stringResource(R.string.archive_days, d)) },
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.archive_footprint, humanSize(videoBytes), humanSize(thumbBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (horizon > 0 && avgPerDay != null) {
                Text(
                    stringResource(R.string.archive_projection, humanSize(avgPerDay * horizon), horizon),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (horizon > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.archive_caveat),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = {
                    ArchiveWorker.runNow(context)
                    Toast.makeText(context, context.getString(R.string.archive_now_toast), Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.archive_now))
                }
            }
        }
    }
}

/** "42%" / "<1%" of the total, localized. */
private fun percentLabel(context: android.content.Context, bytes: Long, total: Long): String {
    if (total <= 0) return context.getString(R.string.storage_percent, 0)
    val pct = (bytes * 100.0 / total)
    return if (pct < 1.0 && bytes > 0) context.getString(R.string.storage_percent_lt1)
    else context.getString(R.string.storage_percent, pct.toInt())
}

/** [En el teléfono] / [En Drive] two-way segmented control. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageSectionSelector(section: StorageSection, onSelect: (StorageSection) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = section == StorageSection.LOCAL,
            onClick = { onSelect(StorageSection.LOCAL) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) { Text(stringResource(R.string.storage_section_local)) }
        SegmentedButton(
            selected = section == StorageSection.DRIVE,
            onClick = { onSelect(StorageSection.DRIVE) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) { Text(stringResource(R.string.storage_section_drive)) }
    }
}

/** Donut of per-day slices with the total in the middle (Google-One style). Slices are separated
 *  by a small surface gap so adjacent days stay distinct even for colour-vision deficiencies. */
@Composable
private fun StorageDonut(
    slices: List<DonutSlice>,
    centerTop: String,
    centerBottom: String,
    onSliceTap: (String) -> Unit,
) {
    // Same total the arcs are sized against, so hit-test boundaries line up with what's drawn.
    val total = slices.sumOf { it.value }.coerceAtLeast(1L).toFloat()
    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxSize().pointerInput(slices) {
                // Map a tap to a slice: check it lands on the ring band (radius), then walk the same
                // -90°-start / clockwise sweeps the draw uses and open the matching day.
                detectTapGestures { pos ->
                    val strokePx = 30.dp.toPx()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val ringRadius = (minOf(size.width, size.height).toFloat() - strokePx) / 2f
                    val dx = pos.x - cx
                    val dy = pos.y - cy
                    val r = sqrt(dx * dx + dy * dy)
                    if (kotlin.math.abs(r - ringRadius) > strokePx / 2f + 8.dp.toPx()) return@detectTapGestures
                    // atan2 gives degrees clockwise from 3 o'clock (screen y is down); the ring starts
                    // at 12 o'clock (-90°), so rebase and normalise into [0,360).
                    val deg = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
                    var rel = (deg + 90f) % 360f
                    if (rel < 0f) rel += 360f
                    var acc = 0f
                    for (s in slices) {
                        val sweep = 360f * (s.value.toFloat() / total)
                        if (rel >= acc && rel < acc + sweep) {
                            s.day?.let(onSliceTap)
                            break
                        }
                        acc += sweep
                    }
                }
            },
        ) {
            val strokePx = 30.dp.toPx()
            val d = size.minDimension - strokePx
            val topLeft = androidx.compose.ui.geometry.Offset((size.width - d) / 2f, (size.height - d) / 2f)
            val arcSize = androidx.compose.ui.geometry.Size(d, d)
            val gap = if (slices.size > 1) 3f else 0f
            var start = -90f
            slices.forEach { s ->
                val sweep = 360f * (s.value.toFloat() / total)
                drawArc(
                    color = s.color,
                    startAngle = start + gap / 2f,
                    sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = strokePx,
                        cap = androidx.compose.ui.graphics.StrokeCap.Butt,
                    ),
                )
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centerTop, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                centerBottom,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Legend entry: colour dot + day label + share-of-total + size, with an optional delete action.
 *  The label is the direct-label mitigation for the palette's floor-band CVD/contrast — identity
 *  is never carried by colour alone. */
@Composable
private fun StorageLegendRow(
    color: Color,
    label: String,
    bytes: Long,
    percent: String,
    onClick: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            percent,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            humanSize(bytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else if (onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A single day's clips (from one storage section), sortable by size or by time; tap plays. In the
 *  On-device section each row can also be deleted individually (local copy only). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorageDayScreen(
    vm: MainViewModel,
    nav: NavHostController,
    section: StorageSection,
    day: String,
    tokenProvider: suspend () -> String,
) {
    val context = LocalContext.current
    var sortBySize by rememberSaveable { mutableStateOf(true) }
    var token by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { token = runCatching { tokenProvider() }.getOrNull() }

    val isLocal = section == StorageSection.LOCAL
    val base = if (isLocal) vm.clipsOf(day).filter { vm.isDownloaded(it) } else vm.clipsOf(day)
    val clips = if (sortBySize) base.sortedByDescending { it.sizeBytes } else base.sortedByDescending { it.name }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(prettyDate(context, day)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            ChipsRow {
                FilterChip(
                    selected = sortBySize,
                    onClick = { sortBySize = true },
                    label = { Text(stringResource(R.string.storage_sort_size)) },
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = !sortBySize,
                    onClick = { sortBySize = false },
                    label = { Text(stringResource(R.string.storage_sort_time)) },
                )
            }
            if (clips.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.storage_day_empty_local), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    items(clips, key = { it.id }) { clip ->
                        StorageClipRow(
                            clip = clip,
                            token = token,
                            downloaded = vm.isDownloaded(clip),
                            onClick = { nav.navigate("player/${clip.id}") },
                            // Local section: remove just this clip's device copy (Drive untouched).
                            onDelete = if (isLocal) ({ vm.deleteOfflineCopy(clip) }) else null,
                        )
                    }
                }
            }
        }
    }
}

/** Compact clip row for the storage day detail: thumbnail, time, period, intensity, size, offline
 *  marker, and (for the on-device section) a per-clip delete. */
@Composable
private fun StorageClipRow(
    clip: Clip,
    token: String?,
    downloaded: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(64.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Videocam,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.size(20.dp),
            )
            val thumb = clip.thumbUrl
            if (thumb != null && token != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(thumb)
                        .addHeader("Authorization", "Bearer $token")
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(clip.time, style = MaterialTheme.typography.titleSmall)
            clip.period?.let {
                Text(
                    stringResource(it.labelRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        clip.intensityLevel?.let { IntensityBars(it); Spacer(Modifier.width(12.dp)) }
        if (downloaded) {
            Icon(
                Icons.Filled.DownloadDone,
                contentDescription = stringResource(R.string.overlay_offline),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            humanSize(clip.sizeBytes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
