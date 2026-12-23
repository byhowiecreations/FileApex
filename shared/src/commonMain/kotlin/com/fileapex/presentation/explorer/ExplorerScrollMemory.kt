package com.fileapex.presentation.explorer

import com.fileapex.util.AccessOrderedMap

/** Where each folder's listing was scrolled, so going back lands where the folder was left. */
class ExplorerScrollMemory(private val capacity: Int = 64) {
    data class Position(val index: Int, val offset: Int)

    private val positions = AccessOrderedMap<String, Position>(capacity)

    fun save(path: String, position: Position) {
        positions[path] = position
    }

    fun restore(path: String): Position = positions[path] ?: Position(0, 0)
}
