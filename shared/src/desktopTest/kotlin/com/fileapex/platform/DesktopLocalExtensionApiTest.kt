package com.fileapex.platform

import com.fileapex.network.LocalShareDevice
import com.fileapex.friends.FriendShareTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLocalExtensionApiTest {
    private class Rig(
        var queued: SendOutcome = SendOutcome(sent = true, queued = false, message = "Sent 2 files"),
        val friendTargets: List<FriendShareTarget> = emptyList(),
        var friendAccepted: Boolean = true
    ) {
        val sent = mutableListOf<Pair<List<String>, List<String>>>()
        val files = mutableListOf<Pair<List<String>, String>>()
        val texts = mutableListOf<String>()
        val friendSends = mutableListOf<Pair<List<String>, String>>()
        var failWith: Throwable? = null
        val api = DesktopLocalExtensionApi(
            devices = { listOf(ShareRow("d1", "Fold", false, true), ShareRow("d2", "Studio", false, false), ShareRow("d3", "Gone", true, true)) },
            sendOrQueue = { paths, ids -> failWith?.let { throw it }; sent += paths to ids; queued },
            postFiles = { paths, caption -> failWith?.let { throw it }; files += paths to caption },
            postText = { texts += it },
            text = { key -> key },
            friends = { friendTargets },
            sendFriendPaths = { paths, key -> friendSends += paths to key; friendAccepted }
        )
    }

    @Test
    fun onlyLiveDevicesAreListedAndOnlineOnesAreReady() = runBlocking {
        assertEquals(
            listOf(LocalShareDevice("d1", "Fold", true), LocalShareDevice("d2", "Studio", false)),
            Rig().api.devices()
        )
    }

    @Test
    fun aSentFileIsOkWithTheQueueMessage() = runBlocking {
        val rig = Rig()
        val result = rig.api.send(listOf("/a/one.jpg"), listOf("d1"))
        assertTrue(result.ok)
        assertEquals("Sent 2 files", result.message)
        assertEquals(listOf(listOf("/a/one.jpg") to listOf("d1")), rig.sent)
    }

    @Test
    fun aQueuedSendCountsAsOk() = runBlocking {
        val rig = Rig(SendOutcome(sent = false, queued = true, message = "Queued"))
        assertTrue(rig.api.send(listOf("/a"), listOf("d2")).ok)
    }

    @Test
    fun aSendThatNeitherWentNorQueuedFails() = runBlocking {
        val rig = Rig(SendOutcome(sent = false, queued = false, message = "Could not send"))
        val result = rig.api.send(listOf("/a"), listOf("d2"))
        assertFalse(result.ok)
        assertEquals("Could not send", result.message)
    }

    @Test
    fun aThrownErrorIsAFailureWithItsMessage() = runBlocking {
        val rig = Rig().also { it.failWith = IllegalStateException("not ready") }
        val result = rig.api.send(listOf("/a"), listOf("d1"))
        assertFalse(result.ok)
        assertEquals("not ready", result.message)
    }

    @Test
    fun everySelectedFileIsPostedTogetherWithTheTextAsCaption() = runBlocking {
        val rig = Rig()
        assertTrue(rig.api.postBulletin("caption", listOf("/a/one.jpg", " ", "/a/two.jpg")).ok)
        assertEquals(listOf(listOf("/a/one.jpg", "/a/two.jpg") to "caption"), rig.files)
        assertTrue(rig.texts.isEmpty())
    }

    @Test
    fun aRefusedPostSaysWhy() = runBlocking {
        val rig = Rig().also { it.failWith = IllegalStateException("too many") }
        val result = rig.api.postBulletin("", listOf("/a/one.jpg"))
        assertFalse(result.ok)
        assertEquals("too many", result.message)
    }

    @Test fun finderListsFriendsWithoutAddingThemToThePairedDeviceRepository() = runBlocking {
        val rig = Rig(friendTargets = listOf(FriendShareTarget("key", "Alex", "Family")))
        assertEquals(LocalShareDevice("friend:key", "Alex (Family)", true), rig.api.devices().last())
    }

    @Test fun finderFriendIdsNeverReachThePairedDeviceTransferQueue() = runBlocking {
        val rig = Rig(friendTargets = listOf(FriendShareTarget("key", "Alex", "Family")))
        val result = rig.api.send(listOf("/a/file"), listOf("d1", "friend:key"))
        assertTrue(result.ok)
        assertEquals(listOf(listOf("/a/file") to listOf("d1")), rig.sent)
        assertEquals(listOf(listOf("/a/file") to "key"), rig.friendSends)
    }

    @Test fun forgedOrRemovedFriendTargetsAreRejectedBeforeAnyDispatch() = runBlocking {
        val rig = Rig()
        assertFalse(rig.api.send(listOf("/a/file"), listOf("d1", "friend:missing")).ok)
        assertTrue(rig.sent.isEmpty())
        assertTrue(rig.friendSends.isEmpty())
    }

    @Test fun partialHandoffReportsAcceptedTargetsSoARetryDoesNotResendThem() = runBlocking {
        val rig = Rig(friendTargets = listOf(FriendShareTarget("key", "Alex", "Family")), friendAccepted = false)
        val result = rig.api.send(listOf("/a/file"), listOf("d1", "friend:key"))
        assertFalse(result.ok)
        assertEquals(listOf("d1"), result.acceptedIds)
    }

    @Test
    fun aBulletinPostWithOnlyTextPostsTheText() = runBlocking {
        val rig = Rig()
        assertTrue(rig.api.postBulletin("hello", emptyList()).ok)
        assertEquals(listOf("hello"), rig.texts)
        assertTrue(rig.files.isEmpty())
    }
}
