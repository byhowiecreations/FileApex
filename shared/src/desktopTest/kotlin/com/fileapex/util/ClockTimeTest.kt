package com.fileapex.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTimeTest {
    @Test fun formatsHoursMinutesSecondsAndMillisInTheSystemZone() {
        val epoch = 1_700_000_123_456L
        val expected = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").format(Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()))
        assertEquals(expected, formatClockTime(epoch))
    }

    @Test fun alwaysHasTheFixedShape() {
        listOf(0L, 999L, 86_399_999L, System.currentTimeMillis()).forEach {
            assertTrue(formatClockTime(it), Regex("""\d{2}:\d{2}:\d{2}\.\d{3}""").matches(formatClockTime(it)))
        }
    }
}
