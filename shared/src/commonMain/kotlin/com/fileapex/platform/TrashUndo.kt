package com.fileapex.platform

/** Takes the last trash back: every item returns to the folder it was in. */
fun interface TrashUndo {
    fun putBack()
}

/**
 * Called before [absolutePaths] go to the trash; the result is asked afterwards. Null means this system cannot give
 * them back, for example because the app may not read its trash, and then no Undo is offered.
 */
expect fun prepareTrashUndo(absolutePaths: List<String>): () -> TrashUndo?

/** For systems where [listTrashed] knows each item's original place: the newest entry of each path. */
internal fun indexedTrashUndo(
    absolutePaths: List<String>,
    list: () -> List<TrashedEntry> = ::listTrashed,
    restore: (List<String>) -> Unit = { restoreTrashed(it) }
): () -> TrashUndo? = {
    val newest = list().filter { it.originalPath in absolutePaths }.groupBy { it.originalPath }
        .mapValues { (_, entries) -> entries.maxBy { it.trashedAtMillis }.id }
    val ids = absolutePaths.distinct().mapNotNull(newest::get)
    if (ids.isNotEmpty() && ids.size == absolutePaths.distinct().size) TrashUndo { restore(ids) } else null
}
