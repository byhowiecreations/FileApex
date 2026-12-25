package com.fileapex.push

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The sending device's side: when a closed iPhone is told that a file waits for it. */
class FileWaitingPushTest {
    private val iphone = PushAddress("ab".repeat(32))
    private val addresses = mutableMapOf("iphone" to iphone)
    private var result = PushResult.Sent
    private var now = 1_000_000L
    private val sent = mutableListOf<PushAddress>()
    private val push = FileWaitingPush({ addresses[it] }, { address -> sent += address; result }, { id, address -> addresses.remove(id, address) }, { now })

    private fun announce(row: String, vararg ids: String) = runBlocking { push.announce(row, ids.toList()) }

    @Test fun onlyADeviceThatGaveAnAddressIsTold() {
        announce("row", "honor", "iphone")
        assertEquals(listOf(iphone), sent)
    }

    @Test fun oneFileIsAnnouncedOnceHoweverOftenTheQueueLooks() {
        repeat(5) { announce("row", "iphone"); now += 60 * 60_000 }
        assertEquals(1, sent.size)
    }

    @Test fun manyFilesInARowMakeOneNotification() {
        repeat(20) { announce("row$it", "iphone"); now += 1_000 }
        assertEquals(1, sent.size)
        now += FileWaitingPush.QUIET_MS
        announce("later", "iphone")
        assertEquals(2, sent.size)
    }

    @Test fun aFailedPushIsTriedAgainAfterAWhileAndNotAtOnce() {
        result = PushResult.Failed
        announce("row", "iphone"); announce("row", "iphone")
        assertEquals(1, sent.size)
        now += 61_000
        result = PushResult.Sent
        announce("row", "iphone")
        now += FileWaitingPush.QUIET_MS
        announce("row", "iphone")
        assertEquals(2, sent.size)
    }

    @Test fun anAddressAppleNoLongerKnowsIsForgotten() {
        result = PushResult.Dead
        announce("row", "iphone")
        assertEquals(emptyMap<String, PushAddress>(), addresses)
    }

    /** The owner opened the app and closed it again: the next file is news, however soon it comes. */
    @Test fun aFileQueuedAfterTheIphoneWasOpenIsAnnouncedAgain() {
        announce("row", "iphone")
        runBlocking { push.reached(listOf("iphone")) }
        now += 1_000
        announce("next", "iphone")
        assertEquals(2, sent.size)
    }
}
