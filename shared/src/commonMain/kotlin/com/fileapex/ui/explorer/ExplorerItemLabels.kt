package com.fileapex.ui.explorer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.fileapex.data.files.FolderItemCounts
import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.formatFileModified
import com.fileapex.platform.LocalFileDetails
import com.fileapex.util.TimeUtils
import com.fileapex.util.systemZoneId

/** The line under an item's name in lists and grids. */
internal object ExplorerItemLabels {
    fun subtitle(item: RemoteFileItem, sizeLabel: String, dateLabel: String, folderLabel: String, itemCount: Int? = null): String = when {
        item.isDirectory -> listOfNotNull(itemCount?.let { AppI18n.plural("items_count", it) }, dateLabel.ifBlank { null })
            .joinToString(" · ")
            .ifBlank { folderLabel }
        dateLabel.isBlank() -> sizeLabel
        else -> "$sizeLabel · $dateLabel"
    }

    fun modified(epochMs: Long, compact: Boolean): String =
        formatFileModified(epochMs, TimeUtils.now(), systemZoneId(), compact)

    fun dimensions(details: LocalFileDetails): String? {
        val width = details.widthPx ?: return null
        val height = details.heightPx ?: return null
        return "$width × $height"
    }

    /** `0:09`, `4:05`, `1:02:05`. */
    fun duration(durationMs: Long): String {
        val total = durationMs / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = (total % 60).toString().padStart(2, '0')
        return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
    }

    /** Get info lines beyond path, size and type. Created is left out where it only repeats the modified time. */
    fun detailLines(details: LocalFileDetails?, modifiedEpochMs: Long): List<String> {
        if (details == null) return emptyList()
        val created = details.createdEpochMs
            ?.takeIf { it / 1000 != modifiedEpochMs / 1000 }
            ?.let { AppI18n.t("created_label") + ": " + modified(it, compact = false) }
        return listOfNotNull(
            created,
            dimensions(details)?.let { AppI18n.t("dimensions_label") + ": " + it },
            details.durationMs?.takeIf { it > 0 }?.let { AppI18n.t("duration_label") + ": " + duration(it) }
        )
    }
}

/** The entry count of a local folder row, listed off the main thread only while the row is on screen. */
@Composable
internal fun rememberFolderItemCount(dir: RemoteFileItem, isRemoteTarget: Boolean): Int? {
    val includeHidden by FileApexServices.settings.explorer.showHidden.collectAsState()
    val count by produceState<Int?>(null, dir.absolutePath, dir.lastModified, includeHidden, isRemoteTarget) {
        if (isRemoteTarget || !dir.isDirectory) return@produceState
        value = withContext(Dispatchers.IO) {
            cancellableCatching("ExplorerItemLabels folder count") {
                FolderItemCounts.shared.count(dir.absolutePath, dir.lastModified, includeHidden)
            }.getOrNull()
        }
    }
    return count
}
