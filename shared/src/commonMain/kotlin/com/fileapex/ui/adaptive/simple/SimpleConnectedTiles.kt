package com.fileapex.ui.adaptive.simple

import com.fileapex.ui.motion.pressScale
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.domain.diagnostics.DeviceDiagnosticsFormatter
import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics
import com.fileapex.domain.presence.RouteKind
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.RouteLight

@Composable
internal fun BrowseActionCard(
    deviceName: String = "",
    onSplitView: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val browseTitle = SimpleOverviewCardPolicy.browseDeviceLabel(
        deviceName = deviceName,
        formattedLabel = if (deviceName.isNotBlank()) stringRes("browse_named_device", deviceName) else "",
        fallbackLabel = stringRes("browse_phone")
    )
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSplitView),
        shape = RoundedCornerShape(16.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Devices,
                    contentDescription = null,
                    tint = SimpleModernPalette.AccentMintSoft,
                    modifier = Modifier.size(if (compact) 16.dp else 18.dp)
                )
                Text(
                    text = browseTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SimpleModernPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = SimpleModernPalette.PillTint
            ) {
                Text(
                    text = stringRes("split_view_label"),
                    style = MaterialTheme.typography.labelMedium,
                    color = SimpleModernPalette.AccentMintSoft,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 3.dp else 4.dp)
                )
            }
        }
    }
}

internal fun resolveClipboardCardClickAction(
    sharingEnabled: Boolean?,
    onSendClipboard: () -> Unit,
    onPromptSetup: () -> Unit
): () -> Unit = {
    if (sharingEnabled == false) onPromptSetup() else onSendClipboard()
}

@Composable
internal fun ClipboardActionCard(
    sharingEnabled: Boolean?,
    promptHint: String?,
    onClick: () -> Unit,
    statusInline: Boolean = true,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val badgeBg = if (sharingEnabled == true) SimpleModernPalette.StatusGreenPill else SimpleModernPalette.CounterPill
    val badgeInk = if (sharingEnabled == true) SimpleModernPalette.StatusGreenText else SimpleModernPalette.TextSecondary
    val badgeText = when (sharingEnabled) {
        true -> stringRes("simple_clipboard_on")
        false -> stringRes("simple_clipboard_off")
        null -> "-"
    }
    val pressSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .pressScale(pressSource)
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = pressSource, indication = LocalIndication.current, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 11.dp else 14.dp,
                vertical = if (compact) 10.dp else if (statusInline) 12.dp else 14.dp
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else if (statusInline) 6.dp else 7.dp)
        ) {
            if (statusInline) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            tint = SimpleModernPalette.AccentMintSoft,
                            modifier = Modifier.size(if (compact) 16.dp else 18.dp)
                        )
                        Text(
                            text = stringRes("clipboard"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SimpleModernPalette.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeInk,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 3.dp else 4.dp)
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        tint = SimpleModernPalette.AccentMintSoft,
                        modifier = Modifier.size(if (compact) 16.dp else 18.dp)
                    )
                    Text(
                        text = stringRes("clipboard"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SimpleModernPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeInk,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 3.dp else 4.dp)
                    )
                }
            }
            if (!promptHint.isNullOrBlank()) {
                Text(
                    text = promptHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = SimpleModernPalette.TextSecondary
                )
            }
        }
    }
}

@Composable
internal fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SimpleModernPalette.AccentMintSoft,
                    modifier = Modifier.size(if (compact) 16.dp else 18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SimpleModernPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SimpleModernPalette.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun DevicesActionCard(
    onClick: () -> Unit,
    onPairClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(
                        imageVector = SimpleChromeIcons.devicesCardIcon,
                        contentDescription = null,
                        tint = SimpleModernPalette.AccentMintSoft,
                        modifier = Modifier.size(if (compact) 16.dp else 18.dp)
                    )
                    Text(
                        text = stringRes("devices"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SimpleModernPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onPairClick),
                    shape = RoundedCornerShape(50),
                    color = SimpleModernPalette.PillTint,
                    border = BorderStroke(1.dp, SimpleModernPalette.AccentMint.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = stringRes("pair_short"),
                        style = MaterialTheme.typography.labelMedium,
                        color = SimpleModernPalette.AccentMintSoft,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 3.dp else 4.dp)
                    )
                }
            }
            Text(
                text = stringRes("simple_devices_card_desc"),
                style = MaterialTheme.typography.bodySmall,
                color = SimpleModernPalette.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal fun resolveLiveRouteLight(
    active: DeviceListRow,
    reachedVia: RouteKind? = null
): RouteLight = when {
    !active.online -> RouteLight.Red
    reachedVia == RouteKind.Tailnet || reachedVia == RouteKind.Iroh -> RouteLight.Yellow
    reachedVia == null && (active.reachedBy == RouteKind.Tailnet || active.reachedBy == RouteKind.Iroh) -> RouteLight.Yellow
    else -> RouteLight.Green
}

internal fun buildCompactTrafficChipText(
    active: DeviceListRow,
    snapshot: PeerDeviceDiagnostics?
): String {
    val parts = mutableListOf<String>()
    snapshot?.battery?.levelPercent?.let { parts += "$it%" }
    val total = snapshot?.storage?.totalBytes
    val used = snapshot?.storage?.usedBytes
    if (total != null && used != null && total > used) {
        parts += DeviceDiagnosticsFormatter.formatBytes(total - used)
    }
    if (parts.isEmpty() && !active.online) return "Offline"
    return parts.joinToString(" · ")
}

internal fun buildCompactStatusPill(
    active: DeviceListRow,
    snapshot: PeerDeviceDiagnostics?,
    reachedVia: RouteKind? = null,
    irohPath: String? = null
): String {
    val parts = mutableListOf<String>()
    parts += if (active.online) "Online" else "Offline"
    val interfaceLabel = snapshot?.network?.interfaceType?.takeIf { it.isNotBlank() && it != "Unknown" }
    val transportLabel = when (reachedVia) {
        RouteKind.Tailnet -> "Tailscale"
        RouteKind.Iroh -> if (irohPath == "relay") "Iroh Relay" else "Iroh"
        RouteKind.Lan -> interfaceLabel ?: "LAN"
        null -> interfaceLabel
    }
    if (!transportLabel.isNullOrBlank()) parts += transportLabel
    snapshot?.battery?.levelPercent?.let { parts += "${it}% battery" }
    val total = snapshot?.storage?.totalBytes
    val used = snapshot?.storage?.usedBytes
    if (total != null && used != null && total > used) {
        parts += "${DeviceDiagnosticsFormatter.formatBytes(total - used)} free"
    }
    return parts.joinToString(" · ")
}

@Composable
internal fun OutlinedUploadArrowIcon(modifier: Modifier = Modifier) {
    val tint = SimpleModernPalette.AccentMintSoft
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val tray = Path().apply {
            moveTo(w * 0.16f, h * 0.62f)
            lineTo(w * 0.16f, h * 0.77f)
            quadraticTo(w * 0.16f, h * 0.85f, w * 0.25f, h * 0.85f)
            lineTo(w * 0.75f, h * 0.85f)
            quadraticTo(w * 0.84f, h * 0.85f, w * 0.84f, h * 0.77f)
            lineTo(w * 0.84f, h * 0.62f)
        }
        drawPath(tray, color = tint, style = stroke)
        val arrow = Path().apply {
            moveTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.50f, h * 0.17f)
            moveTo(w * 0.30f, h * 0.37f)
            lineTo(w * 0.50f, h * 0.17f)
            lineTo(w * 0.70f, h * 0.37f)
        }
        drawPath(arrow, color = tint, style = stroke)
    }
}
