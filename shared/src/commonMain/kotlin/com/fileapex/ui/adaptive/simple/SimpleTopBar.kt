package com.fileapex.ui.adaptive.simple

import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.di.FileApexServices
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.i18n.stringRes
import com.fileapex.platform.isDesktopHost
import com.fileapex.ui.DesktopHoverTooltip
import com.fileapex.ui.ExplorerHeaderCommands
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.ExplorerViewModeToggle
import com.fileapex.ui.NavDockPositionToggle
import com.fileapex.ui.QueuedFilesButton
import com.fileapex.ui.SelectHeaderButton
import com.fileapex.ui.adaptive.JadedRaisedTile
import com.fileapex.ui.explorerIcon
import com.fileapex.ui.theme.fileApexChromeBottomEdge
import com.fileapex.ui.theme.fileApexChromeContainerColor
import com.fileapex.ui.theme.fileApexChromeContentColor
import com.fileapex.ui.theme.fileApexFloatingChrome
import com.fileapex.ui.theme.fileApexHeaderActionTint
import com.fileapex.ui.theme.fileApexHeaderTitleStyle
import com.fileapex.ui.theme.fileApexTileTint
import com.fileapex.ui.theme.isFileApexCleanCurved
import com.fileapex.ui.theme.isFileApexSimpleModern
import com.fileapex.ui.theme.isFileApexTiledChrome
import com.fileapex.ui.tools.FavoritesHeaderButton
import com.fileapex.ui.tools.ToolsHeaderButton

@Composable
internal fun SimpleTopBar(
    leftDrawerOpen: Boolean,
    onToggleLeftDrawer: () -> Unit,
    onCloseLeftDrawer: () -> Unit,
    /** Null leaves the Bulletin Board button out. */
    bulletinUnreadCount: Int?,
    onOpenNotes: () -> Unit,
    showAlertTicker: Boolean,
    onOpenTransferQueue: () -> Unit,
    explorerCommands: ExplorerHeaderCommands?,
    showViewModeToggle: Boolean,
    onRefreshExplorer: (() -> Unit)?,
    explorerRefreshing: Boolean
) {
    val explorerViewMode by FileApexServices.settings.explorer.viewMode.collectAsState()
    val tint = fileApexHeaderActionTint(onChromeBar = true)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .fileApexChromeBottomEdge()
            .then(
                if (isFileApexCleanCurved()) {
                    Modifier.fileApexFloatingChrome(
                        fileApexChromeContainerColor(),
                        outer = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    )
                } else {
                    Modifier.background(fileApexChromeContainerColor())
                }
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "FileApex",
            style = fileApexHeaderTitleStyle(),
            color = fileApexChromeContentColor()
        )
        if (SimpleTopBarPolicy.showLeftMenuButton) {
            Spacer(modifier = Modifier.width(10.dp))
            DesktopHoverTooltip(text = stringRes("menu_toggle")) {
                val menuShape = RoundedCornerShape(10.dp)
                val activeSimple = leftDrawerOpen && isFileApexSimpleModern()
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(menuShape)
                        .background(if (activeSimple) SimpleTopBarHomeStyle.activeContainerColor else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (activeSimple) SimpleTopBarHomeStyle.activeBorderColor else SimpleModernPalette.ChromeBorder,
                            shape = menuShape
                        )
                        .clickable(onClick = onToggleLeftDrawer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Menu,
                        contentDescription = stringRes("menu_toggle"),
                        tint = if (activeSimple) SimpleTopBarHomeStyle.activeIconColor else tint,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            if (showAlertTicker) {
                com.fileapex.ui.adaptive.HeaderAlertTicker(onOpenNotes)
            }
        }
        val liveStats by TransferActivityGuard.statsFlow.collectAsState()
        if (liveStats.isActive) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.18f))
                    .clickable(onClick = onOpenTransferQueue)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    progress = { liveStats.progress },
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(6.dp))
                val rateText = buildList {
                    if (liveStats.speedFormatted.isNotBlank()) add(liveStats.speedFormatted)
                    if (liveStats.etaFormatted.isNotBlank()) add(liveStats.etaFormatted)
                    add("${(liveStats.progress * 100).toInt().coerceIn(0, 100)}%")
                }.joinToString(" • ")
                Text(
                    text = rateText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = fileApexChromeContentColor()
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
        }
        DesktopHoverTooltip(text = stringRes("tooltip_queue")) {
            QueuedFilesButton(onClick = onOpenTransferQueue, iconTint = tint)
        }
        explorerCommands?.let { commands ->
            SimpleExplorerHeaderActions(
                commands = commands,
                tint = tint
            )
            if (showViewModeToggle && !commands.isSelectionMode) {
                val viewTooltip = stringRes(if (explorerViewMode == ExplorerViewMode.List) "switch_to_grid" else "switch_to_list")
                DesktopHoverTooltip(text = viewTooltip) {
                    ExplorerViewModeToggle(
                        viewMode = explorerViewMode,
                        onToggle = {
                            FileApexServices.settings.explorer.setViewMode(explorerViewMode.toggled())
                        },
                        includeSplit = false,
                        iconTint = tint,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }
        if (onRefreshExplorer != null) {
            TopBarRefreshButton(
                refreshing = explorerRefreshing,
                tint = tint,
                onClick = onRefreshExplorer
            )
        }
        if (bulletinUnreadCount != null) {
            TopBarBulletinButton(
                unreadCount = bulletinUnreadCount,
                tint = tint,
                onClick = onOpenNotes
            )
        }
        if (isDesktopHost()) {
            NavDockPositionToggle(
                modifier = Modifier.size(40.dp),
                iconTint = tint,
                onBeforeToggle = onCloseLeftDrawer
            )
        }
    }
}

@Composable
private fun TopBarRefreshButton(
    refreshing: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    val label = stringRes("refresh")
    DesktopHoverTooltip(text = label) {
        if (isFileApexTiledChrome()) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clickable(enabled = !refreshing, onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                JadedRaisedTile(tileSize = 28.dp) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.8.dp,
                            color = fileApexTileTint()
                        )
                    } else {
                        Icon(
                            imageVector = explorerIcon(ExplorerIcon.Refresh),
                            contentDescription = label,
                            tint = fileApexTileTint(),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        } else {
            IconButton(onClick = onClick, enabled = !refreshing, modifier = Modifier.size(40.dp)) {
                if (refreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = explorerIcon(ExplorerIcon.Refresh),
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun TopBarBulletinButton(
    unreadCount: Int,
    tint: Color,
    onClick: () -> Unit
) {
    val hasUnread = unreadCount > 0
    val label = stringRes("bulletin_board")
    DesktopHoverTooltip(text = label) {
        Box(
            modifier = Modifier.size(40.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isFileApexTiledChrome()) {
                val tileModifier = Modifier.fillMaxSize().clickable(onClick = onClick)
                Box(modifier = tileModifier, contentAlignment = Alignment.Center) {
                    if (hasUnread) {
                        val unreadShape = RoundedCornerShape(8.dp)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(unreadShape)
                                .background(SimpleModernPalette.PillTint)
                                .border(1.dp, SimpleModernPalette.AccentMint.copy(alpha = 0.55f), unreadShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Message,
                                contentDescription = label,
                                tint = SimpleModernPalette.AccentMintSoft,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else {
                        JadedRaisedTile(tileSize = 28.dp) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Message,
                                contentDescription = label,
                                tint = fileApexTileTint(),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            } else {
                IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Message,
                        contentDescription = label,
                        tint = if (hasUnread) SimpleModernPalette.AccentMintSoft else tint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            if (hasUnread) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(CircleShape)
                        .background(SimpleModernPalette.AccentMint)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                        color = SimpleModernPalette.AccentOnMint,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun SimpleExplorerHeaderActions(
    commands: ExplorerHeaderCommands,
    tint: Color,
    toolsModifier: Modifier = Modifier
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        commands.onCancelSelection?.let { onCancel ->
            TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringRes("cancel"), color = fileApexChromeContentColor(), fontWeight = FontWeight.SemiBold)
            }
        }
        SelectHeaderButton(onClick = commands.onSelect, tint = tint, active = commands.isSelectionMode)
        commands.onOpenFavorites?.let { onOpenFavorites ->
            FavoritesHeaderButton(onClick = onOpenFavorites, tint = tint)
        }
        commands.onOpenTools?.let { onOpenTools ->
            ToolsHeaderButton(
                onClick = onOpenTools,
                tint = tint,
                modifier = toolsModifier.padding(horizontal = 4.dp)
            )
        }
        commands.onPaste?.let { onPaste ->
            TextButton(onClick = onPaste, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringRes("paste"), color = fileApexChromeContentColor(), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
