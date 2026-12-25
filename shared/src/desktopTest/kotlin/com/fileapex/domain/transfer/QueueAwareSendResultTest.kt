package com.fileapex.domain.transfer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueAwareSendResultTest {
    private fun batch(failures: Map<String, String> = emptyMap()) = TransferBatchResult(
        results = listOf(MultiCopyResult("a.mp4", emptySet(), failures)),
        summaryMessage = "done",
        allFailed = false,
        partialFailure = failures.isNotEmpty()
    )

    @Test
    fun aQueuedSendOnlySaysThatItStarted() {
        assertTrue(QueueAwareSendResult(null, listOf("My iPad"), "Sending to My iPad").onlySaysItStarted)
        assertTrue(QueueAwareSendResult(batch(), listOf("My iPad"), "Sending to My iPad").onlySaysItStarted)
    }

    @Test
    fun aFinishedOrFailedCopyIsNewsOfItsOwn() {
        assertFalse(QueueAwareSendResult(batch(), emptyList(), "Copied").onlySaysItStarted)
        assertFalse(QueueAwareSendResult(batch(mapOf("d1" to "Disk full")), listOf("My iPad"), "Sending").onlySaysItStarted)
    }
}
