package com.fileapex.platform

import java.net.BindException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLifecycleLogFailureTest {
    @Test
    fun aFailureLineNamesTheStepTheExceptionTypeAndItsMessage() {
        val line = DesktopLifecycleLog.failureLine("share server did not start on port 8080", BindException("Address already in use: bind"))
        assertEquals("share server did not start on port 8080 :: BindException: Address already in use: bind", line)
    }

    @Test
    fun aFailureLineIsOneShortLineWithoutAStackTrace() {
        val error = IllegalStateException("first\nsecond\tthird " + "x".repeat(500))
        val line = DesktopLifecycleLog.failureLine("step", error)
        assertFalse(line.contains('\n'))
        assertFalse(line.contains('\t'))
        assertTrue(line.length < 300)
        assertTrue(line.startsWith("step :: IllegalStateException: first second third"))
    }

    @Test
    fun theCauseIsNamedWhenTheOuterErrorHasNoMessage() {
        val line = DesktopLifecycleLog.failureLine("step", RuntimeException(null as String?, BindException("Address already in use")))
        assertEquals("step :: RuntimeException caused by BindException: Address already in use", line)
    }

    @Test
    fun aFailureWithoutAnyMessageStillNamesItsType() {
        assertEquals("step :: IllegalStateException", DesktopLifecycleLog.failureLine("step", IllegalStateException()))
    }
}
