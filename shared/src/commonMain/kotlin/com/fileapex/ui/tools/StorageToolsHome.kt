package com.fileapex.ui.tools

import com.fileapex.platform.recentFiles
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.i18n.stringRes
import com.fileapex.platform.AppCacheState
import com.fileapex.platform.CleanupKind
import com.fileapex.platform.StorageCategory
import com.fileapex.platform.StorageFileEntry
import com.fileapex.platform.StorageScan
import com.fileapex.platform.TrashedEntry
import com.fileapex.platform.appCacheToolsSupported
import com.fileapex.platform.currentTimeMillis
import com.fileapex.platform.folderScanner
import com.fileapex.platform.formatHostFileSize
import com.fileapex.platform.staleFiles
import com.fileapex.platform.totalAppCacheBytes
import com.fileapex.ui.DEFAULT_STALE_DAYS
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.RingCard
import com.fileapex.ui.RingTrack
import com.fileapex.ui.RingUsed
import com.fileapex.ui.Tile
import com.fileapex.ui.ToolsPage
import com.fileapex.ui.explorerIcon
import com.fileapex.ui.icon
import com.fileapex.ui.label
import com.fileapex.ui.rememberKeptScroll

@Composable
internal fun CenteredNote(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ToolsHome(
    scan: StorageScan,
    trash: List<TrashedEntry>,
    appCaches: AppCacheState?,
    wide: Boolean,
    columns: Int,
    onNavigate: (ToolsPage) -> Unit
) {
    val tiles = homeTiles(scan, trash, appCaches)
    if (wide) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(
                Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberKeptScroll("side")),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UsageCard(scan) { onNavigate(ToolsPage.Largest) }
                Spacer(Modifier.height(24.dp))
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberKeptScroll())) {
                TileGrid(tiles, columns, onNavigate)
                Spacer(Modifier.height(24.dp))
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberKeptScroll()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UsageCard(scan) { onNavigate(ToolsPage.Largest) }
            TileGrid(tiles, columns, onNavigate)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun homeTiles(scan: StorageScan, trash: List<TrashedEntry>, appCaches: AppCacheState?): List<Tile> {
    val now = remember(scan) { currentTimeMillis() }
    fun summary(files: List<StorageFileEntry>) = "${files.size} · ${formatHostFileSize(files.sumOf { it.sizeBytes })}"
    val categories = StorageCategory.entries.map { category ->
        Tile(category.icon(), category.label(), summary(scan.byCategory[category].orEmpty()), ToolsPage.Category(category))
    }
    val cleanup = CleanupKind.entries.map { kind ->
        val stale = remember(scan, kind) { staleFiles(scan.everything, kind, DEFAULT_STALE_DAYS, now) }
        Tile(
            if (kind == CleanupKind.Screenshots) ExplorerIcon.Screenshots else ExplorerIcon.OldDownloads,
            kind.label(), summary(stale), ToolsPage.Cleanup(kind)
        )
    }
    val recent = remember(scan) { recentFiles(scan.everything, now) }
    val appCacheSummary = if (appCaches != null && appCaches.usageAccessGranted) {
        "${appCaches.entries.size} · ${formatHostFileSize(totalAppCacheBytes(appCaches.entries))}"
    } else {
        stringRes("storage_tap_to_scan")
    }
    return listOf(Tile(ExplorerIcon.Recent, stringRes("recent_files"), summary(recent), ToolsPage.Recent)) + categories + listOfNotNull(
        // A computer's trash belongs to its own file manager.
        Tile(ExplorerIcon.Trash, stringRes("storage_cat_trash"), "${trash.size} · ${formatHostFileSize(trash.sumOf { it.sizeBytes })}", ToolsPage.Trash)
            .takeIf { folderScanner == null },
        Tile(ExplorerIcon.AppCaches, stringRes("storage_app_caches"), appCacheSummary, ToolsPage.AppCaches)
            .takeIf { appCacheToolsSupported() }
    ) + Tile(
        ExplorerIcon.Duplicates, stringRes("storage_duplicates"), stringRes("storage_tap_to_scan"), ToolsPage.Duplicates
    ) + Tile(
        ExplorerIcon.FolderSizes, stringRes("storage_folder_sizes"), stringRes("storage_by_folder"), ToolsPage.Folders
    ) + cleanup
}

@Composable
private fun TileGrid(tiles: List<Tile>, columns: Int, onNavigate: (ToolsPage) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { tile ->
                    CategoryTile(tile.icon, tile.label, tile.summary, Modifier.weight(1f)) { onNavigate(tile.target) }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun UsageCard(scan: StorageScan, onClick: () -> Unit) {
    val usage = scan.usage
    val sweep by animateFloatAsState(usage.fraction, FileApexMotion.decorative(900, LocalReducedMotion.current), label = "storage-ring")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(RingCard)
            .clickable(onClick = onClick)
            .padding(vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 26.dp.toPx()
                val arc = Size(size.width - stroke, size.height - stroke)
                val origin = Offset(stroke / 2, stroke / 2)
                drawArc(RingTrack, 0f, 360f, false, origin, arc, style = Stroke(stroke))
                if (sweep > 0f) {
                    drawArc(RingUsed, -90f, 360f * sweep, false, origin, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringRes("storage_used_of", formatHostFileSize(usage.usedBytes), formatHostFileSize(usage.totalBytes)),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    stringRes("storage_percent_used", (usage.fraction * 100).toInt()),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun CategoryTile(icon: ExplorerIcon, label: String, summary: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(explorerIcon(icon), contentDescription = null, tint = RingUsed, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                summary,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
