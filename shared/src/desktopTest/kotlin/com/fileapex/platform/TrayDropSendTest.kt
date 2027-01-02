package com.fileapex.platform

import com.fileapex.i18n.AppI18n
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One recipient that fails does not stop the others, and the result names who did not get the files. */
class TrayDropSendTest {
    private val got = mutableListOf<String>()

    private fun send(ids: List<String>, failing: Set<String> = emptySet(), answer: TrayActionMessage? = null) = runBlocking {
        sendTrayDropFiles(
            ids, listOf("/a.txt"),
            toFriend = { if (it in failing) throw IOException("no friend") else got += it },
            toDevices = { devices -> if (devices.any { it in failing }) throw IOException("no device") else answer.also { got += devices } }
        )
    }

    @Test
    fun everyoneGetsTheFiles() {
        val result = send(listOf("friend:a", "phone", "laptop"), answer = TrayActionMessage("Sending to Phone", false))
        assertEquals(listOf("friend:a", "phone", "laptop"), got)
        assertEquals(emptyList<String>(), result.unsentIds)
        assertEquals(TrayActionMessage("Sending to Phone", false), result.message)
    }

    @Test
    fun devicesThatFailAreNamedAndTheFriendIsNot() {
        val result = send(listOf("friend:a", "phone"), failing = setOf("phone"))
        assertEquals(listOf("friend:a"), got)
        assertEquals(listOf("phone"), result.unsentIds)
        assertEquals(TrayActionMessage("no device", true), result.message)
    }

    @Test
    fun aFriendThatFailsDoesNotStopTheDevices() {
        val result = send(listOf("friend:a", "phone"), failing = setOf("friend:a"))
        assertEquals(listOf("phone"), got)
        assertEquals(listOf("friend:a"), result.unsentIds)
        assertTrue(result.message.isError)
    }

    @Test
    fun anErrorAnswerCountsAsNotSent() {
        assertEquals(listOf("phone"), send(listOf("phone"), answer = TrayActionMessage("all failed", true)).unsentIds)
    }

    @Test
    fun friendsAloneGetTheShortSentText() {
        val result = send(listOf("friend:a"))
        assertEquals(AppI18n.plural("n_files_sent_short", 1, "1"), result.message.text)
        assertFalse(result.message.isError)
    }
}
