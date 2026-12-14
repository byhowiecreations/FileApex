package com.fileapex.tailscale

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TsnetHelperClientTest {
    /** A helper that answers over pipes; [answer] returns the reply line for a request line, or null to stay silent. */
    private class FakeHelper(val hello: Boolean = true, val answer: (String) -> String?) {
        private val toClient = PipedOutputStream()
        private val fromClient = PipedInputStream()
        private val clientWrites = PipedOutputStream(fromClient)
        val received = CopyOnWriteArrayList<String>()
        private val exited = CountDownLatch(1)
        @Volatile var exitCode = 0

        val process = TsnetHelperProcess(
            input = PipedInputStream(toClient),
            output = clientWrites,
            waitFor = { exited.await(5, TimeUnit.SECONDS); exitCode },
            destroy = { exitCode = 137; die() },
        )

        init {
            thread(isDaemon = true) {
                if (hello) toClient.write("{\"id\":0,\"op\":\"ready\",\"version\":1,\"ok\":true}\n".toByteArray())
                val reader = fromClient.bufferedReader()
                while (true) {
                    val line = reader.readLine() ?: break
                    received += line
                    answer(line)?.let { toClient.write((it + "\n").toByteArray()); toClient.flush() }
                }
                die()
            }
        }

        fun send(line: String) { toClient.write((line + "\n").toByteArray()); toClient.flush() }

        fun die(code: Int = exitCode) { exitCode = code; runCatching { toClient.close() }; exited.countDown() }
    }

    private fun client(helper: FakeHelper?, notes: MutableList<String> = CopyOnWriteArrayList(), timeoutMs: Long = 2_000) =
        TsnetHelperClient(spawn = { helper?.process }, note = { notes += it }, defaultTimeoutMs = timeoutMs)

    private fun idOf(line: String) = Regex("\"id\":(\\d+)").find(line)!!.groupValues[1]

    @Test
    fun nothingIsSpawnedUntilAStartIsRequested() {
        var spawned = 0
        val client = TsnetHelperClient(spawn = { spawned++; null }, note = {})
        assertNull(client.call("poll"))
        assertNull(client.call("peers"))
        assertFalse(client.running())
        assertEquals(0, spawned)
    }

    @Test
    fun aStartSpawnsTheHelperAndReturnsItsReply() {
        val helper = FakeHelper { """{"id":${idOf(it)},"ok":true,"ip":"100.64.0.9","backend":"Running"}""" }
        val notes = CopyOnWriteArrayList<String>()
        val client = client(helper, notes)
        val reply = client.call("start", mapOf("authKey" to "k", "sharePort" to 8080), spawnIfNeeded = true)!!
        assertTrue(reply.ok)
        assertEquals("100.64.0.9", reply.ip)
        assertEquals("Running", reply.backend)
        assertTrue(client.running())
        assertTrue(notes.any { it.contains("helper ready") })
    }

    @Test
    fun theAuthKeyNeverAppearsInANote() {
        val helper = FakeHelper { """{"id":${idOf(it)},"ok":true}""" }
        val notes = CopyOnWriteArrayList<String>()
        client(helper, notes).call("start", mapOf("authKey" to "tskey-secret"), spawnIfNeeded = true)
        assertTrue(notes.none { it.contains("tskey-secret") })
    }

    @Test
    fun repliesAreMatchedToRequestsEvenWhenTheyArriveOutOfOrder() {
        val held = CopyOnWriteArrayList<String>()
        val helper = FakeHelper { line ->
            if (line.contains("\"op\":\"start\"")) { held += line; null }
            else """{"id":${idOf(line)},"ok":true,"backend":"Running"}"""
        }
        val client = client(helper, timeoutMs = 5_000)
        var startReply: TsnetReply? = null
        val starter = thread { startReply = client.call("start", spawnIfNeeded = true) }
        while (held.isEmpty()) Thread.sleep(10)
        assertEquals("Running", client.call("poll")?.backend)
        helper.send("""{"id":${idOf(held[0])},"ok":true,"ip":"100.64.0.1"}""")
        starter.join(3_000)
        assertEquals("100.64.0.1", startReply?.ip)
    }

    @Test
    fun aHelperThatDiesAnswersEveryWaitingCallWithNullAndRecordsTheExitCode() {
        val helper = FakeHelper { line -> if (line.contains("\"op\":\"start\"")) { null } else """{"id":${idOf(line)},"ok":true}""" }
        val notes = CopyOnWriteArrayList<String>()
        val client = client(helper, notes, timeoutMs = 5_000)
        var reply: TsnetReply? = TsnetReply(id = -1)
        val waiting = thread { reply = client.call("start", spawnIfNeeded = true) }
        while (helper.received.isEmpty()) Thread.sleep(10)
        helper.die(code = 2)
        waiting.join(3_000)
        assertNull(reply)
        assertFalse(client.running())
        assertEquals(2, client.lastExitCode()!!)
        assertTrue(notes.any { it.contains("exited") && it.contains("2") })
        assertNull(client.call("poll"))
    }

    @Test
    fun aStartAfterACrashSpawnsAFreshHelper() {
        var spawns = 0
        val first = FakeHelper { null }
        val second = FakeHelper { """{"id":${idOf(it)},"ok":true,"ip":"100.64.0.5"}""" }
        val client = TsnetHelperClient(spawn = { spawns++; if (spawns == 1) first.process else second.process }, note = {}, defaultTimeoutMs = 3_000)
        thread { Thread.sleep(150); first.die(code = 2) }
        assertNull(client.call("start", spawnIfNeeded = true))
        assertEquals("100.64.0.5", client.call("start", spawnIfNeeded = true)?.ip)
        assertEquals(2, spawns)
    }

    @Test
    fun aSilentHelperTimesOutWithoutBeingKilled() {
        val helper = FakeHelper { null }
        val client = client(helper, timeoutMs = 300)
        assertNull(client.call("start", spawnIfNeeded = true))
        assertTrue(client.running())
    }

    @Test
    fun aHelperThatNeverSaysReadyIsTreatedAsNotStarted() {
        val helper = FakeHelper(hello = false) { null }
        val notes = CopyOnWriteArrayList<String>()
        val client = TsnetHelperClient(spawn = { helper.process }, note = { notes += it }, defaultTimeoutMs = 300, readyTimeoutMs = 200)
        assertNull(client.call("start", spawnIfNeeded = true))
        assertTrue(notes.any { it.contains("not ready") })
    }

    @Test
    fun theForwardPortIsSentToEveryFreshHelperBeforeItsStart() {
        val helper = FakeHelper { """{"id":${idOf(it)},"ok":true}""" }
        val client = client(helper)
        client.rememberForwardPort(9443)
        client.call("start", spawnIfNeeded = true)
        val ops = helper.received.map { Regex("\"op\":\"(\\w+)\"").find(it)!!.groupValues[1] }
        assertEquals(listOf("forwardPort", "start"), ops)
        assertTrue(helper.received[0].contains("\"port\":9443"))
    }

    @Test
    fun shutdownClosesTheHelperInputAndWaitsForItToEnd() {
        val helper = FakeHelper { """{"id":${idOf(it)},"ok":true}""" }
        val client = client(helper)
        client.call("start", spawnIfNeeded = true)
        client.shutdown()
        assertFalse(client.running())
        assertEquals(0, client.lastExitCode()!!)
    }
}
