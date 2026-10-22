package com.famviva.camara.ui

import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.AutoDownloadMode
import com.famviva.camara.data.AwayMode
import com.famviva.camara.data.AwayModeStore
import com.famviva.camara.data.GeofenceManager
import com.famviva.camara.notify.AlertIntensity
import com.famviva.camara.notify.ArchiveWorker
import com.famviva.camara.notify.NotifyStore
import java.util.Locale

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
internal fun HomeOverflowMenu(vm: MainViewModel, nav: NavHostController, onAwayChanged: () -> Unit = {}) {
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
