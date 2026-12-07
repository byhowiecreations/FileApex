package com.fileapex.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateBadgeSpotTest {
    @Test
    fun noUpdateShowsNoBadge() {
        val tracker = UpdateBadgeTracker()
        assertEquals(UpdateBadgeSpot.None, tracker.spot(false, settingsOpen = true, systemAppExpanded = true))
    }

    @Test
    fun anUpdateStartsOnTheSettingsIcon() {
        val tracker = UpdateBadgeTracker()
        assertEquals(UpdateBadgeSpot.SettingsIcon, tracker.spot(true, settingsOpen = false, systemAppExpanded = false))
    }

    @Test
    fun openingSettingsMovesItToTheSystemAndAppGroup() {
        val tracker = UpdateBadgeTracker()
        tracker.spot(true, settingsOpen = false, systemAppExpanded = false)
        assertEquals(UpdateBadgeSpot.SystemAppGroup, tracker.spot(true, settingsOpen = true, systemAppExpanded = false))
    }

    @Test
    fun expandingTheGroupMovesItToTheCheckForUpdatesRow() {
        val tracker = UpdateBadgeTracker()
        tracker.spot(true, settingsOpen = true, systemAppExpanded = false)
        assertEquals(UpdateBadgeSpot.CheckForUpdatesRow, tracker.spot(true, settingsOpen = true, systemAppExpanded = true))
    }

    @Test
    fun itStaysOnTheRowAfterTheGroupCollapsesOrSettingsCloses() {
        val tracker = UpdateBadgeTracker()
        tracker.spot(true, settingsOpen = true, systemAppExpanded = true)
        assertEquals(UpdateBadgeSpot.CheckForUpdatesRow, tracker.spot(true, settingsOpen = true, systemAppExpanded = false))
        assertEquals(UpdateBadgeSpot.CheckForUpdatesRow, tracker.spot(true, settingsOpen = false, systemAppExpanded = false))
    }

    @Test
    fun itDoesNotMoveBackFromTheGroupToTheIcon() {
        val tracker = UpdateBadgeTracker()
        tracker.spot(true, settingsOpen = true, systemAppExpanded = false)
        assertEquals(UpdateBadgeSpot.SystemAppGroup, tracker.spot(true, settingsOpen = false, systemAppExpanded = false))
    }

    @Test
    fun whenTheUpdateGoesAwayTheBadgeClearsAndANewUpdateStartsAtTheIcon() {
        val tracker = UpdateBadgeTracker()
        tracker.spot(true, settingsOpen = true, systemAppExpanded = true)
        assertEquals(UpdateBadgeSpot.None, tracker.spot(false, settingsOpen = true, systemAppExpanded = true))
        assertEquals(UpdateBadgeSpot.SettingsIcon, tracker.spot(true, settingsOpen = false, systemAppExpanded = false))
    }
}
