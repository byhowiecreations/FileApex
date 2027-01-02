package com.fileapex.ui.tools

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.platform.AppCacheAutoProgress
import com.fileapex.platform.AppCacheClearAction
import com.fileapex.platform.AppCacheClearResult
import com.fileapex.platform.AppCacheEntry
import com.fileapex.platform.ClipboardAccessibilitySettings
import com.fileapex.platform.formatHostFileSize
import com.fileapex.platform.loadAppCacheIcon
import com.fileapex.platform.openAccessibilityForAppCache
import com.fileapex.platform.openAppStorageSettings
import com.fileapex.platform.openShizukuForAppCache
import com.fileapex.platform.openUsageAccessSettings
import com.fileapex.platform.stopAccessibilityCacheClear
import com.fileapex.platform.totalAppCacheBytes
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.RingTrack
import com.fileapex.ui.RingUsed
import com.fileapex.ui.explorerIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

private val RunningBadgeColor = Color(0xFFD97706)

@Composable
internal fun AppCacheSummaryCard(
    totalBytes: Long,
    appCount: Int,
    usageAccessGranted: Boolean,
    showSystemClear: Boolean,
    busy: Boolean,
    onSystemClear: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = if (usageAccessGranted) formatHostFileSize(totalBytes) else stringRes("storage_app_caches"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringRes("storage_item_count", appCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showSystemClear) {
            Button(enabled = !busy, onClick = onSystemClear) {
                Text(stringRes("storage_app_caches_clear_all"))
            }
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = onRefresh, enabled = !busy) {
            Icon(explorerIcon(ExplorerIcon.Refresh), contentDescription = stringRes("refresh"))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClearResultBanner(
    result: AppCacheClearResult,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(RingUsed.copy(alpha = 0.14f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val headline = if (result.freedBytes > 0L) {
                stringRes("storage_app_caches_freed_summary", formatHostFileSize(result.freedBytes), result.clearedCount)
            } else {
                stringRes("storage_app_caches_cleared_count", result.clearedCount, result.requestedCount)
            }
            Text(
                headline,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringRes("close"), modifier = Modifier.size(18.dp))
            }
        }
        if (result.skippedFiles > 0) {
            Text(
                stringRes("storage_app_caches_skipped_files", result.skippedFiles),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (result.skippedEntries.isNotEmpty()) {
            Text(
                stringRes("storage_app_caches_skipped_apps", result.skippedEntries.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                result.skippedEntries.forEach { skipped ->
                    OutlinedButton(onClick = { openAppStorageSettings(skipped.packageName) }) {
                        Text(skipped.appName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UsageAccessBanner() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringRes("storage_app_caches_usage_prompt"),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            stringRes("storage_app_caches_restricted_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(onClick = { openUsageAccessSettings() }) {
                Text(stringRes("storage_app_caches_grant_usage"))
            }
            OutlinedButton(onClick = { ClipboardAccessibilitySettings.openAppInfo() }) {
                Text(stringRes("open_app_info"))
            }
        }
    }
}

@Composable
internal fun AutoClearProgressBanner(progress: AppCacheAutoProgress) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringRes("storage_app_caches_clearing_progress", progress.currentIndex, progress.total, progress.currentAppName),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { stopAccessibilityCacheClear() }) {
            Text(stringRes("cancel"))
        }
    }
}

@Composable
internal fun OptionalAutomationRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringRes("storage_app_caches_auto_hint"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { openShizukuForAppCache() }) {
            Text(stringRes("diag_shizuku_active"))
        }
        TextButton(onClick = { openAccessibilityForAppCache() }) {
            Text(stringRes("storage_app_caches_accessibility"))
        }
    }
}

@Composable
internal fun AppCacheSelectionBar(
    chosen: List<AppCacheEntry>,
    showSize: Boolean,
    actions: Set<AppCacheClearAction>,
    busy: Boolean,
    onClearDirect: () -> Unit,
    onClearShizuku: () -> Unit,
    onClearAccessibility: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val summary = if (showSize) {
            "${stringRes("storage_selected_count", chosen.size)} · ${formatHostFileSize(totalAppCacheBytes(chosen))}"
        } else {
            stringRes("storage_selected_count", chosen.size)
        }
        Text(summary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (AppCacheClearAction.DIRECT_CLEAR_SELECTED in actions) {
                Button(enabled = !busy, onClick = onClearDirect) {
                    Text(stringRes("storage_app_caches_clear_selected"))
                }
            }
            if (AppCacheClearAction.SHIZUKU_CLEAR_ALL in actions) {
                Button(enabled = !busy, onClick = onClearShizuku) {
                    Text(stringRes("storage_app_caches_clear_shizuku"))
                }
            }
            if (AppCacheClearAction.ACCESSIBILITY_CLEAR_SELECTED in actions) {
                OutlinedButton(enabled = !busy, onClick = onClearAccessibility) {
                    Text(stringRes("storage_app_caches_clear_accessibility"))
                }
            }
        }
    }
}

@Composable
internal fun AppCacheRow(
    entry: AppCacheEntry,
    maxBytes: Long,
    showSize: Boolean,
    selectable: Boolean,
    checked: Boolean,
    excluded: Boolean,
    onToggleSelect: () -> Unit,
    onToggleExclude: () -> Unit,
    onOpenInfo: () -> Unit,
) {
    val iconBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = entry.packageName) {
        value = withContext(Dispatchers.IO) { loadAppCacheIcon(entry.packageName) }
    }
    val share = if (showSize && maxBytes > 0L) (entry.cacheBytes.toFloat() / maxBytes).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (excluded) 0.65f else 1f)
            .clickable(onClick = onOpenInfo)
            .padding(start = if (selectable) 6.dp else 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectable) {
                Checkbox(
                    checked = checked && !excluded,
                    enabled = !excluded,
                    onCheckedChange = { onToggleSelect() },
                )
            }
            AppCacheAvatar(entry.appName, iconBitmap)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        entry.appName,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.isRunning) {
                        StatusPill(stringRes("storage_app_caches_running"), RunningBadgeColor)
                    }
                    if (excluded) {
                        StatusPill(stringRes("storage_app_caches_kept"), RingUsed)
                    }
                }
                Text(
                    entry.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (share > 0f) {
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(RingTrack.copy(alpha = 0.25f)),
                    ) {
                        Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(RingUsed))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            if (showSize) {
                Text(
                    formatHostFileSize(entry.cacheBytes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
            IconButton(onClick = onToggleExclude, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (excluded) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = stringRes(
                        if (excluded) "storage_app_caches_unkeep" else "storage_app_caches_keep"
                    ),
                    tint = if (excluded) RingUsed else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
}

@Composable
private fun AppCacheAvatar(appName: String, iconBitmap: ImageBitmap?) {
    if (iconBitmap != null) {
        Image(
            bitmap = iconBitmap,
            contentDescription = null,
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)),
        )
    } else {
        val letter = appName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "A"
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(RingUsed.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(letter, color = RingUsed, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun StatusPill(label: String, tint: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}
