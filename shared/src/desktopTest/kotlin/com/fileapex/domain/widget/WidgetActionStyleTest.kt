package com.fileapex.domain.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetActionStyleTest {
    @Test
    fun everyActionHasAnAccentAndEveryAccentIsUsed() {
        val used = WidgetActionTarget.entries.map { it.accent() }.toSet()
        assertEquals(WidgetAccent.entries.toSet(), used)
    }

    @Test
    fun accentsAreOpaqueAndDistinct() {
        WidgetAccent.entries.forEach { assertEquals(0xFFL, it.argb shr 24) }
        assertEquals(WidgetAccent.entries.size, WidgetAccent.entries.map { it.argb }.toSet().size)
    }

    @Test
    fun relatedActionsShareAnAccent() {
        assertEquals(WidgetActionTarget.SEND_FILE.accent(), WidgetActionTarget.SEND_LAST_PHOTO.accent())
        assertEquals(WidgetActionTarget.SEND_CLIPBOARD.accent(), WidgetActionTarget.PULL_CLIPBOARD.accent())
        assertEquals(WidgetActionTarget.POST_TO_BOARD.accent(), WidgetActionTarget.OPEN_BULLETIN.accent())
        assertTrue(WidgetActionTarget.SEND_FILE.accent() != WidgetActionTarget.SEND_CLIPBOARD.accent())
    }
}
