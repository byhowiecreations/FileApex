package com.fileapex.data.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.domain.model.ClipboardPayload
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.network.FileApexClient
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** A paste is a transfer the user can see: it runs through the live progress guard and ends cleanly. */
class PasteProgressTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun fresh() { TransferActivityGuard.reset();  }

    @After fun clear() { TransferClipboard.clear(); TransferActivityGuard.reset();  }

    @Test fun aPastedFileShowsAsRunningWithProgressAndLeavesNothingRunning() {
        val src = File(tmp.newFolder("src"), "big.bin").apply { writeBytes(ByteArray(64 * 1024 * 1024) { 7 }) }
        val dest = tmp.newFolder("dest")
        TransferClipboard.copy(
            ClipboardPayload("self", "This device", "127.0.0.1", 0, src.path, src.name, src.length(), "application/octet-stream", isLocalSource = true)
        )
        val stop = AtomicBoolean(false)
        val sawActive = AtomicBoolean(false)
        val sawProgress = AtomicBoolean(false)
        val sampler = thread {
            while (!stop.get()) {
                val stats = TransferActivityGuard.statsFlow.value
                if (TransferActivityGuard.isTransferActive()) sawActive.set(true)
                if (stats.isActive && stats.progress > 0f) sawProgress.set(true)
            }
        }

        runBlocking {
            FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))
                .pasteIntoLocal(dest.path, emptyMap()) { }
        }
        stop.set(true)
        sampler.join()

        assertEquals(src.length(), File(dest, "big.bin").length())
        assertTrue(sawActive.get())
        assertTrue(sawProgress.get())
        assertFalse(TransferActivityGuard.isTransferActive())
    }
}
