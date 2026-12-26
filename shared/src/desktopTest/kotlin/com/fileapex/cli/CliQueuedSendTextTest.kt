package com.fileapex.cli

import org.junit.Assert.assertEquals
import org.junit.Test

/** Every send to another device goes through the queue, so being queued says nothing about the device being offline. */
class CliQueuedSendTextTest {
    private val names = mapOf("a" to "Phone", "b" to "Laptop")

    @Test
    fun aDeviceThatIsOnlineIsBeingSentTo() {
        assertEquals("Sending to Phone in the background. The queue shows what is left.", queuedSendText(names, online = setOf("a", "b", "other"), targets = listOf("a")))
    }

    @Test
    fun onlyADeviceThatIsAwayIsCalledOffline() {
        assertEquals("Phone is offline. The transfer waits in the queue.", queuedSendText(names, online = setOf("b"), targets = listOf("a")))
        assertEquals(
            "Sending to Laptop in the background. The queue shows what is left. Phone is offline. The transfer waits in the queue.",
            queuedSendText(names, online = setOf("b"), targets = listOf("a", "b"))
        )
    }
}
