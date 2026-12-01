package com.fileapex.ui.adaptive.simple

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.di.FileApexServices
import com.fileapex.domain.diagnostics.DeviceDetailsDisplayPreferences
import com.fileapex.domain.diagnostics.DeviceDiagnosticsFormatter
import com.fileapex.domain.presence.RouteKind
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.DevicesViewModel

@Composable
internal fun SimpleDeviceDetailsPanel(
    device: DeviceListRow,
    devicesViewModel: DevicesViewModel,
    onClose: () -> Unit,
    onBrowseFiles: (DeviceListRow) -> Unit,
    onSendClip: (String) -> Unit,
    onRingDevice: (DeviceListRow) -> Unit,
    onRequestRename: (DeviceListRow) -> Unit,
    onRequestRemove: (DeviceListRow) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by devicesViewModel.uiState.collectAsState()
    val preferences by FileApexServices.settings.deviceDetailsDisplayPreferences.collectAsState(
        DeviceDetailsDisplayPreferences.defaults()
    )
    val reachedVia by FileApexServices.presenceMonitor.reachedVia.collectAsState()
    var addressText by remember(device.deviceId) { mutableStateOf("") }

    LaunchedEffect(device.deviceId) {
        devicesViewModel.requestDeviceDetails(device.deviceId, summaryOnly = false)
        val entity = FileApexServices.deviceRepository.getDevice(device.deviceId)
        val endpoint = entity?.let { FileApexServices.presenceMonitor.endpointIfOnline(it) }
        addressText = when {
            endpoint != null -> "${endpoint.host}:${endpoint.port}"
            entity != null && entity.lastKnownIp.isNotBlank() -> "${entity.lastKnownIp}:${entity.port}"
            else -> ""
        }
    }

    val details = state.deviceDetails?.takeIf { it.deviceId == device.deviceId }
    val snapshot = details?.snapshot
    val versionDisplay = (device.displayVersion ?: device.appVersion)
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("docker", ignoreCase = true) }
        ?.let { "v$it" }
    val canSendClip = SimpleDeviceDetailsPolicy.canSendClip(device)
    val canRing = SimpleDeviceDetailsPolicy.canRing(device)
    val transportLabel = when (reachedVia[device.deviceId]) {
        RouteKind.Tailnet -> "Tailscale"
        RouteKind.Iroh -> "Iroh"
        RouteKind.Lan, null -> snapshot?.network?.interfaceType?.takeIf { it.isNotBlank() && it != "Unknown" } ?: "LAN"
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(SimpleModernPalette.BackgroundDark.copy(alpha = 0.96f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringRes("device_details_stats").uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                color = SimpleModernPalette.TextSecondary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (versionDisplay != null) {
                    Text(
                        text = versionDisplay,
                        style = MaterialTheme.typography.labelMedium,
                        color = SimpleModernPalette.AccentMintSoft
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringRes("close"),
                        tint = SimpleModernPalette.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DeviceDetailsSummaryCard(device = device, snapshot = snapshot, onRequestRename = onRequestRename)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onBrowseFiles(device) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SimpleModernPalette.AccentMint,
                        contentColor = SimpleModernPalette.AccentOnMint
                    )
                ) {
                    Text(stringRes("browse_files"), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                if (canSendClip) {
                    OutlinedButton(
                        onClick = { onSendClip(device.deviceId) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 10.dp),
                        border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder)
                    ) {
                        Text(
                            stringRes("send_clip"),
                            color = SimpleModernPalette.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
            if (canRing) {
                OutlinedButton(
                    onClick = { onRingDevice(device) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder)
                ) {
                    Text(stringRes("ring_device"), color = SimpleModernPalette.TextPrimary)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringRes("device_transport"),
                    style = MaterialTheme.typography.bodySmall,
                    color = SimpleModernPalette.TextSecondary
                )
                Text(
                    text = if (addressText.isNotBlank()) "$transportLabel · $addressText" else transportLabel,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SimpleModernPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            DeviceDetailsMetricsCard(
                deviceName = device.deviceName,
                details = details,
                snapshot = snapshot,
                preferences = preferences
            )
        }

        DeviceDetailsRemoveButton(onClick = { onRequestRemove(device) })
    }
}

@Composable
private fun DeviceDetailsSummaryCard(
    device: DeviceListRow,
    snapshot: com.fileapex.domain.diagnostics.PeerDeviceDiagnostics?,
    onRequestRename: (DeviceListRow) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (device.online) SimpleModernPalette.AccentMint else SimpleModernPalette.TextSecondary)
                    )
                    Text(
                        text = stringRes(if (device.online) "status_ready" else "status_offline"),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (device.online) SimpleModernPalette.AccentMintSoft else SimpleModernPalette.TextSecondary
                    )
                }
                Text(
                    text = stringRes(SimpleDeviceDetailsPolicy.typeLabelKey(device)),
                    style = MaterialTheme.typography.labelMedium,
                    color = SimpleModernPalette.TextSecondary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = device.deviceName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SimpleModernPalette.TextPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringRes("rename"),
                    style = MaterialTheme.typography.labelLarge,
                    color = SimpleModernPalette.AccentMintSoft,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onRequestRename(device) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            val meta = buildList {
                snapshot?.battery?.levelPercent?.let { add("$it%") }
                val total = snapshot?.storage?.totalBytes
                val used = snapshot?.storage?.usedBytes
                if (total != null && used != null && total > used) {
                    add("${DeviceDiagnosticsFormatter.formatBytes(total - used)} free")
                }
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = SimpleModernPalette.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun DeviceDetailsMetricsCard(
    deviceName: String,
    details: com.fileapex.presentation.DeviceDetailsState?,
    snapshot: com.fileapex.domain.diagnostics.PeerDeviceDiagnostics?,
    preferences: DeviceDetailsDisplayPreferences
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                details == null || (details.loading && snapshot == null) -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SimpleModernPalette.AccentMintSoft
                        )
                        Text(
                            text = stringRes("getting_device_details", deviceName),
                            style = MaterialTheme.typography.bodySmall,
                            color = SimpleModernPalette.TextSecondary
                        )
                    }
                }
                snapshot == null && details.errorMessage != null -> {
                    Text(
                        text = details.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                snapshot != null -> {
                    DeviceDiagnosticsFormatter.detailFieldRows(
                        snapshot = snapshot,
                        preferences = preferences
                    ).forEach { row ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = row.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = SimpleModernPalette.TextSecondary
                            )
                            Text(
                                text = row.value,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SimpleModernPalette.TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceDetailsRemoveButton(onClick: () -> Unit) {
    val dangerBg = Color(0xFF3A1216)
    val dangerBorder = Color(0xFF7F2A33)
    val dangerInk = Color(0xFFFCA5A5)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = dangerBg,
        border = BorderStroke(1.dp, dangerBorder)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringRes("remove_device"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = dangerInk
            )
        }
    }
}
