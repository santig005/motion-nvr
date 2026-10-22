package com.famviva.camara.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.famviva.camara.MainViewModel
import com.famviva.camara.R
import com.famviva.camara.data.agoLabel
import com.famviva.camara.data.clockLabel
import com.famviva.camara.data.AwayMode
import com.famviva.camara.data.AwayModeStore
import com.famviva.camara.ui.theme.status

/** Home/Away chip on the home screen (the state was previously only reachable through ⋮). Tapping
 *  opens the away settings. [refresh] is bumped by the overflow menu so the label re-reads after a
 *  change made there; it also re-reads whenever this screen re-enters composition. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AwayModeChip(store: AwayModeStore, refresh: Int, onClick: () -> Unit) {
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
internal fun DataFreshnessLine(vm: MainViewModel, dataFresh: Boolean, now: Long, onRetry: () -> Unit) {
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
internal fun CameraStatusCard(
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
