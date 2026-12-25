package com.fileapex.cli.dash

import com.fileapex.domain.transfer.LiveTransferStats
import org.junit.Assert.assertEquals
import org.junit.Test

class CliTransferLabelTest {
    private val stats = LiveTransferStats(isActive = true, currentFileName = "trip.mp4", destinationDeviceName = "Phone")

    @Test
    fun aSendNamesItsTarget() = assertEquals("Sending: trip.mp4 -> Phone", cliTransferLabel(stats, isTransferring = true))

    @Test
    fun aReceiveNamesItsSource() =
        assertEquals("Receiving: trip.mp4 <- Phone", cliTransferLabel(stats.copy(isReceiving = true), isTransferring = true))

    @Test
    fun aTransferWithoutANameStillShowsAndNothingRunningShowsNothing() {
        assertEquals("Sending: In-flight transfer", cliTransferLabel(LiveTransferStats(), isTransferring = true))
        assertEquals("", cliTransferLabel(LiveTransferStats(), isTransferring = false))
    }
}
