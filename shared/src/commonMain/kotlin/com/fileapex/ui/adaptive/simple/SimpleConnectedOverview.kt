package com.fileapex.ui.adaptive.simple

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.domain.presence.RouteKind
import com.fileapex.i18n.stringRes
import com.fileapex.platform.isDesktopHost
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.RouteLight
import com.fileapex.ui.DesktopHoverTooltip
import com.fileapex.ui.devices.dotColor

/**
 * Connected device action hub matching the updated Simple Home design.
 */
@Composable
internal fun SimpleConnectedOverview(
    active: DeviceListRow,
    snapshot: PeerDeviceDiagnostics?,
    reachedVia: RouteKind?,
    irohPath: String?,
    isRefreshingStatus: Boolean,
    dropHover: Boolean,
    clipboardSharingEnabled: Boolean?,
    clipboardPromptHint: String?,
    onRefreshStatus: () -> Unit,
    onChooseFilesToSend: () -> Unit,
    onBrowseDevice: () -> Unit,
    onOpenSplitView: () -> Unit,
    onShareAsLink: (() -> Unit)?,
    onClipboardAction: () -> Unit,
    onLocatePhone: () -> Unit,
    onDevicesAnchor: (Rect) -> Unit = {},
    onOpenDevices: () -> Unit = {},
    onAddDevice: () -> Unit = {},
    notificationContent: @Composable () -> Unit,
    onOpenDeviceDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPhonePeer = !PeerPlatform.isDesktop(active.os, active.platform)
    val routeLight = resolveLiveRouteLight(active = active, reachedVia = reachedVia)
    val chipText = buildCompactTrafficChipText(active = active, snapshot = snapshot)
    val statusTooltip = buildCompactStatusPill(
        active = active,
        snapshot = snapshot,
        reachedVia = reachedVia,
        irohPath = irohPath
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OverviewDeviceHeaderRow(
            deviceName = active.deviceName,
            routeLight = routeLight,
            chipText = chipText,
            statusTooltip = statusTooltip,
            isRefreshingStatus = isRefreshingStatus,
            onRefreshStatus = onRefreshStatus,
            onSwitchDevice = onOpenDevices,
            onOpenDeviceDetails = onOpenDeviceDetails
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val desktopHost = isDesktopHost()
            val layoutWidth = SimpleOverviewCardPolicy.layoutWidthDp(maxWidth.value, LocalDensity.current.fontScale)
            val twoColumns = SimpleOverviewCardPolicy.twoColumns(desktopHost, layoutWidth)
            val shareBesideDrop = onShareAsLink != null && SimpleOverviewCardPolicy.shareBesideDrop(desktopHost, layoutWidth)
            val compactCards = SimpleOverviewCardPolicy.isCompactDensity(maxWidth.value)
            val inlineClipboard = SimpleOverviewCardPolicy.clipboardStatusInline(twoColumns = twoColumns)
            val useCompactSend = SimpleOverviewCardPolicy.useCompactSendRow(desktopHost, shareBesideDrop)
            val rowGap = if (compactCards) 8.dp else 10.dp
            val cardContent: @Composable (OverviewCard, Modifier) -> Unit = { card, cardModifier ->
                when (card) {
                    OverviewCard.Browse -> BrowseActionCard(
                        deviceName = active.deviceName,
                        onSplitView = onOpenSplitView,
                        compact = compactCards,
                        modifier = cardModifier
                    )
                    OverviewCard.Share -> if (onShareAsLink != null) QuickActionTile(
                        title = stringRes("share_link_title"),
                        subtitle = stringRes("share_link_desc_short"),
                        icon = Icons.Outlined.Link,
                        onClick = onShareAsLink,
                        compact = compactCards,
                        modifier = cardModifier
                    )
                    OverviewCard.Clipboard -> ClipboardActionCard(
                        sharingEnabled = clipboardSharingEnabled,
                        promptHint = clipboardPromptHint,
                        onClick = onClipboardAction,
                        statusInline = inlineClipboard,
                        compact = compactCards,
                        modifier = cardModifier
                    )
                    OverviewCard.Locate -> QuickActionTile(
                        title = stringRes("locate_phone"),
                        subtitle = stringRes("ring_device"),
                        icon = Icons.Outlined.LocationOn,
                        onClick = onLocatePhone,
                        compact = compactCards,
                        modifier = cardModifier
                    )
                    OverviewCard.Devices -> DevicesActionCard(
                        onClick = onOpenDevices,
                        onPairClick = onAddDevice,
                        compact = compactCards,
                        modifier = cardModifier.onGloballyPositioned { onDevicesAnchor(it.boundsInWindow()) }
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
                if (shareBesideDrop) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(rowGap)
                    ) {
                        val (dropWeight, shareWeight) = SimpleOverviewCardPolicy.dropRowWeights()
                        UnifiedDropSendCard(
                            deviceName = active.deviceName,
                            hovered = dropHover,
                            enabled = active.online,
                            useCompactRow = useCompactSend,
                            compact = compactCards,
                            onChooseFiles = onChooseFilesToSend,
                            modifier = Modifier.weight(dropWeight).fillMaxHeight()
                        )
                        QuickActionTile(
                            title = stringRes("share_link_title"),
                            subtitle = stringRes("share_link_desc_short"),
                            icon = Icons.Outlined.Link,
                            onClick = onShareAsLink,
                            compact = compactCards,
                            modifier = Modifier.weight(shareWeight).fillMaxHeight()
                        )
                    }
                } else {
                    UnifiedDropSendCard(
                        deviceName = active.deviceName,
                        hovered = dropHover,
                        enabled = active.online,
                        useCompactRow = useCompactSend,
                        compact = compactCards,
                        onChooseFiles = onChooseFilesToSend
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
                    for (row in SimpleOverviewCardPolicy.cardRows(isPhonePeer, twoColumns, shareBesideDrop, shareOffered = onShareAsLink != null)) {
                        if (twoColumns) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(rowGap)
                            ) {
                                for (card in row) cardContent(card, Modifier.weight(1f).fillMaxHeight())
                                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        } else {
                            for (card in row) cardContent(card, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        if (PeerPlatform.canShareNotifications(active.os, active.platform)) {
            notificationContent()
        }

        com.fileapex.friends.ui.FriendsEntryCard()
    }
}

@Composable
private fun OverviewDeviceHeaderRow(
    deviceName: String,
    routeLight: RouteLight,
    chipText: String,
    statusTooltip: String,
    isRefreshingStatus: Boolean,
    onRefreshStatus: () -> Unit,
    onSwitchDevice: () -> Unit,
    onOpenDeviceDetails: () -> Unit
) {
    val name: @Composable (Modifier, Int) -> Unit = { nameModifier, nameLines ->
        Row(
            modifier = nameModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = deviceName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = SimpleModernPalette.TextPrimary,
                maxLines = nameLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenDeviceDetails)
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            )
            DesktopHoverTooltip(text = stringRes("simple_switch_device")) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, SimpleModernPalette.ChromeBorder, RoundedCornerShape(8.dp))
                        .clickable(onClick = onSwitchDevice),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = stringRes("simple_switch_device"),
                        tint = SimpleModernPalette.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
    val details: @Composable () -> Unit = {
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "${stringRes("device_details_stats")} >",
                style = MaterialTheme.typography.labelMedium,
                color = SimpleModernPalette.TextSecondary,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenDeviceDetails)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactTrafficStatusChip(
                    routeLight = routeLight,
                    chipText = chipText,
                    tooltipText = statusTooltip,
                    onClick = onOpenDeviceDetails
                )
                DesktopHoverTooltip(text = stringRes("refresh")) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, SimpleModernPalette.ChromeBorder, RoundedCornerShape(8.dp))
                            .clickable(enabled = !isRefreshingStatus, onClick = onRefreshStatus),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isRefreshingStatus) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.6.dp,
                                color = SimpleModernPalette.AccentMintSoft
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringRes("refresh"),
                                tint = SimpleModernPalette.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (SimpleOverviewCardPolicy.stackedHeader(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                name(Modifier.fillMaxWidth(), 2)
                details()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                name(Modifier.weight(1f), 1)
                details()
            }
        }
    }
}

@Composable
private fun CompactTrafficStatusChip(
    routeLight: RouteLight,
    chipText: String,
    tooltipText: String,
    onClick: () -> Unit
) {
    DesktopHoverTooltip(text = tooltipText) {
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClick)
                .semantics { contentDescription = tooltipText },
            shape = RoundedCornerShape(50),
            color = SimpleModernPalette.ChromeSurface,
            border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(routeLight.dotColor())
                )
                if (chipText.isNotEmpty()) {
                    Text(
                        text = chipText,
                        style = MaterialTheme.typography.labelSmall,
                        color = SimpleModernPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = stringRes("device_details_stats"),
                    tint = SimpleModernPalette.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun UnifiedDropSendCard(
    deviceName: String,
    hovered: Boolean,
    enabled: Boolean,
    useCompactRow: Boolean,
    compact: Boolean,
    onChooseFiles: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth()
) {
    val shape = RoundedCornerShape(18.dp)
    val dashColor = if (hovered) SimpleModernPalette.AccentMint else SimpleModernPalette.AccentMint.copy(alpha = 0.55f)
    val gradient = Brush.verticalGradient(
        colors = if (hovered) {
            listOf(SimpleModernPalette.DropZoneHover, SimpleModernPalette.DropZoneBottom)
        } else {
            listOf(SimpleModernPalette.DropZoneTop, SimpleModernPalette.DropZoneBottom)
        }
    )
    val verticalPadding = if (compact) 8.dp else SimpleOverviewCardPolicy.compactDropRowVerticalPaddingDp().dp
    val cardModifier = modifier
        .clip(shape)
        .background(gradient)
        .drawBehind {
            val radius = 18.dp.toPx()
            drawRoundRect(
                color = dashColor,
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(
                    width = if (hovered) 2.2.dp.toPx() else 1.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )
            )
        }
        .clickable(enabled = enabled, onClick = onChooseFiles)
    if (useCompactRow) {
        Row(
            modifier = cardModifier.padding(horizontal = if (compact) 12.dp else 14.dp, vertical = verticalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
        ) {
            OutlinedUploadArrowIcon(modifier = Modifier.size(if (compact) 18.dp else 20.dp))
            Text(
                text = stringRes("send_files_to_device", deviceName),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SimpleModernPalette.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onChooseFiles,
                enabled = enabled,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 6.dp else 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SimpleModernPalette.AccentMint,
                    contentColor = SimpleModernPalette.AccentOnMint
                )
            ) {
                Text(stringRes("choose_files"), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    } else {
        Column(
            modifier = cardModifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedUploadArrowIcon(modifier = Modifier.size(18.dp))
                Text(
                    text = stringRes("send_files_to_device", deviceName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SimpleModernPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onChooseFiles,
                enabled = enabled,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SimpleModernPalette.AccentMint,
                    contentColor = SimpleModernPalette.AccentOnMint
                )
            ) {
                Text(stringRes("choose_files"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
