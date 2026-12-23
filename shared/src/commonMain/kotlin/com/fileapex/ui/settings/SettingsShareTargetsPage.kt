package com.fileapex.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fileapex.data.settings.ShareTargetOrder
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.stringRes
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.DeviceOrderDragHandle
import com.fileapex.ui.DeviceOrderEdgeAutoScrollEffect
import com.fileapex.ui.SettingsScreenLayoutMode
import com.fileapex.ui.deviceOrderItemVisualOffsetPx
import com.fileapex.ui.rememberDeviceOrderDragState

@Composable
internal fun ShareTargetsSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val sharing = FileApexServices.settings.sharing
    val order by sharing.shareTargetOrder.collectAsState()
    val devices by FileApexServices.deviceRepository.observeDevices().collectAsState(initial = emptyList())
    val byName = devices.sortedBy { it.deviceName.lowercase() }
    val dragState = rememberDeviceOrderDragState()
    val defaultRowHeightPx = with(LocalDensity.current) { 56.dp.toPx() }
    var rowHeightPx by remember { mutableFloatStateOf(defaultRowHeightPx) }
    val scrollState = rememberScrollState()
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    SettingsPageShell(title = stringRes("share_targets"), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .onSizeChanged { if (it.height > 0) viewportHeightPx = it.height }
                .verticalScroll(scrollState, enabled = !dragState.isDragging)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringRes("share_targets_page_desc"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ListItem(
                headlineContent = { Text(stringRes("share_targets_automatic")) },
                supportingContent = { Text(stringRes("share_targets_automatic_desc")) },
                trailingContent = {
                    Switch(
                        checked = order == null,
                        onCheckedChange = { automatic ->
                            sharing.setShareTargetOrder(if (automatic) null else byName.map { it.deviceId })
                        }
                    )
                }
            )
            val chosen = order
            if (devices.isEmpty()) {
                Text(
                    text = stringRes("share_targets_none"),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (chosen != null) {
                val shown = ShareTargetOrder.arrange(chosen, byName) { it.deviceId }
                val shownIds = shown.map { it.deviceId }
                DeviceOrderEdgeAutoScrollEffect(
                    dragState = dragState,
                    scrollState = scrollState,
                    deviceIds = shownIds,
                    itemStridePx = rowHeightPx,
                    viewportHeightPx = viewportHeightPx,
                    listOverflowsViewport = scrollState.maxValue > 0
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionLabel(stringRes("share_targets_shown"))
                val reducedMotion = LocalReducedMotion.current
                shown.forEachIndexed { index, device ->
                    val isDragging = dragState.draggingDeviceId == device.deviceId
                    val targetOffsetPx = deviceOrderItemVisualOffsetPx(
                        index = index,
                        dragState = dragState,
                        itemCount = shown.size,
                        itemStridePx = rowHeightPx
                    )
                    val animatedOffsetPx by animateFloatAsState(
                        targetValue = targetOffsetPx,
                        animationSpec = FileApexMotion.drag(reducedMotion)
                    )
                    val appliedOffsetPx = if (isDragging || !dragState.isDragging) targetOffsetPx else animatedOffsetPx
                    ListItem(
                        modifier = Modifier
                            .zIndex(if (isDragging) 1f else 0f)
                            .onSizeChanged { if (it.height > 0 && rowHeightPx != it.height.toFloat()) rowHeightPx = it.height.toFloat() }
                            .graphicsLayer {
                                translationY = appliedOffsetPx
                                val scale = if (isDragging) 1.02f else 1f
                                scaleX = scale
                                scaleY = scale
                                alpha = if (isDragging) 0.96f else 1f
                            },
                        leadingContent = {
                            DeviceOrderDragHandle(
                                deviceId = device.deviceId,
                                startIndex = index,
                                itemCount = shown.size,
                                dragState = dragState,
                                itemStridePx = rowHeightPx,
                                onReorder = { from, to ->
                                    sharing.setShareTargetOrder(ShareTargetOrder.moveTo(shownIds, from, to))
                                }
                            )
                        },
                        headlineContent = { Text(device.deviceName) },
                        trailingContent = {
                            TextButton(onClick = { sharing.setShareTargetOrder(ShareTargetOrder.exclude(shownIds, device.deviceId)) }) {
                                Text(stringRes("share_targets_hide"))
                            }
                        }
                    )
                }
                val hidden = byName.filter { it.deviceId !in shownIds }
                if (hidden.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    SettingsSectionLabel(stringRes("share_targets_hidden"))
                    hidden.forEach { device ->
                        ListItem(
                            headlineContent = { Text(device.deviceName) },
                            trailingContent = {
                                TextButton(onClick = { sharing.setShareTargetOrder(ShareTargetOrder.include(shownIds, device.deviceId)) }) {
                                    Text(stringRes("share_targets_show"))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}
