package com.fileapex.presentation.explorer

/** Where each folder's listing was scrolled, so going back lands where the folder was left. */
class ExplorerScrollMemory(private val capacity: Int = 64) {
    data class Position(val index: Int, val offset: Int)

    private val positions = object : LinkedHashMap<String, Position>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Position>): Boolean = size > capacity
    }

    fun save(path: String, position: Position) {
        positions[path] = position
    }

    fun restore(path: String): Position = positions[path] ?: Position(0, 0)
}
