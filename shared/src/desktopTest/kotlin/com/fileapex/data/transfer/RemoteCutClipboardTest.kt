package com.fileapex.data.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.network.FileApexClient
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCutClipboardTest {
    private val item = RemoteFileItem("a.txt", "/d/a.txt", 1, 0, false, "text/plain")
    private val service = FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))

    @After fun clean() = TransferClipboard.clear()

    @Test fun cuttingRemoteItemsMarksThemToMoveOnPaste() {
        service.copyRemoteFiles("peer", "Peer", "10.0.0.5", 4000, listOf(item), cut = true)
        assertTrue(TransferClipboard.moveOnPaste.value)
        assertFalse(TransferClipboard.peekAll().single().isLocalSource)
    }

    @Test fun copyingRemoteItemsStillPastesAsACopy() {
        service.copyRemoteFiles("peer", "Peer", "10.0.0.5", 4000, listOf(item))
        assertFalse(TransferClipboard.moveOnPaste.value)
    }
}
