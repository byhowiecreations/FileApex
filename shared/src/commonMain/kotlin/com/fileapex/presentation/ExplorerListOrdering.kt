package com.fileapex.presentation

import com.fileapex.data.settings.ExplorerSortMode
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.platform.StorageCategory

/**
 * Filter and order for the current folder listing. Folders ignore [ExplorerSortMode.Size] and [ExplorerSortMode.Type].
 * A [category] keeps only files of that kind, so folders drop out while a type chip is on.
 */
object ExplorerListOrdering {
    fun apply(
        items: List<RemoteFileItem>,
        query: String,
        mode: ExplorerSortMode,
        reversed: Boolean = false,
        category: StorageCategory? = null
    ): List<RemoteFileItem> {
        val wanted = SearchQuery.parse(query)
        val filtered = items.filter { item ->
            wanted.matches(item) &&
                (category == null || (!item.isDirectory && StorageCategory.of(item.name, item.mimeType) == category))
        }
        val byName = compareBy<RemoteFileItem, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        val primary = when (mode) {
            ExplorerSortMode.Name -> byName
            ExplorerSortMode.Date -> compareByDescending { it.lastModified }
            ExplorerSortMode.Size -> compareByDescending { if (it.isDirectory) 0L else it.sizeBytes }
            ExplorerSortMode.Type -> compareBy(String.CASE_INSENSITIVE_ORDER) { extensionOf(it) }
        }
        val ordered = if (reversed) primary.reversed() else primary
        return filtered.sortedWith(if (mode == ExplorerSortMode.Name) ordered else ordered.then(byName))
    }

    /** The kinds of file in [items], in [StorageCategory] order: the type chips a folder offers. */
    fun categoriesIn(items: List<RemoteFileItem>): List<StorageCategory> {
        val present = items.asSequence().filter { !it.isDirectory }.mapNotNull { StorageCategory.of(it.name, it.mimeType) }.toSet()
        return StorageCategory.entries.filter { it in present }
    }

    /** The type chips a folder offers: none unless a chip would hide something, and always the [active] one. */
    fun typeChips(items: List<RemoteFileItem>, active: StorageCategory?): List<StorageCategory> {
        val present = categoriesIn(items)
        val narrows = active != null || present.size > 1 ||
            (present.size == 1 && items.any { it.isDirectory || StorageCategory.of(it.name, it.mimeType) == null })
        return if (narrows) StorageCategory.entries.filter { it in present || it == active } else emptyList()
    }

    internal fun SearchQuery.matches(item: RemoteFileItem): Boolean =
        matches(listOf(item.name), item.name.takeUnless { item.isDirectory }, item.sizeBytes.takeUnless { item.isDirectory })

    private fun extensionOf(item: RemoteFileItem): String =
        if (item.isDirectory) "" else item.name.substringAfterLast('.', "")
}
