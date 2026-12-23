package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.network.loopback.connectTcp
import kotlin.test.Test
import kotlin.test.assertTrue

/** A phone that was suspended or restarted must get its port back at once, while the old connections still linger on it. */
class ShareServerRebindTest {
    private val port = 18_000 + kotlin.random.Random.nextInt(1_000)
    private val reuse = true

    private fun server(reuse: Boolean) = FileApexServer(
        port = port,
        reuseAddress = reuse,
        identityProvider = { LocalIdentity(deviceId = "rebind-test", deviceName = "Test", rootPath = "/tmp", sharePort = port) }
    )

    private fun answers(): Boolean {
        val connection = connectTcp("127.0.0.1", port, 3_000, 3_000)
        return try {
            connection.write("GET /api/v1/health HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n".encodeToByteArray())
            val buffer = ByteArray(512)
            var total = 0
            while (true) {
                val read = connection.read(buffer)
                if (read < 0) break
                total += read
            }
            total > 0
        } finally {
            connection.close()
        }
    }

    @Test
    fun theSamePortBindsAgainRightAfterAServedConnectionWasClosedByTheServer() {
        val first = server(reuse).also { it.start() }
        assertTrue(answers())
        first.stop(gracePeriodMillis = 0, timeoutMillis = 250)
        val second = server(reuse)
        try {
            second.start()
            assertTrue(second.isRunning)
            assertTrue(answers())
        } finally {
            second.stop(gracePeriodMillis = 0, timeoutMillis = 250)
        }
    }
}
