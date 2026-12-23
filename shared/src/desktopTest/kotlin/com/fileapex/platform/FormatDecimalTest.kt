package com.fileapex.platform

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class FormatDecimalTest {
    private lateinit var saved: Locale

    @Before fun remember() { saved = Locale.getDefault() }

    @After fun restore() { Locale.setDefault(saved) }

    @Test fun roundsToTheRequestedDigits() {
        Locale.setDefault(Locale.US)
        assertEquals("1.3", formatDecimal(1.25, 1))
        assertEquals("1", formatDecimal(0.5 + 0.4, 0))
        assertEquals("1024.0", formatDecimal(1024.0, 1))
        assertEquals("-3.14", formatDecimal(-3.14159, 2))
    }

    @Test fun followsTheDevicesNumberFormat() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("2,5", formatDecimal(2.5, 1))
    }

    @Test fun rejectsAnAbsurdDigitCount() {
        assertThrows(IllegalArgumentException::class.java) { formatDecimal(1.0, -1) }
        assertThrows(IllegalArgumentException::class.java) { formatDecimal(1.0, 12) }
    }
}
