package com.fileapex.iroh

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertTrue
import org.junit.Test

/** The in-memory link must fail a writer that is waiting on a full pipe the moment the other side aborts, as a real stream does. */
class MemoryIrohLinkAbortTest {
    @Test
    fun anAbortWakesAWriterThatIsWaitingOnAFullPipe() = runBlocking {
        val (client, host) = memoryLinkPair()
        val visitor = client.open("peer-b")
        val server = host.accept()!!.stream
        val writer = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                repeat(100) { server.write(ByteArray(16)) }
                null
            } catch (e: CancellationException) {
                e
            }
        }
        yield()
        visitor.abort()
        val failure = withTimeout(2_000L) { writer.await() }
        assertTrue("the writer was not failed by the abort", failure != null)
    }
}
