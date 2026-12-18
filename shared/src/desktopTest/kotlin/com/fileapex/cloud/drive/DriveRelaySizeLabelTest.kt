package com.fileapex.cloud.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveRelaySizeLabelTest {
    private val mib = 1024L * 1024L
    private val gib = 1024L * mib

    @Test
    fun sizesUnderOneGigabyteStayInMegabytes() {
        assertEquals("700 MB", DriveRelayPolicy.formatBytesLabel(700 * mib))
        assertEquals("1023.5 MB", DriveRelayPolicy.formatBytesLabel(1023 * mib + mib / 2))
    }

    @Test
    fun sizesFromOneGigabyteUpReadInGigabytes() {
        assertEquals("1 GB", DriveRelayPolicy.formatBytesLabel(gib))
        assertEquals("1.5 GB", DriveRelayPolicy.formatBytesLabel(gib + gib / 2))
        assertEquals("5 GB", DriveRelayPolicy.formatBytesLabel(5 * gib))
        assertEquals("5.1 GB", DriveRelayPolicy.formatBytesLabel(5 * gib + gib / 10 + mib))
    }
}
