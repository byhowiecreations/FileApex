package com.fileapex.drop

import com.fileapex.friends.transfer.FriendsWire
import com.fileapex.iroh.IrohStream
import com.fileapex.iroh.memoryLinkPair
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestDropResumeTest {
    @get:Rule val temp = TemporaryFolder()

    @Before fun clean() = com.fileapex.domain.transfer.TransferActivityGuard.reset()

    @After fun cleanAfter() = com.fileapex.domain.transfer.TransferActivityGuard.reset()

    private var clock = 5_000_000L
    private val drops = GuestDrops(now = { clock }, maxLive = 3)
    private val id = "a".repeat(32)
    private val secret = "b".repeat(32)
    private val token = "c".repeat(64)

    private fun fileOf(size: Int) = temp.newFile().apply { writeBytes(ByteArray(size) { (it * 7 % 251).toByte() }) }

    private fun newDrop(file: java.io.File, modified: Long? = file.lastModified()) =
        checkNotNull(drops.create(file.path, "movie.mp4", file.length(), 10 * 60_000L, modified))

    private fun tokenOf(d: CreatedDrop, file: java.io.File) = GuestDropWire.fileToken(d.id, file.length(), file.lastModified())

    // wire

    @Test fun aResumeRequestRoundTrips() {
        val bytes = GuestDropWire.encodeResumeRequest(id, secret, 1234L, token)
        assertEquals(DropRequest(id, secret, DropResume(1234L, token)), GuestDropWire.parseRequest(bytes))
    }

    @Test fun aFirstRequestAndAFirstResumeRequestBothParse() {
        assertEquals(DropRequest(id, secret, null), GuestDropWire.parseRequest(GuestDropWire.encodeRequest(id, secret)))
        assertEquals(DropRequest(id, secret, DropResume(0L, "")), GuestDropWire.parseRequest(GuestDropWire.encodeResumeRequest(id, secret, 0L, "")))
    }

    @Test fun malformedResumeRequestsAreRejected() {
        fun parse(text: String) = GuestDropWire.parseRequest(text.encodeToByteArray())
        assertNull(parse("v2\n$id\n$secret\n-1\n$token"))
        assertNull(parse("v2\n$id\n$secret\nabc\n$token"))
        assertNull(parse("v2\n$id\n$secret\n10"))
        assertNull(parse("v2\n$id\n$secret\n10\nnot-a-token"))
        assertNull(parse("v2\n$id\n$secret\n10\n$token\nextra"))
        assertNull(parse("v3\n$id\n$secret\n10\n$token"))
        assertNull(parse("v2\nzz\n$secret\n10\n$token"))
    }

    @Test fun theFileTokenIsStableAndChangesWithTheFile() {
        val base = GuestDropWire.fileToken(id, 1000L, 55L)
        assertEquals(base, GuestDropWire.fileToken(id, 1000L, 55L))
        assertEquals(64, base.length)
        assertNotEquals(base, GuestDropWire.fileToken(id, 1001L, 55L))
        assertNotEquals(base, GuestDropWire.fileToken(id, 1000L, 56L))
        assertNotEquals(base, GuestDropWire.fileToken("d".repeat(32), 1000L, 55L))
    }

    // serving

    private class Reply(val head: List<String>, val body: ByteArray)

    private suspend fun fetch(stream: IrohStream, request: ByteArray, take: Long? = null): Reply {
        FriendsWire.writeFrame(stream, request)
        val head = FriendsWire.readFrame(stream, 5_000L).decodeToString().split("\n")
        val out = ByteArrayOutputStream()
        if (head[0] == "ok") {
            val start = head.getOrNull(2)?.toLongOrNull()?.takeIf { head.size >= 5 } ?: 0L
            val want = take ?: (head[1].toLong() - start)
            var got = 0L
            while (got < want) {
                val chunk = stream.read((want - got).coerceAtMost(64 * 1024).toInt()) ?: break
                out.write(chunk)
                got += chunk.size
            }
            if (take == null) FriendsWire.writeRaw(stream, GuestDropWire.RECEIPT)
        }
        return Reply(head, out.toByteArray())
    }

    private suspend fun session(request: ByteArray, take: Long? = null): Pair<Reply, DropServe> = coroutineScope {
        val (client, host) = memoryLinkPair()
        val served = async(Dispatchers.IO) { GuestDropServer.serve(BoundedStream(host.accept()!!.stream), drops, requestTimeoutMs = 2_000L) }
        val reply = fetch(BoundedStream(client.open("peer-b")), request, take)
        reply to served.await()
    }

    @Test fun aResumeRequestFromZeroGetsTheWholeFileAndTheToken() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(700_000)
            val d = newDrop(file)
            val (reply, served) = session(GuestDropWire.encodeResumeRequest(d.id, d.secret, 0L, ""))
            assertEquals(listOf("ok", "700000", "0", tokenOf(d, file), "movie.mp4"), reply.head)
            assertArrayEquals(file.readBytes(), reply.body)
            assertEquals(DropServe.Served, served)
            assertEquals(listOf("no", "used"), session(GuestDropWire.encodeRequest(d.id, d.secret)).first.head)
        }
    }

    @Test fun aDownloadThatDroppedCarriesOnFromTheByteItStopped() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(4_000_000)
            val d = newDrop(file)
            val (client, host) = memoryLinkPair()
            val firstServe = async(Dispatchers.IO) { GuestDropServer.serve(BoundedStream(host.accept()!!.stream), drops, requestTimeoutMs = 2_000L) }
            val s = BoundedStream(client.open("peer-b"))
            val first = fetch(s, GuestDropWire.encodeResumeRequest(d.id, d.secret, 0L, ""), take = 1_000_000L)
            val token = first.head[3]
            s.abort()
            firstServe.join()
            val (second, served) = session(GuestDropWire.encodeResumeRequest(d.id, d.secret, 1_000_000L, token))
            assertEquals("1000000", second.head[2])
            assertEquals(3_000_000, second.body.size)
            assertArrayEquals(file.readBytes(), first.body + second.body)
            assertEquals(DropServe.Served, served)
            assertEquals(listOf("no", "used"), session(GuestDropWire.encodeRequest(d.id, d.secret)).first.head)
        }
    }

    @Test fun aGuestThatHasEveryByteButNoReceiptSpendsTheLinkWithZeroBytesSent() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(5_000)
            val d = newDrop(file)
            val (reply, served) = session(GuestDropWire.encodeResumeRequest(d.id, d.secret, 5_000L, tokenOf(d, file)))
            assertEquals("5000", reply.head[2])
            assertEquals(0, reply.body.size)
            assertEquals(DropServe.Served, served)
            assertEquals(listOf("no", "used"), session(GuestDropWire.encodeRequest(d.id, d.secret)).first.head)
        }
    }

    @Test fun aFileThatChangedSinceTheFirstTryIsToldChangedAndTheLinkStaysUsable() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(5_000)
            val d = newDrop(file)
            val (reply, served) = session(GuestDropWire.encodeResumeRequest(d.id, d.secret, 100L, "0".repeat(64)))
            assertEquals(listOf("no", "changed"), reply.head)
            assertEquals(DropServe.Failed("changed"), served)
            assertEquals("ok", session(GuestDropWire.encodeRequest(d.id, d.secret)).first.head[0])
        }
    }

    @Test fun aLinkWithNoKnownModifiedTimeCannotBeResumed() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(4_000_000)
            val d = newDrop(file, modified = null)
            val (client, host) = memoryLinkPair()
            val firstServe = async(Dispatchers.IO) { GuestDropServer.serve(BoundedStream(host.accept()!!.stream), drops, requestTimeoutMs = 2_000L) }
            val s = BoundedStream(client.open("peer-b"))
            val first = fetch(s, GuestDropWire.encodeResumeRequest(d.id, d.secret, 0L, ""), take = 10L)
            assertEquals("", first.head[3])
            s.abort()
            firstServe.join()
            val (reply, _) = session(GuestDropWire.encodeResumeRequest(d.id, d.secret, 10L, ""))
            assertEquals(listOf("no", "changed"), reply.head)
        }
    }

    @Test fun anOffsetPastTheEndIsRefusedAndTheLinkStaysUsable() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(5_000)
            val d = newDrop(file)
            val (reply, _) = session(GuestDropWire.encodeResumeRequest(d.id, d.secret, 5_001L, tokenOf(d, file)))
            assertEquals(listOf("no", "bad"), reply.head)
            assertEquals("ok", session(GuestDropWire.encodeRequest(d.id, d.secret)).first.head[0])
        }
    }

    @Test fun aFirstRequestStillGetsTheOldThreeFieldReply() = runBlocking {
        withTimeout(30_000L) {
            val file = fileOf(1_000)
            val d = newDrop(file)
            val (reply, _) = session(GuestDropWire.encodeRequest(d.id, d.secret))
            assertEquals(listOf("ok", "1000", "movie.mp4"), reply.head)
        }
    }

    // takeover of a lease whose connection went quiet

    @Test fun aQuietLeaseIsTakenOverByTheLinkHolderAfterTenSeconds() {
        val file = fileOf(100)
        val d = newDrop(file)
        val old = (drops.begin(d.id, d.secret) as DropBegin.Granted).lease
        clock += 9_000L
        assertEquals(DropRefusal.Busy, (drops.begin(d.id, d.secret) as DropBegin.Refused).reason)
        clock += 1_000L
        val fresh = (drops.begin(d.id, d.secret) as DropBegin.Granted).lease
        assertTrue(old.expired())
        assertFalse(fresh.expired())
        old.release()
        assertEquals(DropRefusal.Busy, (drops.begin(d.id, d.secret) as? DropBegin.Refused)?.reason)
        fresh.complete()
        assertEquals(DropRefusal.Used, (drops.begin(d.id, d.secret) as DropBegin.Refused).reason)
    }

    @Test fun aLeaseThatKeepsSendingIsNeverTakenOver() {
        val file = fileOf(100)
        val d = newDrop(file)
        val lease = (drops.begin(d.id, d.secret) as DropBegin.Granted).lease
        repeat(5) {
            clock += 9_000L
            lease.touch()
            assertEquals(DropRefusal.Busy, (drops.begin(d.id, d.secret) as DropBegin.Refused).reason)
        }
    }

    @Test fun aWrongSecretNeverTakesOverALease() {
        val file = fileOf(100)
        val d = newDrop(file)
        drops.begin(d.id, d.secret)
        clock += 60_000L
        assertEquals(DropRefusal.Denied, (drops.begin(d.id, "0".repeat(32)) as DropBegin.Refused).reason)
    }
}
