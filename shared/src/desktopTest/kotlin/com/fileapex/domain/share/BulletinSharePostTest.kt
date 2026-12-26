package com.fileapex.domain.share

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinSharePostTest {
    private val texts = mutableListOf<String>()
    private val files = mutableListOf<Pair<String, String>>()
    private var failOn: String? = null
    private val post = BulletinSharePost(
        postText = { texts += it },
        postFile = { file, caption ->
            if (file.fileName == failOn) error("disk")
            files += file.fileName to caption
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
        assertTrue(files.isEmpty())
        assertFalse(post.holdsFiles)
    }

    @Test
    fun everySharedFileIsPostedAndTheCaptionGoesWithTheFirst() = runBlocking {
        post.post(IncomingSharePayload("s", listOf(file("a"), file("b"), file("c")), text = "Trip"))
        assertEquals(listOf("a" to "Trip", "b" to "", "c" to ""), files)
        assertTrue(texts.isEmpty())
        assertTrue("posted files are read from where they are, so they must stay", post.holdsFiles)
    }

    @Test
    fun aRetryPostsOnlyWhatIsStillMissing() = runBlocking {
        val payload = IncomingSharePayload("s", listOf(file("a"), file("b")))
        failOn = "b"
        assertTrue(runCatching { post.post(payload) }.isFailure)
        failOn = null
        post.post(payload)
        assertEquals(listOf("a", "b"), files.map { it.first })
    }

    @Test
    fun filesStillBeingCopiedAreNotPosted() = runBlocking {
        val pending = IncomingSharePayload("s", listOf(IncomingShareFile("a", "", 0)), text = "Trip")
        assertFalse(pending.isReady)
        assertTrue(runCatching { post.post(pending) }.isFailure)
        assertTrue(runCatching { post.post(IncomingSharePayload("s", emptyList())) }.isFailure)
        assertTrue(files.isEmpty() && texts.isEmpty())
    }
}
