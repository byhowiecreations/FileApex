package com.fileapex.ui.explorer

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.LocalFileDetails
import com.fileapex.ui.formatBytes

/** One line of Get Info. */
internal data class ItemInfoRow(val label: String, val value: String)

/** What Get Info and the file inspector say about an item. Unknown facts are left out. */
internal object ItemInfo {
    /** [details] is what this device read from its own file; [photosAlbum] is set for items of an iPhone's Photos library, whose date is when they were taken. */
    fun rows(item: RemoteFileItem, details: LocalFileDetails?, photosAlbum: String?): List<ItemInfoRow> {
        val changed = item.lastModified.takeIf { it > 0L }
        val created = if (photosAlbum != null) changed else details?.createdEpochMs?.takeIf { it / 1000 != item.lastModified / 1000 }
        return listOfNotNull(
            row("info_kind_label", kind(item)),
            row("info_size_label", formatBytes(item.sizeBytes).takeUnless { item.isDirectory }),
            row("created_label", created?.let { ExplorerItemLabels.modified(it, compact = false) }),
            row("info_modified_label", changed?.takeIf { photosAlbum == null }?.let { ExplorerItemLabels.modified(it, compact = false) }),
            row("dimensions_label", dimensions(item, details)),
            row("duration_label", (details?.durationMs ?: item.media?.durationMs)?.takeIf { it > 0L }?.let(ExplorerItemLabels::duration))
        )
    }

    /** The path of a file, or the album of a picture: the library has no folders the owner knows. */
    fun place(item: RemoteFileItem, photosAlbum: String?): String =
        if (photosAlbum == null) item.absolutePath
        else listOf(AppI18n.t("media_drive"), photosAlbum).filter { it.isNotEmpty() }.joinToString(" › ")

    private fun row(labelKey: String, value: String?): ItemInfoRow? = value?.let { ItemInfoRow(AppI18n.t(labelKey), it) }

    private fun kind(item: RemoteFileItem): String {
        val extension = item.name.substringAfterLast('.', "").uppercase()
        return when {
            item.isDirectory -> AppI18n.t("folder")
            extension.isEmpty() -> AppI18n.t("file")
            else -> AppI18n.t(
                when (item.mimeType.substringBefore('/')) {
                    "image" -> "kind_image"
                    "video" -> "kind_video"
                    "audio" -> "kind_audio"
                    else -> "kind_file"
                },
                extension
            )
        }
    }

    private fun dimensions(item: RemoteFileItem, details: LocalFileDetails?): String? =
        details?.let(ExplorerItemLabels::dimensions)
            ?: item.media?.takeIf { it.widthPx > 0 && it.heightPx > 0 }?.let { ExplorerItemLabels.dimensions(it.widthPx, it.heightPx) }
}
