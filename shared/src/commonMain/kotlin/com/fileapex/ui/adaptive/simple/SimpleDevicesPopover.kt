package com.fileapex.ui.adaptive.simple

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.domain.diagnostics.DeviceDetailsCache
import com.fileapex.domain.diagnostics.DeviceDiagnosticsFormatter
import com.fileapex.domain.presence.RouteKind
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.DeviceListRow

@Composable
internal fun SimpleDevicesPopover(
    rows: List<DeviceListRow>,
    activeDeviceId: String?,
    onSelectDevice: (String) -> Unit,
    onAddDevice: () -> Unit,
    onJoinDevice: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(22.dp),
            color = SimpleModernPalette.BackgroundDark,
            border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder),
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringRes("devices"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = SimpleModernPalette.TextPrimary
                        )
                        Text(
                            text = stringRes("devices_popover_subtitle"),
                            style = MaterialTheme.typography.bodySmall,
                            color = SimpleModernPalette.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onJoinDevice()
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SimpleModernPalette.TextPrimary)
                        ) {
                            Text(stringRes("join_short"), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                onAddDevice()
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SimpleModernPalette.AccentMint,
                                contentColor = SimpleModernPalette.AccentOnMint
                            )
                        ) {
                            Text(stringRes("pair_short"), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rows.forEach { row ->
                        DevicePopoverRow(
                            row = row,
                            selected = row.deviceId == activeDeviceId,
                            onClick = {
                                onSelectDevice(row.deviceId)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DevicePopoverRow(
    row: DeviceListRow,
    selected: Boolean,
    onClick: () -> Unit
) {
    val snapshot = remember(row.deviceId, row.online) { DeviceDetailsCache.get(row.deviceId) }
    val summary = remember(row, snapshot) {
        buildPopoverSubtitle(row, snapshot)
    }
    val versionText = (row.displayVersion ?: row.appVersion)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("docker", ignoreCase = true) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) SimpleModernPalette.PillTint else SimpleModernPalette.CardSurface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) SimpleModernPalette.AccentMint else SimpleModernPalette.CardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(if (row.online) SimpleModernPalette.AccentMint else SimpleModernPalette.TextSecondary.copy(alpha = 0.45f))
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = row.deviceName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SimpleModernPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = SimpleModernPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (versionText != null) {
                Text(
                    text = "v$versionText",
                    style = MaterialTheme.typography.labelMedium,
                    color = SimpleModernPalette.TextSecondary
                )
            }
        }
    }
}

private fun buildPopoverSubtitle(
    row: DeviceListRow,
    snapshot: com.fileapex.domain.diagnostics.PeerDeviceDiagnostics?
): String {
    if (snapshot == null) return row.subtitle
    val parts = mutableListOf<String>()
    val transport = when (row.reachedBy) {
        RouteKind.Tailnet -> "Tailscale"
        RouteKind.Iroh -> "Iroh"
        RouteKind.Lan, null -> snapshot.network?.interfaceType?.takeIf { it.isNotBlank() && it != "Unknown" } ?: if (row.online) "LAN" else "Offline"
    }
    parts += transport
    snapshot.battery?.levelPercent?.let { parts += "$it%" }
    val total = snapshot.storage?.totalBytes
    val used = snapshot.storage?.usedBytes
    if (total != null && used != null && total > used) {
        parts += "${DeviceDiagnosticsFormatter.formatBytes(total - used)} free"
    }
    return parts.joinToString(" · ")
}
