package com.fileapex.presentation.explorer

import com.fileapex.util.AccessOrderedMap

/** Where each folder's listing was scrolled, so going back or changing the layout lands where the folder was left. */
class ExplorerScrollMemory(private val capacity: Int = 64) {
    /** [index] counts folders and files, without the "up" row that only some layouts have above them. */
    data class Position(val index: Int, val offset: Int)

    private val positions = AccessOrderedMap<String, Position>(capacity)
    private val showing = HashMap<String, () -> Position>()

    fun save(path: String, position: Position) {
        positions[path] = position
    }

    /** A new layout is built before the old one goes, so the place is read from the listing still on screen. */
    fun show(path: String, position: () -> Position) {
        showing[path] = position
    }

    fun leave(path: String, position: () -> Position) {
        save(path, position())
        if (showing[path] === position) showing.remove(path)
    }

    fun restore(path: String, rowsAbove: Int = 0): Position {
        val left = showing[path]?.invoke() ?: positions[path] ?: return TOP
        val index = left.index + rowsAbove
        return if (left == TOP || index < 0) TOP else Position(index, left.offset)
    }

    private companion object {
        val TOP = Position(0, 0)
    }
}
