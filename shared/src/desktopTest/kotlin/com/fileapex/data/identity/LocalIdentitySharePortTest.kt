package com.fileapex.data.identity

import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.platform.SharePortSelection
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The identity file lives under the Mac user's home here, so each test gets a temporary home. */
class LocalIdentitySharePortTest {
    private lateinit var home: File
    private var previousHome: String? = null

    @Before
    fun useTemporaryHome() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        previousHome = System.getProperty("user.home")
        home = Files.createTempDirectory("fileapex-identity-test").toFile()
        System.setProperty("user.home", home.absolutePath)
    }

    @After
    fun restoreHome() {
        previousHome?.let { System.setProperty("user.home", it) }
        if (this::home.isInitialized) home.deleteRecursively()
    }

    private fun seed(vararg lines: String) {
        val file = DesktopPlatformPaths.identityPropertiesFile()
        file.parentFile.mkdirs()
        file.writeText(lines.joinToString("\n", postfix = "\n"))
    }

    @Test
    fun anInstallWithoutAStoredPortDrawsOneOnceAndKeepsIt() {
        seed("deviceId=test-device")
        val first = loadLocalIdentity().sharePort
        assertTrue("$first", first in SharePortSelection.RANDOM_RANGE)
        repeat(20) { assertEquals(first, loadLocalIdentity().sharePort) }
        assertTrue(DesktopPlatformPaths.identityPropertiesFile().readText().contains("sharePort=$first"))
    }

    @Test
    fun aStoredPortIsNeverReplacedByADrawn() {
        seed("deviceId=test-device", "sharePort=9090")
        assertEquals(9090, loadLocalIdentity().sharePort)
    }

    @Test
    fun storingAPortWhileOthersReadNeverShowsAHalfWrittenFile() {
        seed("deviceId=test-device", "sharePort=22000")
        val failure = AtomicReference<String?>(null)
        val done = AtomicBoolean(false)
        val pool = Executors.newFixedThreadPool(5)
        val ready = CountDownLatch(1)
        pool.execute {
            ready.await()
            repeat(3000) { storeLocalSharePort(if (it % 2 == 0) 22002 else 22000) }
            done.set(true)
        }
        repeat(4) {
            pool.execute {
                ready.await()
                while (!done.get() && failure.get() == null) {
                    val port = loadLocalIdentity().sharePort
                    if (port != 22000 && port != 22002) failure.compareAndSet(null, "read port $port")
                }
            }
        }
        ready.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(120, java.util.concurrent.TimeUnit.SECONDS))
        assertNull(failure.get())
    }
}
