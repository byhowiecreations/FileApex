package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class SharePortControlTest {
    @Test
    fun withoutAHandlerThePortCannotBeChanged() {
        SharePortControl.handler = null
        assertEquals(false, SharePortControl.available)
    }
}
