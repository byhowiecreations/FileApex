package com.fileapex.platform

import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The one local transport between the app, the service and the CLI: a Unix domain socket in a private per-user directory. */
class LocalIpcTest {
    private lateinit var runtime: File
    private val posix = Files.getFileStore(File(System.getProperty("java.io.tmpdir")).toPath()).supportsFileAttributeView("posix")

    @Before fun setUp() { // Socket paths are capped near 100 bytes and the default temp directory on macOS is already long.
        runtime = (File("/tmp").takeIf { it.isDirectory }?.let { Files.createTempDirectory(it.toPath(), "fa") } ?: Files.createTempDirectory("fa")).toFile() }

    @After fun tearDown() { runtime.deleteRecursively() }

    private fun app(name: String = "app") = File(runtime, name).also { it.mkdirs() }

    private fun dir(app: File = app()) = LocalIpc.directoryFor(app, runtime)

    @Test fun theSocketDirectoryIsStablePerAppDirectoryAndShortEnoughForASocketPath() {
        val first = LocalIpc.directoryFor(app("one"), runtime)
        assertEquals(first, LocalIpc.directoryFor(app("one"), runtime))
        assertTrue(first != LocalIpc.directoryFor(app("two"), runtime))
        val long = File(runtime, "x".repeat(200)).also { it.mkdirs() }
        assertTrue(File(LocalIpc.directoryFor(long, runtime), "launch.sock").path.encodeToByteArray().size < 100)
    }

    @Test fun bytesTravelBothWaysBetweenAListenerAndAClient() {
        val directory = dir()
        LocalIpc.listen(directory, "t").use { listener ->
            val echo = thread { listener.accept().use { c -> c.output.write(c.input.readNBytes(5).reversedArray()); c.output.flush() } }
            LocalIpc.connect(directory, "t", 1000).use { c ->
                c.output.write("hello".encodeToByteArray()); c.output.flush()
                assertEquals("olleh", c.input.readNBytes(5).decodeToString())
            }
            echo.join(2000)
        }
    }

    @Test fun theSocketAndItsDirectoryAreOwnerOnly() {
        assumeTrue(posix)
        val directory = dir()
        LocalIpc.listen(directory, "t").use {
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(directory.toPath())))
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(File(directory, "t.sock").toPath())))
        }
    }

    @Test fun aDirectoryOthersCanEnterIsRefused() {
        assumeTrue(posix)
        val directory = dir()
        Files.createDirectories(directory.toPath())
        Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        try { LocalIpc.listen(directory, "t").close(); throw AssertionError("a shared directory was accepted") } catch (_: IOException) { }
    }

    @Test fun aSocketLeftByADeadOwnerIsReplacedButALiveOneIsNotStolen() {
        val directory = dir()
        val first = LocalIpc.listen(directory, "t")
        try { LocalIpc.listen(directory, "t").close(); throw AssertionError("a live listener was replaced") } catch (_: IOException) { }
        first.close()
        java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX).use { dead ->
            dead.bind(java.net.UnixDomainSocketAddress.of(File(directory, "t.sock").toPath()))
        }
        assertTrue(File(directory, "t.sock").exists())
        LocalIpc.listen(directory, "t").use { second ->
            val answer = thread { second.accept().use { it.output.write(7); it.output.flush() } }
            LocalIpc.connect(directory, "t", 1000).use { assertEquals(7, it.input.read()) }
            answer.join(2000)
        }
    }

    @Test fun closingTheListenerRemovesTheSocketAndNothingAcceptsAfterwards() {
        val directory = dir()
        LocalIpc.listen(directory, "t").close()
        assertFalse(File(directory, "t.sock").exists())
        try { LocalIpc.connect(directory, "t", 300).close(); throw AssertionError("connected to nothing") } catch (_: LocalIpc.NotListening) { }
    }

    @Test fun aClosedListenerWakesABlockedAccept() {
        val listener = LocalIpc.listen(dir(), "t")
        var ended: Throwable? = null
        val waiter = thread { try { listener.accept().close() } catch (e: IOException) { ended = e } }
        Thread.sleep(150)
        listener.close()
        waiter.join(2000)
        assertTrue(ended is IOException)
    }

    @Test fun aSilentPeerEndsAReadAtTheTimeout() {
        val directory = dir()
        LocalIpc.listen(directory, "t").use { listener ->
            val quiet = thread { listener.accept().use { Thread.sleep(1500) } }
            LocalIpc.connect(directory, "t", 1000).use { c ->
                c.soTimeout = 200
                val began = System.nanoTime()
                try { c.input.read(); throw AssertionError("read returned") } catch (_: SocketTimeoutException) { }
                assertTrue((System.nanoTime() - began) / 1_000_000 < 1200)
            }
            quiet.join(3000)
        }
    }

    @Test fun aLargeWriteToASlowReaderCompletesWithoutLoss() {
        val directory = dir()
        val payload = ByteArray(6 * 1024 * 1024) { (it % 251).toByte() }
        LocalIpc.listen(directory, "t").use { listener ->
            var received = ByteArray(0)
            val reader = thread { listener.accept().use { c -> Thread.sleep(300); received = c.input.readNBytes(payload.size) } }
            LocalIpc.connect(directory, "t", 1000).use { c -> c.output.write(payload); c.output.flush() }
            reader.join(10_000)
            assertTrue(payload.contentEquals(received))
        }
    }

    @Test fun aPeerThatClosesGivesEndOfStreamNotAnError() {
        val directory = dir()
        LocalIpc.listen(directory, "t").use { listener ->
            val bye = thread { listener.accept().close() }
            LocalIpc.connect(directory, "t", 1000).use { assertEquals(-1, it.input.read()) }
            bye.join(2000)
        }
    }

    @Test fun aSocketPathBeyondTheSystemLimitIsNamedNotReportedAsNoApp() {
        val deep = File(runtime, "d".repeat(120)).also { it.mkdirs() }
        val directory = LocalIpc.directoryFor(app(), deep)
        val listen = runCatching { LocalIpc.listen(directory, "t") }.exceptionOrNull()
        assertTrue(listen is IOException && listen.message.orEmpty().contains("too long"))
        val connect = runCatching { LocalIpc.connect(directory, "t", 300) }.exceptionOrNull()
        assertTrue(connect is IOException && connect !is LocalIpc.NotListening && connect.message.orEmpty().contains("too long"))
    }
}
