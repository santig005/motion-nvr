package com.famviva.camara.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.Clip

/** Starred clips across every day, newest first. Tap plays; long-press opens the actions sheet
 *  (from which a clip can be un-starred). Favorites survive batch deletes, so this is where the
 *  memorable moments live. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FavoritesScreen(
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
