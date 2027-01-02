package com.fileapex.ui.adaptive

import com.fileapex.i18n.stringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.LocalKineticStyle
import com.fileapex.data.settings.traits
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fileapex.ui.HomeTab
import com.fileapex.ui.theme.fileApexChromeContainerColor
import com.fileapex.ui.theme.isFileApexCleanCurved
import com.fileapex.ui.theme.fileApexChromeContentColor
import com.fileapex.ui.theme.fileApexNavSelectedBackgroundColor
import com.fileapex.ui.theme.fileApexNavSelectedIconColor
import com.fileapex.ui.theme.fileApexNavSelectedTextColor
import com.fileapex.ui.theme.fileApexNavUnselectedIconColor
import com.fileapex.ui.theme.fileApexNavUnselectedTextColor
import com.fileapex.ui.theme.fileApexNavigationRailItemColors
import com.fileapex.ui.theme.CleanModernPalette
import com.fileapex.ui.theme.isFileApexCleanModern
import com.fileapex.platform.isDesktopHost
import com.fileapex.ui.DesktopHoverTooltip
import com.fileapex.ui.dropfiles.DropFilesRailItem

@Composable
fun FileApexNavigationRail(
    selected: HomeTab,
    onDevices: () -> Unit,
    onFiles: () -> Unit,
    onSettings: () -> Unit,
    onRightEdge: Boolean = false
) {
    val devicesLabel = stringRes("home")
    val jadedRail = LocalAppTheme.current.traits.orbitalHome &&
        LocalKineticStyle.current == KineticStyle.JADED_STEEL
    val jadedRailShape = if (onRightEdge) {
        RoundedCornerShape(topStart = 28.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 28.dp)
    } else {
        RoundedCornerShape(topStart = 0.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 0.dp)
    }
    val cleanModern = isFileApexCleanModern()
    BoxWithConstraints(modifier = Modifier.fillMaxHeight()) {
        val isPortrait = maxHeight > maxWidth
        Row(modifier = Modifier.fillMaxHeight()) {
            if (cleanModern && onRightEdge) Box(Modifier.width(1.dp).fillMaxHeight().background(CleanModernPalette.ChromeBorder))
            NavigationRail(
                modifier = Modifier
                    .widthIn(min = if (cleanModern) 88.dp else 92.dp)
                    .padding(horizontal = if (cleanModern) 0.dp else 4.dp)
                    .fillMaxHeight()
                    .then(
                        if (jadedRail) {
                            Modifier
                                .padding(top = 6.dp, bottom = 10.dp)
                                .clip(jadedRailShape)
                                .border(1.dp, Color.White.copy(alpha = 0.10f), jadedRailShape)
                        } else if (isFileApexCleanCurved()) {
                            Modifier
                                .padding(top = 8.dp, bottom = 10.dp)
                                .clip(RoundedCornerShape(28.dp))
                        } else {
                            Modifier
                        }
                    ),
                containerColor = if (jadedRail) Color(0x66101820) else fileApexChromeContainerColor(),
                contentColor = fileApexChromeContentColor()
            ) {
                if (isPortrait) Spacer(modifier = Modifier.weight(1f)) else Spacer(modifier = Modifier.height(8.dp))
                RailItem(selected = selected == HomeTab.Devices, onClick = onDevices, icon = Icons.Filled.Devices, label = devicesLabel)
                RailItem(selected = selected == HomeTab.Files, onClick = onFiles, icon = Icons.Filled.Folder, label = com.fileapex.i18n.AppI18n.t("local_files"))
                RailItem(selected = selected == HomeTab.Settings, onClick = onSettings, icon = Icons.Filled.Settings, label = com.fileapex.i18n.AppI18n.t("settings"), updateDot = com.fileapex.ui.settingsIconShowsUpdateDot())
                if (isPortrait || isDesktopHost()) Spacer(modifier = Modifier.weight(1f))
                DropFilesRailItem()
            }
            if (cleanModern && !onRightEdge) Box(Modifier.width(1.dp).fillMaxHeight().background(CleanModernPalette.ChromeBorder))
        }
    }
}

@Composable
internal fun RailItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    caption: String? = null,
    labelMaxWidth: Dp? = null,
    updateDot: Boolean = false
) {
    val jadedSelected = selected &&
        LocalAppTheme.current.traits.orbitalHome &&
        LocalKineticStyle.current == KineticStyle.JADED_STEEL
    val cleanModern = isFileApexCleanModern()
    val fluxRail = LocalAppTheme.current.traits.fluxSurfaces
    DesktopHoverTooltip(text = label) {
        NavigationRailItem(
            selected = selected,
            onClick = onClick,
            icon = {
                val tile = RoundedCornerShape(10.dp)
                Box(contentAlignment = Alignment.Center) {
                    if (jadedSelected) {
                        Box(modifier = Modifier.size(48.dp).blur(16.dp).background(Color(0x736366F1), tile))
                    }
                    Box(
                        modifier = Modifier
                            .size(if (jadedSelected) 48.dp else 40.dp)
                            .clip(if (jadedSelected || cleanModern) tile else RoundedCornerShape(12.dp))
                            .then(
                                if (jadedSelected) {
                                    Modifier.background(Color(0x596366F1)).border(1.dp, Color(0x73A0AAFF), tile)
                                } else {
                                    Modifier.background(if (selected) fileApexNavSelectedBackgroundColor() else Color.Transparent)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            modifier = Modifier.size(if (cleanModern) 21.dp else 24.dp),
                            tint = when {
                                jadedSelected -> Color(0xFF8DB8F5)
                                selected -> fileApexNavSelectedIconColor()
                                LocalAppTheme.current.traits.orbitalHome && LocalKineticStyle.current == KineticStyle.JADED_STEEL -> Color(0xFFC5D0D2)
                                else -> fileApexNavUnselectedIconColor()
                            }
                        )
                    }
                    if (updateDot) com.fileapex.ui.UpdateAvailableDot(Modifier.align(Alignment.TopEnd))
                }
            },
            label = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = if (labelMaxWidth != null) Modifier.widthIn(max = labelMaxWidth) else Modifier
                ) {
                    Text(
                        label,
                        textAlign = if (labelMaxWidth != null) androidx.compose.ui.text.style.TextAlign.Center else null,
                        fontWeight = if (jadedSelected || (selected && (cleanModern || fluxRail))) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) fileApexNavSelectedTextColor() else fileApexNavUnselectedTextColor(),
                        softWrap = true,
                        maxLines = 2
                    )
                    if (!caption.isNullOrBlank()) {
                        Text(
                            caption,
                            style = MaterialTheme.typography.labelSmall,
                            color = fileApexNavUnselectedTextColor(),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
            },
            colors = fileApexNavigationRailItemColors()
        )
    }
}
