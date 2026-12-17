package com.fileapex.data.clipboard

import com.fileapex.domain.model.ClipboardPayload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cut fills the clipboard with items that move on paste; a later copy starts a fresh copy set. */
class TransferClipboardCutTest {
    private fun payload(path: String) = ClipboardPayload(
        sourceDeviceId = "self", sourceDeviceName = "Mac", sourceHost = "", sourcePort = 0,
        remoteAbsolutePath = path, fileName = path.substringAfterLast('/'), sizeBytes = 1, mimeType = "text/plain",
        isLocalSource = true, isDirectory = false
    )

    @After fun reset() = TransferClipboard.clear()

    @Test fun cutReplacesWhatWasCopiedAndMovesOnPaste() {
        TransferClipboard.copyAll(listOf(payload("/a/1.txt")))
        TransferClipboard.cutAll(listOf(payload("/a/2.txt")))
        assertTrue(TransferClipboard.moveOnPaste.value)
        assertEquals(listOf("/a/2.txt"), TransferClipboard.peekAll().map { it.remoteAbsolutePath })
    }

    @Test fun aCopyAfterACutStartsAFreshCopySet() {
        TransferClipboard.cutAll(listOf(payload("/a/2.txt")))
        TransferClipboard.copyAll(listOf(payload("/a/3.txt")))
        assertFalse(TransferClipboard.moveOnPaste.value)
        assertEquals(listOf("/a/3.txt"), TransferClipboard.peekAll().map { it.remoteAbsolutePath })
    }

    @Test fun clearingForgetsTheCut() {
        TransferClipboard.cutAll(listOf(payload("/a/2.txt")))
        TransferClipboard.clear()
        assertFalse(TransferClipboard.moveOnPaste.value)
    }
}
