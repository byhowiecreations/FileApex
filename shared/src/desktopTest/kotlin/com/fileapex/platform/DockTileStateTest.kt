package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DockTileStateTest {
    private fun inputs(
        transferActive: Boolean = false,
        transferProgress: Float = 0f,
        transferEnabled: Boolean = true,
        criticalToken: String? = null,
        criticalEnabled: Boolean = true,
        updateToken: String? = null,
        updateEnabled: Boolean = true,
        bulletinUnread: Int = 0,
        bulletinEnabled: Boolean = true,
        style: DockProgressStyle = DockProgressStyle.Bar,
        acknowledgement: DockFocusAcknowledgement = DockFocusAcknowledgement()
    ) = DockTileInputs(
        transferActive = transferActive,
        transferProgress = transferProgress,
        transferEnabled = transferEnabled,
        criticalToken = criticalToken,
        criticalEnabled = criticalEnabled,
        updateToken = updateToken,
        updateEnabled = updateEnabled,
        bulletinUnread = bulletinUnread,
        bulletinEnabled = bulletinEnabled,
        style = style
    ).let { DockTileState.of(it, acknowledgement) }

    @Test
    fun nothingPendingShowsNothing() {
        val state = inputs()
        assertNull(state.progress)
        assertEquals(0, state.badgeCount)
    }

    @Test
    fun anActiveTransferShowsItsProgressInTheChosenStyle() {
        val bar = inputs(transferActive = true, transferProgress = 0.4f, style = DockProgressStyle.Bar)
        assertEquals(0.4f, bar.progress!!, 0.0001f)
        assertEquals(DockProgressStyle.Bar, bar.style)
        assertEquals(DockProgressStyle.Ring, inputs(transferActive = true, style = DockProgressStyle.Ring).style)
    }

    @Test
    fun progressIsClampedToZeroAndOne() {
        assertEquals(1f, inputs(transferActive = true, transferProgress = 1.7f).progress!!, 0f)
        assertEquals(0f, inputs(transferActive = true, transferProgress = -0.3f).progress!!, 0f)
        assertEquals(0f, inputs(transferActive = true, transferProgress = Float.NaN).progress!!, 0f)
    }

    @Test
    fun anInactiveTransferOrAnOffSwitchShowsNoProgress() {
        assertNull(inputs(transferActive = false, transferProgress = 0.9f).progress)
        assertNull(inputs(transferActive = true, transferProgress = 0.9f, transferEnabled = false).progress)
    }

    @Test
    fun theBadgeIsOnePerCategoryWhateverTheItemCount() {
        assertEquals(1, inputs(bulletinUnread = 1).badgeCount)
        assertEquals(1, inputs(bulletinUnread = 250).badgeCount)
        assertEquals(2, inputs(bulletinUnread = 7, updateToken = "0.21.18").badgeCount)
        assertEquals(3, inputs(bulletinUnread = 7, updateToken = "0.21.18", criticalToken = "n1").badgeCount)
    }

    @Test
    fun aCategoryTheUserSwitchedOffNeverShows() {
        assertEquals(0, inputs(bulletinUnread = 5, bulletinEnabled = false).badgeCount)
        assertEquals(0, inputs(updateToken = "0.21.18", updateEnabled = false).badgeCount)
        assertEquals(0, inputs(criticalToken = "n1", criticalEnabled = false).badgeCount)
    }

    @Test
    fun aTransferNeverAddsToTheBadge() {
        assertEquals(0, inputs(transferActive = true, transferProgress = 0.5f).badgeCount)
    }

    @Test
    fun focusClearsCriticalAndUpdateButNotTransferOrBulletin() {
        val ack = DockFocusAcknowledgement()
        val before = inputs(
            transferActive = true, transferProgress = 0.5f, bulletinUnread = 3,
            criticalToken = "n1", updateToken = "0.21.18", acknowledgement = ack
        )
        assertEquals(3, before.badgeCount)
        ack.onFocus(criticalToken = "n1", updateToken = "0.21.18")
        val after = inputs(
            transferActive = true, transferProgress = 0.5f, bulletinUnread = 3,
            criticalToken = "n1", updateToken = "0.21.18", acknowledgement = ack
        )
        assertEquals(1, after.badgeCount)
        assertEquals(0.5f, after.progress!!, 0f)
    }

    @Test
    fun aNewNoticeOrANewerUpdateAfterFocusBadgesAgain() {
        val ack = DockFocusAcknowledgement()
        ack.onFocus(criticalToken = "n1", updateToken = "0.21.18")
        assertEquals(0, inputs(criticalToken = "n1", updateToken = "0.21.18", acknowledgement = ack).badgeCount)
        assertEquals(1, inputs(criticalToken = "n2", updateToken = "0.21.18", acknowledgement = ack).badgeCount)
        assertEquals(1, inputs(criticalToken = "n1", updateToken = "0.21.19", acknowledgement = ack).badgeCount)
    }

    @Test
    fun theBulletinBadgeFollowsReadStateNotFocus() {
        val ack = DockFocusAcknowledgement()
        ack.onFocus(criticalToken = null, updateToken = null)
        assertEquals(1, inputs(bulletinUnread = 4, acknowledgement = ack).badgeCount)
        assertEquals(0, inputs(bulletinUnread = 0, acknowledgement = ack).badgeCount)
    }
}
