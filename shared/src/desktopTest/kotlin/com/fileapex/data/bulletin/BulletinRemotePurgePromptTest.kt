package com.fileapex.data.bulletin

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** One question covers every file another device asked to remove, so a deleted set never leaves files behind. */
class BulletinRemotePurgePromptTest {
    private val asked = BulletinRemoteFilePurgeCoordinator

    @After
    fun tearDown() { asked.takePrompts() }

    private fun prompt(id: String) = BulletinRemotePurgePrompt(id, "$id.jpg", "/downloads/$id.jpg")

    @Test
    fun everyFileWaitingIsPartOfTheSameQuestion() {
        (1..30).forEach { asked.requestPrompt(prompt("p$it")) }
        asked.requestPrompt(prompt("p1"))
        assertEquals((1..30).map { "p$it" }, asked.pendingPrompts.value.map { it.messageId })
        assertEquals(30, asked.takePrompts().size)
        assertTrue(asked.pendingPrompts.value.isEmpty())
    }
}
