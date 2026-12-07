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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.friends.FriendsHub
import com.fileapex.friends.ui.FriendsUi
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.DeviceListRow
import com.fileapex.ui.adaptive.SimpleDestination

@Composable
internal fun SimpleLeftDrawerContent(
    destination: SimpleDestination,
    bulletinUnreadCount: Int,
    rows: List<DeviceListRow>,
    activeDeviceId: String?,
    onSelectDestination: (SimpleDestination) -> Unit,
    onOpenSplitView: () -> Unit,
    onOpenNotes: () -> Unit,
    onCheckBatteries: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onInspectDevice: (String) -> Unit,
    onSendClipboardTo: (String) -> Unit,
    onRingDevice: (DeviceListRow) -> Unit,
    onAddDevice: () -> Unit,
    onJoinDevice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val friends by FriendsHub.friends.collectAsState()
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(SimpleModernPalette.BackgroundDark.copy(alpha = 0.94f))
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DrawerNavRow(
                icon = Icons.Outlined.Home,
                label = stringRes("home"),
                selected = destination == SimpleDestination.Home,
                onClick = { onSelectDestination(SimpleDestination.Home) }
            )
            DrawerNavRow(
                icon = Icons.Outlined.Folder,
                label = stringRes("local_files"),
                selected = destination == SimpleDestination.LocalFiles,
                onClick = { onSelectDestination(SimpleDestination.LocalFiles) }
            )
            DrawerNavRow(
                icon = Icons.Outlined.SwapHoriz,
                label = stringRes("split_view_label"),
                trailingText = stringRes("split_view_local_remote"),
                selected = destination == SimpleDestination.Browse,
                onClick = onOpenSplitView
            )
            DrawerNavRow(
                icon = Icons.AutoMirrored.Outlined.Message,
                label = stringRes("bulletin_board"),
                badgeCount = bulletinUnreadCount,
                selected = false,
                onClick = onOpenNotes
            )
            DrawerNavRow(
                icon = Icons.Outlined.Settings,
                label = stringRes("settings"),
                selected = destination == SimpleDestination.Settings,
                updateDot = com.fileapex.ui.settingsIconShowsUpdateDot(),
                onClick = { onSelectDestination(SimpleDestination.Settings) }
            )
        }

        HorizontalDivider(color = SimpleModernPalette.ChromeBorder.copy(alpha = 0.4f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringRes("devices"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SimpleModernPalette.TextPrimary
            )
            Text(
                text = stringRes("batteries_short"),
                style = MaterialTheme.typography.labelLarge,
                color = SimpleModernPalette.AccentMintSoft,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCheckBatteries)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            rows.forEach { row ->
                DrawerDeviceRow(
                    row = row,
                    selected = row.deviceId == activeDeviceId,
                    onClick = { onSelectDevice(row.deviceId) },
                    onInfo = { onInspectDevice(row.deviceId) },
                    onClipboard = { onSendClipboardTo(row.deviceId) },
                    onRing = { onRingDevice(row) }
                )
            }
            if (FriendsHub.available && friends.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringRes("paired_friends"),
                    style = MaterialTheme.typography.labelMedium,
                    color = SimpleModernPalette.TextSecondary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
                friends.forEach { friend ->
                    DrawerFriendRow(
                        label = friend.label,
                        onClick = { FriendsUi.open() }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onAddDevice,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SimpleModernPalette.AccentMint,
                    contentColor = SimpleModernPalette.AccentOnMint
                )
            ) {
                Text(
                    text = stringRes("pair_short"),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            OutlinedButton(
                onClick = onJoinDevice,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SimpleModernPalette.TextPrimary)
            ) {
                Text(
                    text = stringRes("join_short"),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DrawerNavRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    trailingText: String? = null,
    badgeCount: Int = 0,
    updateDot: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (selected) SimpleModernPalette.PillTint else Color.Transparent
    val border = if (selected) BorderStroke(1.dp, SimpleModernPalette.AccentMint.copy(alpha = 0.4f)) else null
    val contentColor = if (selected) SimpleModernPalette.AccentMintSoft else SimpleModernPalette.TextPrimary
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = SimpleModernPalette.TextSecondary
                )
            }
            if (updateDot) com.fileapex.ui.UpdateAvailableDot()
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                        .clip(CircleShape)
                        .background(SimpleModernPalette.AccentMint)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        color = SimpleModernPalette.AccentOnMint,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerDeviceRow(
    row: DeviceListRow,
    selected: Boolean,
    onClick: () -> Unit,
    onInfo: () -> Unit,
    onClipboard: () -> Unit,
    onRing: () -> Unit
) {
    val actions = SimpleDrawerDeviceActionsPolicy.actionsFor(row)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) SimpleModernPalette.PillTint else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, SimpleModernPalette.AccentMint.copy(alpha = 0.45f)) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (row.online) SimpleModernPalette.AccentMint else SimpleModernPalette.TextSecondary.copy(alpha = 0.45f))
            )
            Text(
                text = row.deviceName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = SimpleModernPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (actions.info) {
                DrawerActionIcon(Icons.Outlined.Info, stringRes("info"), onInfo)
            }
            if (actions.clipboard) {
                DrawerActionIcon(Icons.Outlined.ContentPaste, stringRes("send_clipboard"), onClipboard)
            }
            if (actions.ring) {
                DrawerActionIcon(Icons.AutoMirrored.Outlined.VolumeUp, stringRes("ring_device"), onRing)
            }
        }
    }
}

@Composable
private fun DrawerFriendRow(
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(SimpleModernPalette.AccentMintSoft)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = SimpleModernPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DrawerActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .border(1.dp, SimpleModernPalette.ChromeBorder.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = SimpleModernPalette.AccentMintSoft,
            modifier = Modifier.size(14.dp)
        )
    }
}
