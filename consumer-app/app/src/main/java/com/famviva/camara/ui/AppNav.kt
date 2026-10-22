package com.famviva.camara.ui

import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.famviva.camara.DateFilter
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.ArchiveStore
import com.famviva.camara.data.AutoDownloadMode
import com.famviva.camara.data.BatterySample
import com.famviva.camara.data.agoLabel
import com.famviva.camara.data.BlipCluster
import com.famviva.camara.data.BlipClusterEntry
import com.famviva.camara.data.BlipEntry
import com.famviva.camara.data.buildHealthTimeline
import com.famviva.camara.data.buildHealthTrend
import com.famviva.camara.data.buildServiceTimeline
import com.famviva.camara.data.buildDailyTimeline
import com.famviva.camara.data.buildWedgeStats
import com.famviva.camara.data.WEDGE_WINDOWS
import com.famviva.camara.data.Clip
import com.famviva.camara.data.ClipRecord
import com.famviva.camara.data.ClipState
import com.famviva.camara.data.clusterHealthTimeline
import com.famviva.camara.data.DailyHealth
import com.famviva.camara.data.DayCell
import com.famviva.camara.data.dateKeyOf
import com.famviva.camara.data.LaneState
import com.famviva.camara.data.LaneSummary
import com.famviva.camara.data.ServiceDayLane
import com.famviva.camara.data.ServiceDailyTimeline
import com.famviva.camara.data.ServiceLane
import com.famviva.camara.data.ServiceTimeline
import com.famviva.camara.data.SummaryTone
import com.famviva.camara.data.TrendBucket
import com.famviva.camara.data.TrendMetric
import com.famviva.camara.data.TrendPoint
import com.famviva.camara.data.TrendSeries
import com.famviva.camara.data.TimelineSpan
import com.famviva.camara.data.DayPeriod
import com.famviva.camara.data.formatDurationSec
import com.famviva.camara.data.HealthEvent
import com.famviva.camara.data.hourMinuteLabel
import com.famviva.camara.data.Outage
import com.famviva.camara.data.OutageEntry
import com.famviva.camara.data.OutageEvent
import com.famviva.camara.data.SyncStatus
import com.famviva.camara.data.axisTimeLabel
import com.famviva.camara.data.clockLabel
import com.famviva.camara.data.epochLabel
import com.famviva.camara.data.estimateBatteryEtaMinutes
import com.famviva.camara.data.evaluateBatteryForecast
import com.famviva.camara.data.formatEta
import com.famviva.camara.data.humanSize
import com.famviva.camara.data.prettyDate
import com.famviva.camara.data.relativeLabel
import com.famviva.camara.data.uploadDelayLabel
import com.famviva.camara.data.AwayMode
import com.famviva.camara.data.AwayModeStore
import com.famviva.camara.data.GeofenceManager
import com.famviva.camara.notify.AlertIntensity
import com.famviva.camara.notify.ArchiveWorker
import com.famviva.camara.notify.NotifyStore
import com.famviva.camara.media.ClipActions
import com.famviva.camara.ui.theme.status
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.launch

@Composable
fun AppNav(
    drive: com.famviva.camara.data.DriveClient,
    seenStore: com.famviva.camara.data.SeenStore,
    offlineStore: com.famviva.camara.data.OfflineStore,
    clipListCache: com.famviva.camara.data.ClipListCache,
    batteryHistory: com.famviva.camara.data.BatteryHistoryStore,
    favoritesStore: com.famviva.camara.data.FavoritesStore,
    catalogStore: com.famviva.camara.data.CatalogStore,
    thumbArchive: com.famviva.camara.data.ThumbArchive,
    tokenProvider: suspend () -> String,
    deepLinkRoute: String? = null,
    onDeepLinkHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    val vm: MainViewModel = viewModel(
        factory = MainViewModel.Factory(
            drive, seenStore, offlineStore, clipListCache, batteryHistory, favoritesStore, catalogStore, thumbArchive,
            com.famviva.camara.data.CameraRegistryStore(LocalContext.current.applicationContext), tokenProvider,
            LocalContext.current.applicationContext.let { app ->
                { health -> com.famviva.camara.data.CameraConfigStore(app).followNvrHosts(health) }
            },
        ),
    )

    // Returning to the foreground refetches when the in-memory data has gone stale. Without this,
    // reopening from background never refreshes (the first-composition load only runs once), so the
    // health banner would judge hours-old data against the current clock -> false "not reporting".
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START &&
                vm.shouldResumeRefresh(System.currentTimeMillis() / 1000)
            ) {
                vm.load()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A tapped notification asks for a screen (e.g. "live"): push it on top of "days" so Back
    // still returns to the event list. Consumed once so it doesn't re-fire on recomposition.
    LaunchedEffect(deepLinkRoute) {
        if (deepLinkRoute != null) {
            nav.navigate(deepLinkRoute)
            onDeepLinkHandled()
        }
    }

    // The bottom bar shows only on the four top-level destinations (not on player/storage/away/etc.).
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val onTop = TopTab.entries.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (onTop) {
                AppBottomBar(currentRoute) { route -> navigateTab(nav, route) }
            }
        },
    ) { innerPadding ->
        // Only the bottom inset matters here: each screen owns its own top bar / status-bar inset,
        // so applying the full padding would double it. This inset keeps content clear of the bar.
        Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = nav,
            startDestination = "days",
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
        composable("days") { DaysScreen(vm, nav) }
        composable("health") { HealthScreen(vm, nav, drive) }
        composable("live") { LiveScreen(nav, labelOf = vm::displayName, enabledOf = vm::isCameraEnabled) }
        composable("live/{cam}") {
            LiveScreen(nav, it.arguments?.getString("cam"), labelOf = vm::displayName, enabledOf = vm::isCameraEnabled)
        }
        composable("away_settings") { AwayModeScreen(nav) }
        composable("camera_settings") { CameraSettingsScreen(vm, nav) }
        composable(
            "camera_settings/{cam}?name={name}",
            arguments = listOf(navArgument("name") { nullable = true; defaultValue = null }),
        ) { CameraEditScreen(vm, nav, it.arguments?.getString("cam") ?: NEW_CAMERA, it.arguments?.getString("name")) }
        composable("live_logs") { LiveLogScreen(nav) }
        composable("favorites") { FavoritesScreen(vm, nav, tokenProvider) }
        composable("history") { HistoryScreen(vm, nav, tokenProvider) }
        composable("storage") { StorageScreen(vm, nav) }
        composable("battery/{camera}") { entry ->
            BatteryScreen(vm, nav, entry.arguments?.getString("camera").orEmpty())
        }
        composable("storage_day/{section}/{day}") { entry ->
            val section = entry.arguments?.getString("section")
                ?.let { runCatching { StorageSection.valueOf(it) }.getOrNull() } ?: StorageSection.LOCAL
            val day = entry.arguments?.getString("day").orEmpty()
            StorageDayScreen(vm, nav, section, day, tokenProvider)
        }
        composable("clips/{day}") { entry ->
            val day = entry.arguments?.getString("day").orEmpty()
            ClipsScreen(vm, nav, day, tokenProvider)
        }
        composable("player/{id}") { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val clip = vm.find(id)
            // Opening the player marks the clip as seen.
            LaunchedEffect(id) { vm.markSeen(id) }
            if (clip != null) PlayerScreen(clip, vm.localFileOrNull(clip), tokenProvider) { nav.popBackStack() }
            else CenteredText(stringResource(R.string.clip_not_found))
        }
        }
        // App-wide archive progress: a slim green bar just above the bottom bar while the archiver is
        // downloading videos (from any screen). Tap it to jump to the Storage archive controls.
        ArchiveProgressBar(
            onClick = { nav.navigate("storage") },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = innerPadding.calculateBottomPadding()),
        )
        }
    }
}

/**
 * App-wide archive progress indicator: observes [ArchiveWorker]'s WorkManager progress and shows a
 * slim green bar + "Archiving X/Y" while a run is actively downloading. Renders nothing when no
 * archive is running (returns before drawing), so it only appears during a download burst. Tapping it
 * opens the Storage archive controls.
 */
@Composable
private fun ArchiveProgressBar(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val flow = remember { WorkManager.getInstance(context).getWorkInfosByTagFlow(ArchiveWorker.TAG) }
    val infos by flow.collectAsState(initial = emptyList())
    val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING } ?: return
    val done = running.progress.getInt(ArchiveWorker.KEY_DONE, 0)
    val total = running.progress.getInt(ArchiveWorker.KEY_TOTAL, 0)
    if (total <= 0 || done >= total) return
    val green = Color(0xFF2E7D32)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { done.toFloat() / total },
                color = green,
                trackColor = green.copy(alpha = 0.20f),
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, tint = green, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.archive_progress, done, total),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * The four top-level destinations reachable from the bottom bar. Clips is the start destination
 * (home); the other three were previously buried in the ⋮ menu / a top-bar icon.
 */
private enum class TopTab(val route: String, val labelRes: Int, val icon: ImageVector) {
    CLIPS("days", R.string.tab_clips, Icons.Filled.VideoLibrary),
    LIVE("live", R.string.live_title, Icons.Filled.Videocam),
    FAVORITES("favorites", R.string.favorites_title, Icons.Filled.Star),
    HEALTH("health", R.string.health_title, Icons.Filled.MonitorHeart),
}

/** Standard state-saving tab navigation: one entry per tab on the back stack, each tab's own state
 *  saved/restored, and re-tapping the current tab is a no-op (single-top). */
private fun navigateTab(nav: NavHostController, route: String) {
    nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AppBottomBar(currentRoute: String?, onSelect: (String) -> Unit) {
    NavigationBar {
        TopTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = currentRoute == tab.route,
                onClick = { onSelect(tab.route) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.labelRes)) },
            )
        }
    }
}

/**
 * Single overflow (⋮) menu for the home screen, so the top bar stays uncluttered. Live / Favoritos /
 * Salud now live in the bottom bar; what remains here is the secondary settings: Storage, the
 * auto-download policy, the motion-alert gate (away / quiet-hours / min intensity) and the language
 * switch — each showing its current state inline with a checkmark. Refresh stays a direct icon.
 */
@Composable
private fun HomeOverflowMenu(vm: MainViewModel, nav: NavHostController, onAwayChanged: () -> Unit = {}) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    // Away/Home is read by the background poll (NewClipsWorker) straight from the store, so the menu
    // toggles it there directly — no ViewModel round-trip (same as the language switch below).
    val awayStore = remember { AwayModeStore(context) }
    var awayMode by remember { mutableStateOf(awayStore.mode) }
    var manualAway by remember { mutableStateOf(awayStore.manualAway) }

    // Quiet-hours (mute motion alerts at night) is read by the background poll straight from the
    // store, so the menu toggles it there directly — same pattern as away/language.
    val notifyStore = remember { NotifyStore(context) }
    var quietHours by remember { mutableStateOf(notifyStore.quietHours) }
    var alertLevel by remember { mutableStateOf(notifyStore.minAlertLevel) }
    var peopleOnly by remember { mutableStateOf(notifyStore.peopleOnly) }
    var detectionFrames by remember { mutableStateOf(notifyStore.detectionFrames) }

    val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val isSpanish = (if (tags.isNotEmpty()) tags else Locale.getDefault().language).startsWith("es")

    Box {
        IconButton(onClick = {
            // Re-read on open so the checkmark reflects changes made in the away-settings screen.
            awayMode = awayStore.mode
            manualAway = awayStore.manualAway
            quietHours = notifyStore.quietHours
            alertLevel = notifyStore.minAlertLevel
            peopleOnly = notifyStore.peopleOnly
            detectionFrames = notifyStore.detectionFrames
            expanded = true
        }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.menu_more))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.history_title)) },
                leadingIcon = { Icon(Icons.Filled.History, contentDescription = null) },
                onClick = { expanded = false; nav.navigate("history") },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.storage_title)) },
                leadingIcon = { Icon(Icons.Filled.Storage, contentDescription = null) },
                onClick = { expanded = false; nav.navigate("storage") },
            )
            HorizontalDivider()

            MenuSectionLabel(stringResource(R.string.auto_download_menu_title))
            fun pickDownload(target: AutoDownloadMode, toastRes: Int) {
                expanded = false
                if (vm.autoDownloadMode != target) {
                    vm.selectAutoDownloadMode(target)
                    Toast.makeText(context, context.getString(toastRes), Toast.LENGTH_SHORT).show()
                }
            }
            CheckableMenuItem(R.string.auto_download_off, selected = vm.autoDownloadMode == AutoDownloadMode.OFF) {
                pickDownload(AutoDownloadMode.OFF, R.string.auto_download_disabled_toast)
            }
            CheckableMenuItem(R.string.auto_download_wifi, selected = vm.autoDownloadMode == AutoDownloadMode.WIFI_ONLY) {
                pickDownload(AutoDownloadMode.WIFI_ONLY, R.string.auto_download_wifi_toast)
            }
            CheckableMenuItem(R.string.auto_download_data, selected = vm.autoDownloadMode == AutoDownloadMode.WIFI_AND_DATA) {
                pickDownload(AutoDownloadMode.WIFI_AND_DATA, R.string.auto_download_data_toast)
            }
            HorizontalDivider()

            MenuSectionLabel(stringResource(R.string.away_menu_title))
            fun pickManual(target: Boolean, toastRes: Int) {
                expanded = false
                awayStore.mode = AwayMode.MANUAL
                awayStore.manualAway = target
                awayMode = AwayMode.MANUAL
                manualAway = target
                // Leaving AUTO: tear down the OS geofence (MANUAL owns the state by hand).
                GeofenceManager.remove(context)
                onAwayChanged()
                Toast.makeText(context, context.getString(toastRes), Toast.LENGTH_SHORT).show()
            }
            CheckableMenuItem(R.string.away_home, selected = awayMode == AwayMode.MANUAL && !manualAway) {
                pickManual(false, R.string.away_home_toast)
            }
            CheckableMenuItem(R.string.away_away, selected = awayMode == AwayMode.MANUAL && manualAway) {
                pickManual(true, R.string.away_away_toast)
            }
            CheckableMenuItem(R.string.away_auto, selected = awayMode == AwayMode.AUTO) {
                expanded = false
                nav.navigate("away_settings")
            }
            CheckableMenuItem(R.string.quiet_hours, selected = quietHours) {
                val target = !quietHours
                notifyStore.quietHours = target
                quietHours = target
                Toast.makeText(
                    context,
                    context.getString(if (target) R.string.quiet_hours_on_toast else R.string.quiet_hours_off_toast),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            HorizontalDivider()

            // Which motion strengths are worth a push. Uses the same 1..5 intensity classification as
            // the clip-list "strong only" chip. Clips below the threshold still appear in the app.
            MenuSectionLabel(stringResource(R.string.alert_level_title))
            fun pickAlertLevel(target: AlertIntensity, toastRes: Int) {
                expanded = false
                if (notifyStore.minAlertLevel != target) {
                    notifyStore.minAlertLevel = target
                    alertLevel = target
                    Toast.makeText(context, context.getString(toastRes), Toast.LENGTH_SHORT).show()
                }
            }
            CheckableMenuItem(R.string.alert_level_all, selected = alertLevel == AlertIntensity.ALL) {
                pickAlertLevel(AlertIntensity.ALL, R.string.alert_level_all_toast)
            }
            CheckableMenuItem(R.string.alert_level_medium, selected = alertLevel == AlertIntensity.MEDIUM_PLUS) {
                pickAlertLevel(AlertIntensity.MEDIUM_PLUS, R.string.alert_level_medium_toast)
            }
            CheckableMenuItem(R.string.alert_level_strong, selected = alertLevel == AlertIntensity.STRONG) {
                pickAlertLevel(AlertIntensity.STRONG, R.string.alert_level_strong_toast)
            }
            // Phase-1 people detection: an on-device classifier over each new clip's thumbnail, gating
            // the alert to clips a person appears in. Orthogonal to the intensity levels above (which
            // filter by how MUCH moved); this filters by WHAT moved. Fails open when no model is on the
            // device, so it silently behaves like off until download-model.sh has run.
            CheckableMenuItem(R.string.alert_people_only, selected = peopleOnly) {
                val target = !peopleOnly
                notifyStore.peopleOnly = target
                peopleOnly = target
                Toast.makeText(
                    context,
                    context.getString(if (target) R.string.alert_people_only_on_toast else R.string.alert_people_only_off_toast),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            // How many frames the classifier samples per clip. More frames = fewer missed people (a
            // person present in only part of a clip), at the cost of a small mp4 fetch + N inferences.
            // 1 = the old single-thumbnail behaviour. Exposed so the trade-off can be tuned on-device.
            MenuSectionLabel(stringResource(R.string.detect_frames_title))
            listOf(1, 4, 9, 16).forEach { n ->
                DropdownMenuItem(
                    text = { Text(pluralStringResource(R.plurals.detect_frames_option, n, n)) },
                    onClick = {
                        expanded = false
                        if (notifyStore.detectionFrames != n) {
                            notifyStore.detectionFrames = n
                            detectionFrames = n
                            Toast.makeText(
                                context,
                                context.getString(R.string.detect_frames_toast, n),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    leadingIcon = {
                        if (detectionFrames == n) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                )
            }
            HorizontalDivider()

            // One-tap backfill: classify every already-archived thumbnail so the 👤 badge appears on old
            // clips too, not just ones that arrive from now on. Runs in the background, entirely local.
            DropdownMenuItem(
                text = { Text(stringResource(R.string.label_backfill)) },
                onClick = {
                    expanded = false
                    com.famviva.camara.notify.LabelBackfillWorker.enqueue(context)
                    Toast.makeText(context, context.getString(R.string.label_backfill_toast), Toast.LENGTH_SHORT).show()
                },
            )
            HorizontalDivider()

            MenuSectionLabel(stringResource(R.string.menu_language))
            CheckableMenuItem(R.string.lang_english, selected = !isSpanish) {
                expanded = false
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
            }
            CheckableMenuItem(R.string.lang_spanish, selected = isSpanish) {
                expanded = false
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("es"))
            }
        }
    }
}

/** Small section header inside a dropdown menu. */
@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** A dropdown item that shows a leading checkmark when it's the current selection. */
@Composable
private fun CheckableMenuItem(labelRes: Int, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(labelRes)) },
        onClick = onClick,
        leadingIcon = {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                Spacer(Modifier.size(24.dp))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaysScreen(vm: MainViewModel, nav: NavHostController) {
    LaunchedEffect(Unit) { if (!vm.loadedOnce) vm.load() }

    val context = LocalContext.current
    // Away state surfaced as a chip (safety-relevant, was buried in ⋮). Bumped when the overflow
    // toggles it so the chip re-reads; it also re-reads on return from the away-settings screen.
    val awayStore = remember { AwayModeStore(context) }
    var awayRefresh by remember { mutableStateOf(0) }

    val days = vm.clipsByDay()
    val totalEvents = days.sumOf { it.second.size }
    val totalBytes = days.sumOf { pair -> pair.second.sumOf { it.sizeBytes } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        fontWeight = FontWeight.Bold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                actions = {
                    // Salud (health) is now a bottom-bar tab; Live/Favoritos likewise moved out of ⋮.
                    IconButton(onClick = { vm.load() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
                    }
                    HomeOverflowMenu(vm, nav, onAwayChanged = { awayRefresh++ })
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            ChipsRow {
                DateFilter.entries.forEach { f ->
                    FilterChip(
                        selected = vm.dateFilter == f,
                        onClick = { vm.selectDateFilter(f) },
                        label = { Text(stringResource(f.labelRes)) },
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
            CameraFilterChips(vm)

            AwayModeChip(awayStore, awayRefresh) { nav.navigate("away_settings") }

            val now = System.currentTimeMillis() / 1000
            val dataFresh = vm.isDataFresh(now)
            vm.cameraHealth.forEach { h ->
                // On the home screen the whole card opens the Health screen; per-camera battery is
                // reached from inside Health (the same card there routes to the battery graph).
                CameraStatusCard(
                    h, name = vm.displayName(h.camera), disabled = !vm.isCameraEnabled(h.camera),
                    dataFresh = dataFresh, onClick = { nav.navigate("health") },
                )
            }
            DataFreshnessLine(vm, dataFresh, now) { vm.load() }

            if (vm.loadedOnce && !vm.loading) {
                val avgDelay = vm.avgUploadDelaySeconds()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.events, totalEvents, totalEvents) +
                            " · " + humanSize(totalBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (avgDelay != null) {
                        Spacer(Modifier.weight(1f))
                        Icon(
                            Icons.Filled.CloudDone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.avg_upload_delay, uploadDelayLabel(avgDelay)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = vm.loading,
                onRefresh = { vm.load() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when {
                        vm.error != null && days.isEmpty() ->
                            item {
                                Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                    ErrorBox(vm.error!!) { vm.load() }
                                }
                            }
                        days.isEmpty() && vm.loadedOnce && !vm.loading ->
                            item {
                                Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(stringResource(R.string.no_events_filter))
                                }
                            }
                        else ->
                            items(days, key = { it.first }) { (day, dayClips) ->
                                DayCard(day, dayClips, vm.newCountOf(day)) { nav.navigate("clips/$day") }
                            }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayCard(day: String, clips: List<Clip>, newCount: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    val bytes = clips.sumOf { it.sizeBytes }
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(prettyDate(context, day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    pluralStringResource(R.plurals.events, clips.size, clips.size) + " · " + humanSize(bytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (newCount > 0) {
                Badge(containerColor = MaterialTheme.colorScheme.primary) {
                    Text(pluralStringResource(R.plurals.badge_new, newCount, newCount))
                }
                Spacer(Modifier.width(8.dp))
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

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
private fun StorageScreen(vm: MainViewModel, nav: NavHostController) {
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
private fun StorageDayScreen(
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

@Composable
private fun ConfirmDialog(title: String, body: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            // Destructive action in the error colour so "Delete" reads as the consequential choice.
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipsScreen(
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

/** Starred clips across every day, newest first. Tap plays; long-press opens the actions sheet
 *  (from which a clip can be un-starred). Favorites survive batch deletes, so this is where the
 *  memorable moments live. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoritesScreen(
    vm: MainViewModel,
    nav: NavHostController,
    tokenProvider: suspend () -> String,
) {
    val context = LocalContext.current
    var token by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { token = runCatching { tokenProvider() }.getOrNull() }

    var actionClip by remember { mutableStateOf<Clip?>(null) }
    val clips = vm.favoriteClips()
    val labels = remember(clips.size) { com.famviva.camara.data.LabelStore(context).all() }

    Scaffold(
        topBar = {
            TopAppBar(
                // Top-level tab: no back arrow (the bottom bar is the way between tabs).
                title = { Text(stringResource(R.string.favorites_title)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
    ) { pad ->
      Column(Modifier.fillMaxSize().padding(pad)) {
        CameraFilterChips(vm)
        if (clips.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(48.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.favorites_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(clips, key = { it.id }) { clip ->
                    ClipCard(
                        clip = clip,
                        token = token,
                        isNew = vm.isNew(clip),
                        isDownloaded = vm.isDownloaded(clip),
                        isFavorite = true,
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
 * The full motion history from the local catalog — the UNION of Drive, the local archive and
 * metadata-only entries whose video is gone everywhere. Grouped by day, newest first. Each entry
 * carries a tier badge: ☁️ CLOUD (on Drive, streamable), ⬇️ ARCHIVED (video on this phone) or
 * 📊 METADATA_ONLY (only metrics + maybe a thumbnail survive — shown, but not playable).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryScreen(
    vm: MainViewModel,
    nav: NavHostController,
    tokenProvider: suspend () -> String,
) {
    val context = LocalContext.current
    var token by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { token = runCatching { tokenProvider() }.getOrNull() }

    // The catalog is (re)built by load(); make sure at least one load has run so a cold start seeds it.
    LaunchedEffect(Unit) { if (!vm.loadedOnce) vm.load() }

    val days = vm.catalogByDay()
    val totalEvents = days.sumOf { it.second.size }
    val metaOnly = vm.catalogMetadataOnlyCount()
    val thumbBytes = vm.thumbArchiveBytes()

    // Per-day event counts feed the calendar heatmap. Recomputed only when the catalog changes.
    val activity = remember(vm.catalog) {
        vm.catalog.mapNotNull { it.dateKey }.groupingBy { it }.eachCount()
    }
    // Month shown in the calendar (default: the most recent day with activity, else this month) and
    // the day tapped to filter the list below. Kept across rotation as plain strings.
    var monthKey by rememberSaveable {
        mutableStateOf((days.firstOrNull()?.first?.let { YearMonth.from(LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE)) } ?: YearMonth.now()).toString())
    }
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
    val month = runCatching { YearMonth.parse(monthKey) }.getOrDefault(YearMonth.now())

    val shownDays = selectedDay?.let { sel -> days.filter { it.first == sel } } ?: days

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            CameraFilterChips(vm)
            if (days.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.history_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "__calendar__") {
                        MonthCalendar(
                            month = month,
                            activity = activity,
                            selectedDay = selectedDay,
                            // Changing month clears a stale selection so the list never shows a day
                            // from a month the calendar isn't displaying.
                            onPrev = { monthKey = month.minusMonths(1).toString(); selectedDay = null },
                            onNext = { monthKey = month.plusMonths(1).toString(); selectedDay = null },
                            onSelectDay = { day -> selectedDay = if (selectedDay == day) null else day },
                        )
                    }
                    item(key = "__history_header__") {
                        Column {
                            Text(
                                stringResource(R.string.history_intro),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.history_summary, totalEvents, metaOnly) +
                                    if (thumbBytes > 0) " · " + stringResource(R.string.history_thumbs_footprint, humanSize(thumbBytes)) else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // A day tapped on the calendar filters the list to that day, with a clear chip.
                    selectedDay?.let { sel ->
                        item(key = "__filter_$sel") {
                            AssistChip(
                                onClick = { selectedDay = null },
                                label = { Text(stringResource(R.string.history_showing_day, prettyDate(context, sel))) },
                                trailingIcon = { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    shownDays.forEach { (day, records) ->
                        item(key = "day_$day") {
                            Text(
                                prettyDate(context, day),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        items(records, key = { it.name }) { record ->
                            HistoryRow(
                                record = record,
                                token = token,
                                camera = record.camera.takeIf { vm.multiCamera }?.let(vm::displayName),
                                // Playable while the video is reachable — streamed from Drive (CLOUD)
                                // or from the local archive (ARCHIVED), even after Drive purged it.
                                // vm.find() resolves the Drive id or the base name to a playable clip.
                                onClick = if (record.playable) {
                                    { nav.navigate("player/${record.driveFileId ?: record.name}") }
                                } else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact month calendar / activity heatmap for the History screen: each day is shaded by how many
 * motion events it had (deeper = busier), so the whole month's pattern reads at a glance. ‹ › page
 * months; tapping a day with activity filters the list below to it. A brand-neutral single-hue ramp
 * (the theme primary at increasing opacity) keeps it legible in light and dark; the day number stays
 * the label so shading is never the only signal.
 */
@Composable
private fun MonthCalendar(
    month: YearMonth,
    activity: Map<String, Int>,
    selectedDay: String?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelectDay: (String) -> Unit,
) {
    val firstDow = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    val today = LocalDate.now()
    val monthLabel = month.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
        .replaceFirstChar { it.uppercase() } + " " + month.year

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrev) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.cal_prev_month))
                }
                Text(
                    monthLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(onClick = onNext) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.cal_next_month))
                }
            }
            // Weekday header, ordered by the locale's first day of week.
            Row(Modifier.fillMaxWidth()) {
                for (i in 0..6) {
                    val dow = firstDow.plus(i.toLong())
                    Text(
                        dow.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            val daysInMonth = month.lengthOfMonth()
            val lead = ((month.atDay(1).dayOfWeek.value - firstDow.value) + 7) % 7
            val rows = (lead + daysInMonth + 6) / 7
            var dayNum = 1
            for (week in 0 until rows) {
                Row(Modifier.fillMaxWidth()) {
                    for (col in 0..6) {
                        val idx = week * 7 + col
                        if (idx < lead || dayNum > daysInMonth) {
                            Box(Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val d = dayNum
                            val date = month.atDay(d)
                            val dateKey = date.format(DateTimeFormatter.BASIC_ISO_DATE)
                            val count = activity[dateKey] ?: 0
                            CalendarDayCell(
                                day = d,
                                count = count,
                                isToday = date == today,
                                isSelected = dateKey == selectedDay,
                                onClick = if (count > 0) ({ onSelectDay(dateKey) }) else null,
                                modifier = Modifier.weight(1f),
                            )
                            dayNum++
                        }
                    }
                }
            }
        }
    }
}

/** One calendar cell: primary-tinted by activity bucket, outlined if today, ringed if selected. */
@Composable
private fun CalendarDayCell(
    day: Int,
    count: Int,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val alpha = when {
        count == 0 -> 0f
        count <= 2 -> 0.18f
        count <= 6 -> 0.34f
        count <= 15 -> 0.55f
        else -> 0.80f
    }
    val shape = RoundedCornerShape(6.dp)
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .clip(shape)
            .background(primary.copy(alpha = alpha))
            .then(
                when {
                    isSelected -> Modifier.border(2.dp, primary, shape)
                    isToday -> Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    else -> Modifier
                },
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$day",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (alpha >= 0.5f) Color.White else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** One history entry: thumbnail (local archive → Drive preview → placeholder), time, intensity and a
 *  tier badge. Tappable to play only when [onClick] is non-null (i.e. the video is still reachable);
 *  a metadata-only entry shows a "video no disponible" caption and doesn't react to taps. */
@Composable
private fun HistoryRow(record: ClipRecord, token: String?, camera: String? = null, onClick: (() -> Unit)?) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                HistoryThumb(record, token)
                if (onClick != null) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.32f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.action_play),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        record.time,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.weight(1f))
                    ClipStateBadge(record.state)
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    camera?.let { CameraTag(it) }
                    record.period?.let {
                        Text(
                            "${it.emoji} ${stringResource(it.labelRes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    record.intensityLevel?.let { IntensityBars(it) }
                }
                Spacer(Modifier.height(3.dp))
                if (record.state == ClipState.METADATA_ONLY) {
                    Text(
                        stringResource(R.string.history_video_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (record.sizeBytes > 0) {
                    Text(
                        record.sizeMb + (record.durationLabel?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** History thumbnail: the archived local jpg first (survives Drive purges), else the Drive preview
 *  while the clip is still up there, else a muted camera glyph. Reuses the Coil + Bearer-token path. */
@Composable
private fun HistoryThumb(record: ClipRecord, token: String?) {
    val local = record.thumbLocalPath
    val driveThumb = record.driveThumbUrl
    when {
        local != null -> AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(File(local))
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        driveThumb != null && token != null -> AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(driveThumb)
                .addHeader("Authorization", "Bearer $token")
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        else -> Icon(
            Icons.Filled.Videocam,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.size(28.dp),
        )
    }
}

/** Small tier pill: ☁️ on Drive · ⬇️ on this phone · 📊 metadata only. */
@Composable
private fun ClipStateBadge(state: ClipState) {
    val (emoji, labelRes, bg, fg) = when (state) {
        ClipState.CLOUD -> Quad("☁️", R.string.clip_state_cloud, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        ClipState.ARCHIVED -> Quad("⬇️", R.string.clip_state_archived, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        ClipState.METADATA_ONLY -> Quad("📊", R.string.clip_state_metadata, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            "$emoji ${stringResource(labelRes)}",
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** Tiny 4-tuple helper so [ClipStateBadge] can destructure its per-state styling. */
private data class Quad(val emoji: String, val labelRes: Int, val bg: Color, val fg: Color)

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
private fun ClipActionsSheet(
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ClipCard(
    clip: Clip,
    token: String?,
    isNew: Boolean,
    isDownloaded: Boolean,
    isFavorite: Boolean,
    label: com.famviva.camara.data.ClipLabel? = null,
    /** Camera to tag the clip with; null hides the tag (single-camera installs). */
    camera: String? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column {
            // Large 16:9 preview with overlays (NEW, duration, play).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Muted camera glyph shown behind the thumbnail while it loads (or if none exists).
                Icon(
                    Icons.Filled.Videocam,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(40.dp),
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
                // Play button on a circular scrim so it stays legible over bright thumbnails.
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.32f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.action_play),
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                // Top-left stack: the transient NEW chip and, below it, the persistent detection badge
                // (👤 person / 🚗 vehicle / 🐾 animal) — the whole point of Phase-1, making "a person was
                // here" a visible property of the card rather than only a push notification. A person is
                // highlighted (tertiary); vehicle/animal stay a quiet dark chip. NONE/unlabelled: nothing.
                val labelBadge: Triple<String, Color, Color>? = when (label) {
                    com.famviva.camara.data.ClipLabel.PERSON ->
                        Triple("👤 " + stringResource(R.string.badge_person),
                            MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary)
                    com.famviva.camara.data.ClipLabel.VEHICLE ->
                        Triple("🚗", Color.Black.copy(alpha = 0.6f), Color.White)
                    com.famviva.camara.data.ClipLabel.ANIMAL ->
                        Triple("🐾", Color.Black.copy(alpha = 0.6f), Color.White)
                    else -> null
                }
                Column(
                    Modifier.align(Alignment.TopStart).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isNew) {
                        OverlayChip(
                            text = stringResource(R.string.overlay_new),
                            bg = MaterialTheme.colorScheme.primary,
                            fg = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    labelBadge?.let { (text, bg, fg) -> OverlayChip(text = text, bg = bg, fg = fg) }
                }
                // Tier badge: ⬇️ archived on this phone · ☁️ on Drive only. Same ☁️/⬇️ language as the
                // History view (a metadata-only clip never reaches this list — it lives in History).
                OverlayChip(
                    text = if (isDownloaded) "⬇️" else "☁️",
                    bg = Color.Black.copy(alpha = 0.6f),
                    fg = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                )
                if (isFavorite) {
                    Box(
                        Modifier.align(Alignment.BottomStart).padding(8.dp)
                            .size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = stringResource(R.string.favorite),
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                clip.durationLabel?.let { dur ->
                    OverlayChip(
                        text = dur,
                        bg = Color.Black.copy(alpha = 0.6f),
                        fg = Color.White,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    )
                }
            }
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isNew) {
                        Box(
                            Modifier.size(8.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        clip.time,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isNew) FontWeight.Bold else FontWeight.Medium,
                    )
                    Spacer(Modifier.weight(1f))
                    clip.localDateTime?.let {
                        Text(
                            relativeLabel(context, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    camera?.let { CameraTag(it) }
                    clip.period?.let {
                        Text(
                            "${it.emoji} ${stringResource(it.labelRes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    clip.intensityLevel?.let { IntensityBars(it); Spacer(Modifier.width(8.dp)) }
                    Text(
                        clip.sizeMb,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ClipLatencyLine(clip)
            }
        }
    }
}

/**
 * When recording finished vs. when the clip landed on Drive, plus the delay between them — the real
 * end-to-end upload latency, straight from Drive's modifiedTime/createdTime (no NVR change). Shown
 * only when both timestamps are available.
 */
@Composable
private fun ClipLatencyLine(clip: Clip) {
    val finished = clip.recordedFinishedTime ?: return
    val delay = clip.uploadDelaySeconds
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Filled.CloudDone,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            stringResource(
                R.string.latency_line,
                finished,
                clip.uploadedTime ?: "—",
                delay?.let { uploadDelayLabel(it) } ?: "—",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Motion-intensity indicator: 5 "signal" bars, coloured by level
 * (1 faint grey → 5 strong red). Bars above the level are dimmed.
 */
@Composable
private fun IntensityBars(level: Int) {
    // Semantic ramp (faint grey → strong red) lives in the theme, tuned per light/dark.
    val color = MaterialTheme.status.intensity[(level - 1).coerceIn(0, 4)]
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 1..5) {
            Box(
                Modifier
                    .width(3.5.dp)
                    .height((5 + i * 2).dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (i <= level) color else color.copy(alpha = 0.20f)),
            )
        }
    }
}

/** Which camera a clip came from ("📷 Camara2 · "), leading the period line; shown only with 2+ cameras. */
@Composable
private fun CameraTag(camera: String) {
    Text(
        "📷 $camera · ",
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Small pill overlaid on the thumbnail (NEW / duration). */
@Composable
private fun OverlayChip(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            text,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** "All / Pasillo Interior / Habitación": the one camera filter the whole app shares (remembered).
 *  Hidden with a single camera, so an N=1 install looks exactly as before. */
@Composable
private fun CameraFilterChips(vm: MainViewModel) {
    val ids = vm.knownCameraIds()
    if (ids.size < 2) return
    val sel = vm.effectiveCameraFilter
    ChipsRow {
        FilterChip(
            selected = sel == null,
            onClick = { vm.filterByCamera(null) },
            label = { Text(stringResource(R.string.camera_filter_all)) },
        )
        ids.forEach { id ->
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = sel == id,
                onClick = { vm.filterByCamera(id) },
                label = { Text(vm.displayName(id)) },
            )
        }
    }
}

@Composable
private fun ChipsRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(24.dp),
    ) {
        Text(stringResource(R.string.error_prefix, message), color = MaterialTheme.colorScheme.error)
        Button(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

@Composable
private fun CenteredText(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text) }
}

/** Home/Away chip on the home screen (the state was previously only reachable through ⋮). Tapping
 *  opens the away settings. [refresh] is bumped by the overflow menu so the label re-reads after a
 *  change made there; it also re-reads whenever this screen re-enters composition. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwayModeChip(store: AwayModeStore, refresh: Int, onClick: () -> Unit) {
    val (mode, away) = remember(refresh) {
        val m = store.mode
        m to when (m) {
            AwayMode.MANUAL -> store.manualAway
            AwayMode.AUTO -> store.lastAutoAway
        }
    }
    val emoji = if (away) "🚶" else "🏠"
    val label = "$emoji ${stringResource(if (away) R.string.away_away else R.string.away_home)}" +
        if (mode == AwayMode.AUTO) " · ${stringResource(R.string.away_chip_auto)}" else ""
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        AssistChip(
            onClick = onClick,
            label = { Text(label) },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = if (away) MaterialTheme.status.warningContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            ),
        )
    }
}

/**
 * Freshness line under the health cards. When the data is fresh it reads "Actualizado HH:MM"; when
 * the last good load is old or the last refresh failed it flips to a neutral "Datos sin refrescar
 * (hace X)" — the honest, non-alarming counterpart to the "not reporting" banner (which is gated on
 * freshness, so it can't fire on stale in-memory data). Tapping the line retries the load.
 */
@Composable
private fun DataFreshnessLine(vm: MainViewModel, dataFresh: Boolean, now: Long, onRetry: () -> Unit) {
    if (vm.lastLoadOk <= 0) return          // nothing has ever loaded — the list's own states cover it
    val context = LocalContext.current
    val healthy = dataFresh && vm.error == null
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onRetry).padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (healthy) {
            Text(
                stringResource(R.string.data_updated, clockLabel(vm.lastLoadOk)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.data_stale, agoLabel(context, vm.lastLoadOk, now)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * NVR/camera status (from status.json). Shows the most serious problem as a coloured banner, or a
 * discreet info line (battery + last signal) when everything is fine.
 *
 * [dataFresh] gates the "not reporting" alarm: it only fires when the app's own data was fetched
 * recently AND the heartbeat is >3 h old. Stale in-memory data (a load from hours ago) must never
 * be judged against the current clock — that produced a false "sin reportar" while the NVR was fine.
 */
@Composable
private fun CameraStatusCard(
    h: com.famviva.camara.data.CameraHealth,
    name: String = h.camera,
    disabled: Boolean = false,
    dataFresh: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val now = System.currentTimeMillis() / 1000
    val etaTxt = h.etaLabel(context)
    val battTxt = h.battery?.let {
        "🔋 $it%${if (h.charging == true) " ⚡" else ""}" + (etaTxt?.let { e -> " · ~$e" } ?: "")
    }
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(clickMod) {
      Column {
      when {
        // Switched off in the app: not an alarm, not "not reporting" — the NVR gives it no session
        // at all. Its clips stay browsable. `h.disabled` is the NVR confirming it applied the switch.
        disabled -> StatusBanner(
            bg = MaterialTheme.colorScheme.surfaceVariant,
            fg = MaterialTheme.colorScheme.onSurfaceVariant,
            title = stringResource(R.string.status_disabled_title, name),
            body = stringResource(R.string.status_disabled_body) +
                if (h.disabled) " " + stringResource(R.string.status_disabled_applied) else "",
        )
        !h.ok -> StatusBanner(
            bg = MaterialTheme.colorScheme.errorContainer,
            fg = MaterialTheme.colorScheme.onErrorContainer,
            title = stringResource(R.string.status_down_title, name),
            body = stringResource(R.string.status_down_body),
        )
        dataFresh && h.isStale(now) -> StatusBanner(
            bg = MaterialTheme.colorScheme.errorContainer,
            fg = MaterialTheme.colorScheme.onErrorContainer,
            title = stringResource(R.string.status_stale_title, name),
            body = stringResource(R.string.status_stale_body, h.sinceLabel(context, now)),
        )
        h.recordingInSub -> StatusBanner(
            bg = MaterialTheme.status.warningContainer,
            fg = MaterialTheme.status.onWarningContainer,
            title = stringResource(R.string.status_sub_title, name),
            body = stringResource(R.string.status_sub_body),
        )
        h.recording2kUnstable() -> StatusBanner(
            bg = MaterialTheme.status.warningContainer,
            fg = MaterialTheme.status.onWarningContainer,
            title = stringResource(R.string.status_2kflap_title),
            body = stringResource(R.string.status_2kflap_body, h.rec2kDropsLastHour ?: 0),
        )
        // Ranked last among the warnings: recording is fine, but the battery gauge is dead, so the
        // low-battery and ETA alarms above can never fire. Silence here would look identical to a
        // healthy NVR, which is exactly how a drained phone went unnoticed before.
        h.batteryUnknown -> StatusBanner(
            bg = MaterialTheme.status.warningContainer,
            fg = MaterialTheme.status.onWarningContainer,
            title = stringResource(R.string.status_battunknown_title, name),
            body = stringResource(R.string.status_battunknown_body),
        )
        h.canUnplug -> StatusBanner(
            bg = MaterialTheme.colorScheme.primaryContainer,
            fg = MaterialTheme.colorScheme.onPrimaryContainer,
            title = stringResource(R.string.status_canunplug_title, name),
            body = stringResource(R.string.status_canunplug_body),
        )
        else -> Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.status_recording, name) + (battTxt?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                h.sinceLabel(context, now),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
      }
        // Battery state is rendered OUTSIDE the when so it stacks with whatever camera status is
        // shown above — a wedged or offline camera doesn't mask a low battery or critical ETA.
        if (h.etaCritical()) StatusBanner(
            bg = MaterialTheme.colorScheme.errorContainer,
            fg = MaterialTheme.colorScheme.onErrorContainer,
            title = stringResource(R.string.status_critical_title, etaTxt ?: ""),
            body = stringResource(R.string.status_critical_body),
        ) else if (h.lowBattery) StatusBanner(
            bg = MaterialTheme.status.warningContainer,
            fg = MaterialTheme.status.onWarningContainer,
            title = stringResource(R.string.status_lowbatt_title, h.battery ?: 0),
            body = stringResource(R.string.status_lowbatt_body),
        )
        // Wi-Fi signal is shown in EVERY state — especially the banner ones — because a weak link is
        // the prime suspect behind the recording drops it sits above. Hidden entirely if the NVR build
        // doesn't report it yet.
        NvrWifiRow(h)
      }
    }
}

/** One compact line with the quality word coloured (weak = error, ok = neutral, good = primary):
 *  "📶 NVR→camera link: 4 ms (p90 5) · 0% loss · 2.4 GHz · good" from the ping probe, or — on NVR
 *  builds without it — the legacy "📶 NVR Wi-Fi: −66 dBm · 2.4 GHz · weak". The probe wins because the
 *  RSSI freezes while the NVR's screen is off. Renders nothing when there's neither. */
@Composable
private fun NvrWifiRow(h: com.famviva.camara.data.CameraHealth) {
    val band = h.wifiBand?.let { " · $it" } ?: ""
    val loss = h.linkLossPct
    val (q, text) = if (loss != null) {
        val label = stringResource(R.string.wifi_link_label)
        val med = h.linkMedMs
        val p90 = h.linkP90Ms
        h.linkQuality to if (med != null && p90 != null) {
            stringResource(R.string.wifi_link_value, label, med, p90, loss, band)
        } else {
            stringResource(R.string.wifi_link_dead, label, band)
        }
    } else {
        val rssi = h.rssi ?: return
        h.wifiQuality to stringResource(R.string.wifi_nvr_value, stringResource(R.string.wifi_nvr_label), rssi, band)
    }
    q ?: return
    val (qualityRes, qualityColor) = when (q) {
        com.famviva.camara.data.WifiQuality.GOOD -> R.string.wifi_quality_good to MaterialTheme.colorScheme.primary
        com.famviva.camara.data.WifiQuality.OK -> R.string.wifi_quality_ok to MaterialTheme.colorScheme.onSurfaceVariant
        com.famviva.camara.data.WifiQuality.WEAK -> R.string.wifi_quality_weak to MaterialTheme.colorScheme.error
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 0.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            " · " + stringResource(qualityRes),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = qualityColor,
        )
    }
}

@Composable
private fun StatusBanner(bg: Color, fg: Color, title: String, body: String) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = fg)
            Text(body, style = MaterialTheme.typography.bodySmall, color = fg)
        }
    }
}

/**
 * Health screen: current camera status (reused status card), sync-pipeline health, and an outage
 * timeline built from the NVR's events.jsonl. Fetches its own data on entry (in-memory only). All of
 * events.jsonl / sync_status.json may be absent while the NVR side ships in parallel, so every part
 * degrades to an empty state rather than an error.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HealthScreen(vm: MainViewModel, nav: NavHostController, drive: com.famviva.camara.data.DriveClient) {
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
private fun serviceName(svc: String): String = when (svc) {
    "recording" -> stringResource(R.string.health_svc_recording)
    "segmenter" -> stringResource(R.string.health_svc_segmenter)
    "detector" -> stringResource(R.string.health_svc_detector)
    "sync" -> stringResource(R.string.health_svc_sync)
    "charger" -> stringResource(R.string.health_svc_charger)
    else -> svc
}

/** Wi-Fi chart windows: (span in seconds, label). The NVR keeps ~2.8 days of wifi.jsonl, so 3 days
 *  is everything there is. */
private val WIFI_HORIZONS = listOf(
    3_600L to R.string.health_horizon_1h,
    6L * 3_600L to R.string.health_horizon_6h,
    86_400L to R.string.health_horizon_24h,
    3L * 86_400L to R.string.health_horizon_3d,
)

/** The Wi-Fi trend card over the window [fromSec]..[toSec]. Prefers the ping probe (see
 *  [LinkTrendCard]) as soon as any sample in the window carries it; falls back to the legacy RSSI
 *  sparkline for NVR builds without the probe. */
@Composable
private fun WifiTrendCard(samples: List<com.famviva.camara.data.WifiSample>, fromSec: Long, toSec: Long) {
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
private fun HealthEmptyText(text: String) {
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

// ==============================================================================================
// "Cobertura por servicio" — the per-service health swimlane at the top of the Salud screen.
// Fixed status hexes (identical in light & dark, from the approved mockup). MaterialTheme.status has
// no dedicated saturated good/warn/crit fill trio, so these are used for the segment fills; the card
// chrome (track, labels, dividers) uses MaterialTheme colours so it still respects light/dark.
// ==============================================================================================
private val TL_OK = Color(0xFF0CA30C)       // grabando 2K
private val TL_WARN = Color(0xFFFAB219)     // 360p degradado / fallo transitorio
private val TL_SERIOUS = Color(0xFFEC835A)  // parpadeo (moderado)
private val TL_CRIT = Color(0xFFD03B3B)     // caído / parpadeo fuerte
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
private fun laneShortName(svc: String): String = when (svc) {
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
private enum class Sev { GOOD, WARNING, CRITICAL }

@Composable private fun sevContainer(sev: Sev): Color = when (sev) {
    Sev.CRITICAL -> MaterialTheme.colorScheme.errorContainer
    Sev.WARNING -> MaterialTheme.status.warningContainer
    Sev.GOOD -> MaterialTheme.colorScheme.surfaceVariant
}
@Composable private fun sevOn(sev: Sev): Color = when (sev) {
    Sev.CRITICAL -> MaterialTheme.colorScheme.onErrorContainer
    Sev.WARNING -> MaterialTheme.status.onWarningContainer
    Sev.GOOD -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Event-phrased outage title — says what HAPPENED ("Stopped recording"), not just the service name
 *  ("Recording"), so the user grasps it at a glance. Ongoing vs resolved changes the wording. */
@Composable
private fun outageTitle(svc: String, ongoing: Boolean): String = stringResource(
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
private fun syncReasonText(code: String?): String? = when (code) {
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
private fun ServiceCoverageSection(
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
private fun DetailBody(swatch: Color, hatched: Boolean, title: String, sub: String) {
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

/* ======================================== Camera wedges ======================================= */

/**
 * Camera-wedge KPI: how often has the camera answered ping but served no video on any channel, and
 * for how long. A wedge only clears on a physical power-cycle, so this exists to answer one question:
 * is a smart plug worth buying. Never shows a confident zero where the underlying log doesn't reach —
 * a window with no data reports "—", not 0.
 */
@Composable
private fun WedgeKpiCard(events: List<OutageEvent>, daily: List<DailyHealth>, nowSec: Long, wedgedSince: Long?) {
    val context = LocalContext.current
    val stats = remember(events, daily, nowSec, wedgedSince) {
        buildWedgeStats(events, daily, nowSec, events.minOfOrNull { it.ts }, wedgedSince)
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            if (stats.wedgedSince != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(TL_CRIT, shape = androidx.compose.foundation.shape.CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.health_wedge_now, formatDurationSec(context, nowSec - stats.wedgedSince!!)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = TL_CRIT,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                WEDGE_WINDOWS.forEachIndexed { i, w ->
                    if (i > 0) Spacer(Modifier.width(18.dp))
                    val count = stats.counts[w]
                    val color = when {
                        count == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        count == 0 -> TL_OK
                        else -> TL_CRIT
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(wedgeWindowLabelRes(w)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            count?.toString() ?: "—",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = color,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            Text(
                if (stats.episodes30d > 0)
                    stringResource(
                        R.string.health_wedge_cost,
                        stats.episodes30d,
                        formatDurationSec(context, stats.totalSec30d),
                        formatDurationSec(context, stats.worstSec30d),
                    )
                else if (stats.daysMeasured30d < 30)
                    stringResource(R.string.health_wedge_none_partial, stats.daysMeasured30d)
                else stringResource(R.string.health_wedge_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (stats.counts.values.any { it == null }) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.health_wedge_partial),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Maps a [WEDGE_WINDOWS] seconds value to its horizon label (shared with the coverage swimlane's
 *  horizon selector, since the two use the same six windows). */
private fun wedgeWindowLabelRes(sec: Long): Int = when (sec) {
    3_600L -> R.string.health_horizon_1h
    3L * 3_600L -> R.string.health_horizon_3h
    6L * 3_600L -> R.string.health_horizon_6h
    86_400L -> R.string.health_horizon_24h
    7L * 86_400L -> R.string.health_horizon_7d
    else -> R.string.health_horizon_30d
}

/* ======================================= Health trends ======================================= */

private val TREND_PLOT_H = 116.dp
private val TREND_Y_GUTTER = 36.dp

/**
 * "Is this getting better or worse?" for one service at a time.
 *
 * Deliberately ONE metric on ONE axis. Uptime% and failure counts share no scale, and drawing them
 * on the same plot would invent a correlation the data does not contain; the selector swaps the
 * series instead of stacking a second y-axis onto it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HealthTrendSection(daily: List<DailyHealth>) {
    val context = LocalContext.current
    var svc by rememberSaveable { mutableStateOf("recording") }
    var metricIdx by rememberSaveable { mutableStateOf(0) }
    var scaleIdx by rememberSaveable { mutableStateOf(1) }
    var selected by remember { mutableStateOf<Int?>(null) }

    val metric = if (metricIdx == 0) TrendMetric.UPTIME else TrendMetric.FAILURES
    val bucket = if (scaleIdx == 2) TrendBucket.WEEK else TrendBucket.DAY
    val spanDays = when (scaleIdx) { 0 -> 7; 1 -> 30; else -> 84 }
    val series = remember(daily, svc, metricIdx, scaleIdx) {
        buildHealthTrend(daily, svc, metric, bucket, spanDays)
    }
    // Changing any control invalidates whichever bucket was pinned open.
    LaunchedEffect(svc, metricIdx, scaleIdx) { selected = null }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            // One filter row per control, above the plot it scopes.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                listOf("recording", "detector", "segmenter", "sync", "wedge").forEach { id ->
                    FilterChip(
                        selected = svc == id,
                        onClick = { svc = id },
                        label = { Text(laneShortName(id)) },
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(R.string.health_trend_metric_uptime, R.string.health_trend_metric_failures)
                    .forEachIndexed { i, res ->
                        SegmentedButton(
                            selected = metricIdx == i,
                            onClick = { metricIdx = i },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                        ) { Text(stringResource(res)) }
                    }
            }
            Spacer(Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(
                    R.string.health_trend_scale_7d,
                    R.string.health_trend_scale_30d,
                    R.string.health_trend_scale_12w,
                ).forEachIndexed { i, res ->
                    SegmentedButton(
                        selected = scaleIdx == i,
                        onClick = { scaleIdx = i },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                    ) { Text(stringResource(res)) }
                }
            }
            Spacer(Modifier.height(12.dp))

            if (series.observed.isEmpty()) {
                // Honest empty state. The capture lanes and sync genuinely have no history before the
                // NVR started publishing per-service seconds, and inventing 100% for them would be the
                // same class of lie this whole change exists to remove.
                Text(
                    stringResource(R.string.health_trend_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
                return@Column
            }

            TrendHeadline(series)
            Spacer(Modifier.height(10.dp))
            TrendChart(series, selected) { selected = it }
            Spacer(Modifier.height(8.dp))
            val pick = selected?.let { series.points.getOrNull(it) }
            if (pick != null) {
                TrendPointDetail(series, pick)
            } else {
                Text(
                    stringResource(R.string.health_trend_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Hero figure (latest observed bucket) + the direction of travel. The number IS the headline; the
 *  plot below is the supporting detail, not the other way round. */
@Composable
private fun TrendHeadline(series: TrendSeries) {
    val last = series.observed.lastOrNull()?.value
    val delta = series.delta
    val isUptime = series.metric == TrendMetric.UPTIME
    // A rise in uptime is good; a rise in failures is bad. Same arrow, opposite meaning, so the
    // colour is decided by the metric rather than by the sign.
    val better = delta?.let { if (isUptime) it > 0 else it < 0 }
    val tone = when {
        delta == null || kotlin.math.abs(delta) < if (isUptime) 0.05 else 0.5 -> MaterialTheme.colorScheme.onSurfaceVariant
        better == true -> TL_OK
        else -> TL_CRIT
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            last?.let { trendValueText(series, it) } ?: stringResource(R.string.health_stat_nodata),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(10.dp))
        if (delta != null) {
            val arrow = if (delta > 0) "↑" else if (delta < 0) "↓" else "→"
            val mag = if (isUptime) "%.1f pp".format(kotlin.math.abs(delta))
                      else "%.1f".format(kotlin.math.abs(delta))
            Text(
                "$arrow $mag",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tone,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
    }
    Text(
        stringResource(R.string.health_trend_caption, series.observed.size),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun trendValueText(series: TrendSeries, v: Double): String =
    if (series.metric == TrendMetric.UPTIME) "%.1f%%".format(v) else "%.0f".format(v)

/**
 * The plot. Uptime draws as a line (a band-zoomed y-axis is the only way 99.4% vs 99.9% is legible),
 * failures as bars from a true zero. Buckets with no data are GAPS in both — never zeros, because
 * "the NVR was off" and "nothing failed" must not look identical.
 */
@Composable
private fun TrendChart(series: TrendSeries, selected: Int?, onSelect: (Int?) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val mark = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = ink)
    val isUptime = series.metric == TrendMetric.UPTIME
    val values = series.observed.mapNotNull { it.value }

    // Uptime is band-zoomed, not 0-100: at 99.x% a full-height axis is a flat line carrying no
    // information. The band snaps to one of four fixed floors (never fitted per chart) so two
    // screenshots stay comparable, and both bounds are printed on the axis so the zoom is disclosed.
    val lo = if (!isUptime) 0.0 else (values.minOrNull() ?: 100.0).let {
        when { it >= 99.0 -> 99.0; it >= 95.0 -> 95.0; it >= 90.0 -> 90.0; else -> 0.0 }
    }
    val hi = if (isUptime) 100.0 else (values.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
    val n = series.points.size

    Box(
        Modifier
            .fillMaxWidth()
            .height(TREND_PLOT_H + 18.dp)   // plot + the x-axis band, so nothing gets clipped
            .pointerInput(series) {
                detectTapGestures { off ->
                    val gutter = TREND_Y_GUTTER.toPx()
                    val w = size.width - gutter
                    if (w <= 0f || n == 0) return@detectTapGestures
                    val i = (((off.x - gutter) / w) * n).toInt().coerceIn(0, n - 1)
                    onSelect(if (selected == i) null else i)
                }
            },
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val gutter = TREND_Y_GUTTER.toPx()
            val axisH = 18.dp.toPx()
            val plotH = size.height - axisH
            val plotW = size.width - gutter
            if (plotW <= 0f || plotH <= 0f || n == 0) return@Canvas
            val span = (hi - lo).takeIf { it > 0.0 } ?: 1.0
            fun yOf(v: Double) = (plotH * (1.0 - (v - lo) / span)).toFloat().coerceIn(0f, plotH)

            // Recessive solid hairlines — never dashed, which would read as a threshold.
            for (f in listOf(0.0, 0.5, 1.0)) {
                val y = (plotH * f).toFloat()
                drawLine(grid, Offset(gutter, y), Offset(size.width, y), strokeWidth = 1f)
            }
            listOf(hi to 0f, lo to plotH).forEach { (v, y) ->
                val txt = if (isUptime) "%.0f%%".format(v) else "%.0f".format(v)
                val m = measurer.measure(txt, labelStyle)
                drawText(m, topLeft = Offset(gutter - m.size.width - 4.dp.toPx(), y - m.size.height / 2f))
            }
            // Uptime target, when the band actually contains it.
            if (isUptime && lo < 99.5) {
                val y = yOf(99.5)
                drawLine(TL_WARN.copy(alpha = 0.55f), Offset(gutter, y), Offset(size.width, y), strokeWidth = 1.5f)
            }

            val slot = plotW / n
            if (isUptime) {
                // Line + gaps. A run of consecutive observed buckets becomes one path; a null breaks it.
                var path: Path? = null
                series.points.forEachIndexed { i, pt ->
                    val v = pt.value
                    if (v == null) { path?.let { drawPath(it, mark, style = Stroke(width = 2.dp.toPx())) }; path = null; return@forEachIndexed }
                    val x = gutter + slot * i + slot / 2f
                    val y = yOf(v)
                    if (path == null) { path = Path().also { it.moveTo(x, y) } } else path!!.lineTo(x, y)
                }
                path?.let { drawPath(it, mark, style = Stroke(width = 2.dp.toPx())) }
                // Markers only when they fit; past that the line carries the shape and the endpoint
                // plus any selection stay marked, which keeps hit targets honest without a pixel mush.
                val dense = n > 14
                series.points.forEachIndexed { i, pt ->
                    val v = pt.value ?: return@forEachIndexed
                    val isLast = i == series.points.indexOfLast { it.value != null }
                    if (dense && !isLast && selected != i) return@forEachIndexed
                    val x = gutter + slot * i + slot / 2f
                    val y = yOf(v)
                    drawCircle(surface, radius = 5.dp.toPx(), center = Offset(x, y))       // 2px surface ring
                    drawCircle(mark, radius = 4.dp.toPx(), center = Offset(x, y))
                }
            } else {
                val gap = 2.dp.toPx()
                val bw = (slot - gap).coerceAtLeast(2f)
                val r = 4.dp.toPx()
                series.points.forEachIndexed { i, pt ->
                    val v = pt.value ?: return@forEachIndexed
                    val x = gutter + slot * i + gap / 2f
                    val y = yOf(v)
                    val h = plotH - y
                    if (h <= 0.5f) return@forEachIndexed
                    val c = if (selected == i) mark else mark.copy(alpha = 0.85f)
                    // Rounded data-end anchored to the baseline: a rounded cap at the top, square foot.
                    if (h > r) {
                        drawRoundRect(c, Offset(x, y), Size(bw, (2 * r).coerceAtMost(h)),
                            cornerRadius = CornerRadius(r, r))
                        drawRect(c, Offset(x, y + r), Size(bw, h - r))
                    } else {
                        drawRect(c, Offset(x, y), Size(bw, h))
                    }
                }
            }

            // Selection guide.
            selected?.let { i ->
                if (i in 0 until n) {
                    val x = gutter + slot * i + slot / 2f
                    drawLine(ink.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, plotH), strokeWidth = 1f)
                }
            }

            // X labels: first / middle / last only. One per bucket collides at 30 and 84 buckets.
            listOf(0, n / 2, n - 1).distinct().forEach { i ->
                val pt = series.points.getOrNull(i) ?: return@forEach
                val m = measurer.measure(pt.label, labelStyle)
                val x = (gutter + slot * i + slot / 2f - m.size.width / 2f)
                    .coerceIn(gutter, size.width - m.size.width)
                drawText(m, topLeft = Offset(x, plotH + 3.dp.toPx()))
            }
        }
    }
}

/** The tapped bucket, spelled out. A tooltip must never be the only way to read a value. */
@Composable
private fun TrendPointDetail(series: TrendSeries, pt: TrendPoint) {
    val context = LocalContext.current
    val range = if (series.bucket == TrendBucket.WEEK)
        stringResource(R.string.health_trend_week, prettyDate(context, pt.key))
    else prettyDate(context, pt.key)
    val value = pt.value?.let { trendValueText(series, it) } ?: stringResource(R.string.health_trend_nodata_bucket)
    DetailBody(
        MaterialTheme.colorScheme.primary,
        false,
        "${laneShortName(series.svc)} · $value",
        range + if (pt.partial) " · " + stringResource(R.string.health_trend_partial) else "",
    )
}

/**
 * Battery-level over time, from the app's own local time series: every ~20-min NVR heartbeat, the
 * ones the app saw live plus the ones it backfilled from the NVR's battery.jsonl. Reachable by tapping
 * the camera status line. Holes (NVR silent, or history from before the backfill) show as breaks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatteryScreen(vm: MainViewModel, nav: NavHostController, camera: String) {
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

