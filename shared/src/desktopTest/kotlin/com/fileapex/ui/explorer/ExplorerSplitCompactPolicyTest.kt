package com.fileapex.ui.explorer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerSplitCompactPolicyTest {
    @Test
    fun compactStackedSplitIsTrueOnlyWhenSplitIsOpenAndNotExpanded() {
        assertTrue(ExplorerSplitPolicy.isCompactStackedSplit(splitOpen = true, layoutExpanded = false))
        assertFalse(ExplorerSplitPolicy.isCompactStackedSplit(splitOpen = true, layoutExpanded = true))
        assertFalse(ExplorerSplitPolicy.isCompactStackedSplit(splitOpen = false, layoutExpanded = false))
        assertFalse(ExplorerSplitPolicy.isCompactStackedSplit(splitOpen = false, layoutExpanded = true))
    }
}
