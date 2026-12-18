package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacActivationPolicyTest {
    private val requested = mutableListOf<Long>()

    @Test fun hidingTheDockIconRequestsTheAccessoryPolicy() {
        val policy = MacActivationPolicy { requested += it; true }

        assertTrue(policy.hideDockIcon())
        assertEquals(listOf(1L), requested)
    }

    @Test fun showingTheDockIconRequestsTheRegularPolicy() {
        val policy = MacActivationPolicy { requested += it; true }

        assertTrue(policy.showDockIcon())
        assertEquals(listOf(0L), requested)
    }

    @Test fun aRefusalFromAppKitIsReportedNotHidden() {
        assertFalse(MacActivationPolicy { false }.hideDockIcon())
    }
}
