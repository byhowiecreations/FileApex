package com.fileapex.domain.browse

import org.junit.Assert.assertEquals
import org.junit.Test

class LocationRecentsTest {
    @Test fun newestFirstWithoutDuplicates() {
        val recents = LocationRecents()
        recents.record("fx-a", "/one")
        recents.record("fx-a", "/two")
        recents.record("fx-a", "/one")
        assertEquals(listOf("/one", "/two"), recents.list("fx-a"))
    }

    @Test fun eachDeviceKeepsItsOwnList() {
        val recents = LocationRecents()
        recents.record("fx-a", "/one")
        recents.record("fx-b", "/other")
        assertEquals(listOf("/one"), recents.list("fx-a"))
        assertEquals(listOf("/other"), recents.list("fx-b"))
        assertEquals(emptyList<String>(), recents.list("fx-c"))
    }

    @Test fun keepsOnlyTheLatestSixteen() {
        val recents = LocationRecents()
        (1..20).forEach { recents.record("fx-a", "/p$it") }
        assertEquals(LocationRecents.MAX, recents.list("fx-a").size)
        assertEquals("/p20", recents.list("fx-a").first())
    }

    @Test fun clearForgetsEverything() {
        val recents = LocationRecents()
        recents.record("fx-a", "/one")
        recents.clear()
        assertEquals(emptyList<String>(), recents.list("fx-a"))
    }
}
