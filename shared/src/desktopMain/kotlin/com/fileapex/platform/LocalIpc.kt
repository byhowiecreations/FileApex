package com.fileapex.platform

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ClosedSelectorException
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/**
 * The only local transport between the app, the background service and the CLI: a Unix domain socket in a directory only
 * this user can enter. The directory's permissions are the access control; no port and no credential file exist.
 */
internal object LocalIpc {
    private const val OWNER_ONLY_DIRECTORY = "rwx------"
    private const val OWNER_ONLY_FILE = "rw-------"

    /** The socket directory for one app data directory: a short hashed name keeps the path under the 104 byte socket limit. */
    fun directoryFor(appDirectory: File, runtimeRoot: File = defaultRuntimeRoot()): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(appDirectory.canonicalPath.encodeToByteArray())
        return File(runtimeRoot, "fileapex-" + digest.take(4).joinToString("") { "%02x".format(it) })
    }

    private fun defaultRuntimeRoot(): File =
        System.getenv("XDG_RUNTIME_DIR")?.let(::File)?.takeIf { it.isAbsolute && it.isDirectory } ?: File(System.getProperty("java.io.tmpdir"))

    /** Socket paths are capped near 104 bytes (108 on Linux and Windows); a longer one is named instead of looking like a missing app. */
    private const val MAX_PATH_BYTES = 100

    private fun socketFile(directory: File, name: String): File = File(directory, "$name.sock").also {
        if (it.path.encodeToByteArray().size > MAX_PATH_BYTES) throw IOException("Local socket path is too long for this system")
    }

    /** Nothing is listening on the socket: no app is running for this user. */
    class NotListening(cause: Throwable? = null) : IOException("Nothing is listening", cause)

    fun listen(directory: File, name: String): LocalListener {
        prepare(directory)
        val file = socketFile(directory, name)
        clearStale(file)
        val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        try {
            server.bind(UnixDomainSocketAddress.of(file.toPath()), 8)
            restrict(file)
        } catch (e: IOException) {
            server.close()
            file.delete()
            throw e
        }
        return LocalListener(file, server)
    }

    fun connect(directory: File, name: String, timeoutMs: Int): LocalConnection {
        val channel = SocketChannel.open(StandardProtocolFamily.UNIX)
        var connected = false
        try {
            channel.configureBlocking(false)
            val address = UnixDomainSocketAddress.of(socketFile(directory, name).toPath())
            val done = try { channel.connect(address) } catch (e: IOException) { throw NotListening(e) }
            if (!done) Selector.open().use { selector ->
                channel.register(selector, SelectionKey.OP_CONNECT)
                if (selector.select(timeoutMs.toLong().coerceAtLeast(1)) == 0) throw NotListening(SocketTimeoutException("connect"))
                try { channel.finishConnect() } catch (e: IOException) { throw NotListening(e) }
            }
            connected = true
            return LocalConnection(channel)
        } finally {
            if (!connected) channel.close()
        }
    }

    /** Creates the private directory, or refuses one that someone else owns or that others can enter. */
    private fun prepare(directory: File) {
        val path = directory.toPath()
        val posix = Files.getFileStore(directory.parentFile.also { it.mkdirs() }.toPath()).supportsFileAttributeView("posix")
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (posix) Files.createDirectory(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY_DIRECTORY)))
            else Files.createDirectories(path)
        }
        if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Local socket directory is not a directory")
        if (!posix) return
        val owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS)
        if (owner.name != System.getProperty("user.name")) throw IOException("Local socket directory belongs to another user")
        if (PosixFilePermissions.toString(Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)) != OWNER_ONLY_DIRECTORY) throw IOException("Local socket directory is not private")
    }

    /** A socket file with no listener is left over from a crashed owner; one that answers belongs to a live owner and stays. */
    private fun clearStale(file: File) {
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        val live = try { connect(file.parentFile, file.nameWithoutExtension, 500).use { true } } catch (_: NotListening) { false }
        if (live) throw IOException("Another process is listening on the local socket")
        Files.delete(file.toPath())
    }

    private fun restrict(file: File) {
        if (Files.getFileStore(file.toPath()).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString(OWNER_ONLY_FILE))
        }
    }
}

internal class LocalListener(private val file: File, private val server: ServerSocketChannel) : Closeable {
    /** Blocks for the next client; closing the listener ends the wait with an [IOException]. */
    fun accept(): LocalConnection = LocalConnection(server.accept())

    override fun close() {
        try { server.close() } finally { file.delete() }
    }
}

/**
 * One accepted or opened local connection. Streams honour [soTimeout] like a socket does (0 waits forever), and [close] from
 * another thread ends a blocked read or write with an [IOException].
 */
internal open class LocalConnection(private val channel: SocketChannel) : Closeable {
    private val readSelector: Selector
    private val writeSelector: Selector
    private val readKey: SelectionKey
    private val writeKey: SelectionKey
    @Volatile var soTimeout: Int = 0

    init {
        channel.configureBlocking(false)
        readSelector = Selector.open()
        writeSelector = Selector.open()
        readKey = channel.register(readSelector, 0)
        writeKey = channel.register(writeSelector, 0)
    }

    val input: InputStream = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val buffer = ByteBuffer.wrap(b, off, len)
            while (true) {
                val count = guard { channel.read(buffer) }
                if (count != 0) return count
                await(readSelector, readKey, SelectionKey.OP_READ)
            }
        }
    }

    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            val buffer = ByteBuffer.wrap(b, off, len)
            while (buffer.hasRemaining()) {
                if (guard { channel.write(buffer) } == 0) await(writeSelector, writeKey, SelectionKey.OP_WRITE)
            }
        }
    }

    private fun <T> guard(block: () -> T): T = try { block() } catch (e: ClosedSelectorException) { throw SocketException("Connection closed") }

    private fun await(selector: Selector, key: SelectionKey, op: Int) {
        guard {
            key.interestOps(op)
            val timeout = soTimeout
            val ready = if (timeout > 0) selector.select(timeout.toLong()) else selector.select()
            selector.selectedKeys().clear()
            key.interestOps(0)
            if (!channel.isOpen) throw SocketException("Connection closed")
            if (ready == 0 && timeout > 0) throw SocketTimeoutException("Read timed out")
        }
    }

    override fun close() {
        try { channel.close() } finally {
            readSelector.close()
            writeSelector.close()
        }
    }
}
