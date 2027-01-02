package com.fileapex.ui.dnd

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The system's status bar takes a drop on the very top of the screen, so the zone has to notice a release there itself. */
class TopEdgeReleaseTest {
    private val release = TopEdgeRelease()
    private val at = Offset(300f, 140f)

    private fun hoverAndLeave(leftWindow: Boolean) {
        release.entered()
        release.moved(at)
        release.exited(leftWindow)
    }

    @Test
    fun lettingGoAboveTheWindowCountsAsADropWhereTheFingerLeft() {
        hoverAndLeave(leftWindow = true)
        assertEquals(at, release.ended(accepted = false))
        assertNull("only once", release.ended(accepted = false))
    }

    @Test
    fun movingDownOutOfTheZoneIsNotADrop() {
        hoverAndLeave(leftWindow = false)
        assertNull(release.ended(accepted = false))
    }

    @Test
    fun comingBackIntoTheWindowIsNotADrop() {
        hoverAndLeave(leftWindow = true)
        release.entered()
        release.moved(at)
        release.exited(leftWindow = false)
        assertNull(release.ended(accepted = false))
    }

    @Test
    fun aDropThatWasTakenIsNotSentTwice() {
        hoverAndLeave(leftWindow = true)
        assertNull(release.ended(accepted = true))
    }

    @Test
    fun aDragThatNeverReachedTheZoneIsNotADrop() {
        release.exited(leftWindow = true)
        assertNull(release.ended(accepted = false))
    }
}
