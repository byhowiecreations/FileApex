package com.fileapex.domain.share

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinSharePostTest {
    private val texts = mutableListOf<String>()
    private val posts = mutableListOf<Pair<List<String>, String>>()
    private var failOn: String? = null
    private val post = BulletinSharePost(
        postText = { texts += it },
        postFiles = { files, caption ->
            if (files.any { it.fileName == failOn }) error("disk")
            posts += files.map { it.fileName } to caption
        }
    )

    private fun file(name: String) = IncomingShareFile(name, "/tmp/example/$name", 3)

    @Test
    fun sharedTextIsPostedAsText() = runBlocking {
        val payload = IncomingSharePayload("s", emptyList(), text = "https://example.com")
        assertTrue(payload.isText)
        assertTrue(payload.isReady)
        post.post(payload)
        assertEquals(listOf("https://example.com"), texts)
        assertTrue(posts.isEmpty())
        assertFalse(post.holdsFiles)
    }

    @Test
    fun everythingSharedTogetherIsPostedTogetherWithItsCaption() = runBlocking {
        post.post(IncomingSharePayload("s", listOf(file("a"), file("b"), file("c")), text = "Trip"))
        assertEquals(listOf(listOf("a", "b", "c") to "Trip"), posts)
        assertTrue(texts.isEmpty())
        assertTrue("posted files are read from where they are, so they must stay", post.holdsFiles)
    }

    @Test
    fun aFailedPostLeavesNothingBehindAndARetryPostsTheWholeShareOnce() = runBlocking {
        val payload = IncomingSharePayload("s", listOf(file("a"), file("b")))
        failOn = "b"
        assertTrue(runCatching { post.post(payload) }.isFailure)
        assertFalse(post.holdsFiles)
        failOn = null
        post.post(payload)
        post.post(payload)
        assertEquals(listOf(listOf("a", "b")), posts.map { it.first })
    }

    @Test
    fun filesStillBeingCopiedAreNotPosted() = runBlocking {
        val pending = IncomingSharePayload("s", listOf(IncomingShareFile("a", "", 0)), text = "Trip")
        assertFalse(pending.isReady)
        assertTrue(runCatching { post.post(pending) }.isFailure)
        assertTrue(runCatching { post.post(IncomingSharePayload("s", emptyList())) }.isFailure)
        assertTrue(posts.isEmpty() && texts.isEmpty())
    }
}
