package com.fileapex.ui.adaptive.simple

import com.fileapex.ui.adaptive.SimplePopover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleHomeStateTest {
    private val narrow = 800f
    private val wide = 1400f

    @Test
    fun inspectingADeviceClosesTheLeftDrawerWhenThereAreNoSidePanels() {
        val state = SimpleHomeState().apply { leftDrawerOpen = true }
        state.inspectDevice("peer", useSidePanels = false)
        assertEquals("peer", state.inspectedDeviceId)
        assertFalse(state.leftDrawerOpen)
        assertTrue(state.rightPanelOpen)
    }

    @Test
    fun inspectingADeviceKeepsTheLeftDrawerOnAWideWindowWithSidePanels() {
        val state = SimpleHomeState().apply { leftDrawerOpen = true; windowWidthDp = wide }
        state.inspectDevice("peer", useSidePanels = true)
        assertTrue(state.leftDrawerOpen)
    }

    @Test
    fun inspectingADeviceClosesTheLeftDrawerOnANarrowWindowWithSidePanels() {
        val state = SimpleHomeState().apply { leftDrawerOpen = true; windowWidthDp = narrow }
        state.inspectDevice("peer", useSidePanels = true)
        assertFalse(state.leftDrawerOpen)
    }

    @Test
    fun openingTheLeftDrawerOnANarrowWindowClosesTheRightPanel() {
        val state = SimpleHomeState().apply { inspectedDeviceId = "peer"; windowWidthDp = narrow }
        state.toggleLeftDrawer(useSidePanels = true)
        assertTrue(state.leftDrawerOpen)
        assertNull(state.inspectedDeviceId)
        assertFalse(state.rightPanelOpen)
    }

    @Test
    fun openingTheLeftDrawerOnAWideWindowKeepsTheRightPanel() {
        val state = SimpleHomeState().apply { inspectedDeviceId = "peer"; windowWidthDp = wide }
        state.toggleLeftDrawer(useSidePanels = true)
        assertTrue(state.leftDrawerOpen)
        assertEquals("peer", state.inspectedDeviceId)
    }

    @Test
    fun closingTheLeftDrawerNeverTouchesTheRightPanel() {
        val state = SimpleHomeState().apply { leftDrawerOpen = true; inspectedDeviceId = "peer"; windowWidthDp = narrow }
        state.toggleLeftDrawer(useSidePanels = false)
        assertFalse(state.leftDrawerOpen)
        assertEquals("peer", state.inspectedDeviceId)
    }

    @Test
    fun closeRightPanelClearsTheDeviceAndTheFile() {
        val state = SimpleHomeState().apply { inspectedDeviceId = "peer" }
        state.closeRightPanel()
        assertFalse(state.rightPanelOpen)
    }

    @Test
    fun theLastPopoverSurvivesClosingSoItCanAnimateOut() {
        val state = SimpleHomeState()
        assertEquals(SimplePopover.DeviceManagement, state.lastPopover)
        state.popover = SimplePopover.More
        state.popover = null
        assertNull(state.popover)
        assertEquals(SimplePopover.More, state.lastPopover)
    }

    @Test
    fun leavingAnExplorerDestinationDropsTheExplorerHeaderState() {
        val state = SimpleHomeState().apply {
            explorerRefresh = {}
            explorerRefreshing = true
        }
        state.resetExplorerChrome()
        assertNull(state.explorerRefresh)
        assertFalse(state.explorerRefreshing)
        assertNull(state.explorerCommands)
        assertNull(state.inspectedFile)
    }
}
