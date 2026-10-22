package com.famviva.camara.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.famviva.camara.R
import com.famviva.camara.data.Clip
import com.famviva.camara.data.relativeLabel
import com.famviva.camara.data.uploadDelayLabel
import com.famviva.camara.ui.theme.status

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ClipCard(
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
internal fun IntensityBars(level: Int) {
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
internal fun CameraTag(camera: String) {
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
