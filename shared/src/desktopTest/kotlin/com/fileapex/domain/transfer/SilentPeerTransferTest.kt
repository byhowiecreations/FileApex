package com.fileapex.domain.transfer

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** One stuck file has to be noticed while the others still move. */
class SilentPeerTransferTest {
    private fun begin(key: String) {
        TransferActivityGuard.beginTransfer(fileName = key, deviceId = "fx-$key", streamKey = key)
        TransferActivityGuard.registerActivePeerTransfer(ActivePeerTransfer(key, "tx-$key", "fx-$key", "192.0.2.1", 1))
    }

    @Before
    fun clean() = TransferActivityGuard.reset()

    @After
    fun tearDown() = TransferActivityGuard.reset()

    @Test
    fun onlyTheFileThatStoppedMovingIsSilent() {
        begin("stuck")
        begin("moving")
        Thread.sleep(120)
        TransferActivityGuard.updateProgress(10, 100, streamKey = "moving")
        val silent = TransferActivityGuard.silentPeerTransfers(100L)
        assertEquals(listOf("stuck"), silent.map { it.transfer.streamKey })
    }

    @Test
    fun aRepeatedByteCountIsNotProgress() {
        begin("stuck")
        TransferActivityGuard.updateProgress(10, 100, streamKey = "stuck")
        Thread.sleep(120)
        TransferActivityGuard.updateProgress(10, 100, streamKey = "stuck")
        assertEquals(1, TransferActivityGuard.silentPeerTransfers(100L).size)
    }

    @Test
    fun aFinishedTransferIsForgotten() {
        begin("done")
        TransferActivityGuard.unregisterActivePeerTransfer("done")
        TransferActivityGuard.endTransfer("fx-done", "done")
        assertEquals(emptyList<Any>(), TransferActivityGuard.silentPeerTransfers(0L))
    }
}
