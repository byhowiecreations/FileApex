package com.fileapex.domain.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionDeviceTest {
    private val peers = listOf("fx-aaa", "fx-bbb", "fx-ccc")

    @Test
    fun theChosenCompanionWins() {
        assertEquals("fx-bbb", CompanionDevice.resolve("fx-bbb", "fx-aaa", peers))
    }

    @Test
    fun withoutACompanionTheSimpleHomeDeviceIsUsed() {
        assertEquals("fx-aaa", CompanionDevice.resolve("", "fx-aaa", peers))
    }

    @Test
    fun aCompanionThatIsNoLongerPairedIsIgnored() {
        assertEquals("fx-aaa", CompanionDevice.resolve("fx-gone", "fx-aaa", peers))
    }

    @Test
    fun nothingUsableMeansNoDestination() {
        assertNull(CompanionDevice.resolve("fx-gone", "fx-also-gone", peers))
        assertNull(CompanionDevice.resolve("", "", peers))
        assertNull(CompanionDevice.resolve("fx-aaa", "", emptyList()))
    }

    @Test
    fun idsAreComparedWithoutSurroundingSpaces() {
        assertEquals("fx-bbb", CompanionDevice.resolve(" fx-bbb ", "", peers))
    }

    @Test
    fun theDeviceHomeShowsIsUsedWhenNobodyChoseOne() {
        assertEquals("fx-ccc", CompanionDevice.resolve("", "", peers, shownId = "fx-ccc"))
    }

    @Test
    fun whatHomeShowsWinsOverAnOlderChoiceButNotOverTheCompanion() {
        assertEquals("fx-ccc", CompanionDevice.resolve("", "fx-aaa", peers, shownId = "fx-ccc"))
        assertEquals("fx-bbb", CompanionDevice.resolve("fx-bbb", "fx-aaa", peers, shownId = "fx-ccc"))
        assertEquals("fx-aaa", CompanionDevice.resolve("", "fx-aaa", peers, shownId = "fx-gone"))
    }

    @Test
    fun theOnlyPairedDeviceNeedsNoChoice() {
        assertEquals("fx-aaa", CompanionDevice.resolve("", "", listOf("fx-aaa")))
        assertEquals("fx-aaa", CompanionDevice.resolve("fx-gone", "", listOf("fx-aaa")))
    }
}
