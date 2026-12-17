package com.fileapex.presentation.explorer

import org.junit.Assert.assertEquals
import org.junit.Test

class ExplorerScrollMemoryTest {
    @Test fun goingBackLandsWhereTheFolderWasLeft() {
        val memory = ExplorerScrollMemory()
        memory.save("/a", ExplorerScrollMemory.Position(40, 12))
        memory.save("/a/b", ExplorerScrollMemory.Position(3, 0))
        assertEquals(ExplorerScrollMemory.Position(40, 12), memory.restore("/a"))
        assertEquals(ExplorerScrollMemory.Position(3, 0), memory.restore("/a/b"))
    }

    @Test fun aFolderNotSeenBeforeStartsAtTheTop() {
        assertEquals(ExplorerScrollMemory.Position(0, 0), ExplorerScrollMemory().restore("/new"))
    }

    @Test fun onlyTheMostRecentFoldersAreKept() {
        val memory = ExplorerScrollMemory(capacity = 2)
        memory.save("/a", ExplorerScrollMemory.Position(1, 0))
        memory.save("/b", ExplorerScrollMemory.Position(2, 0))
        memory.save("/c", ExplorerScrollMemory.Position(3, 0))
        assertEquals(ExplorerScrollMemory.Position(0, 0), memory.restore("/a"))
        assertEquals(ExplorerScrollMemory.Position(3, 0), memory.restore("/c"))
    }
}
