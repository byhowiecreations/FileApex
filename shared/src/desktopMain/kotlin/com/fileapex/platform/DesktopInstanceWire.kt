package com.fileapex.platform

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * What the app, the service and the CLI say to each other over [LocalIpc]. The socket directory keeps other users out; the
 * hello line only makes a client and an app of different versions refuse each other instead of misreading frames.
 */
internal object DesktopInstanceWire {
    const val MAX_FRAME = 256 * 1024
    const val VERSION = 1
    private const val MAX_HELLO = 64
    private val timers = ScheduledThreadPoolExecutor(1) { task -> Thread(task, "FileApex-LocalDeadline").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }

    /** True when the client's hello names this protocol version and [purpose]; the answer byte tells the client either way. */
    fun serverAccept(connection: LocalConnection, purpose: String): Boolean {
        val line = readHello(connection)
        val accepted = line == "fileapex-ipc $VERSION $purpose"
        connection.output.write(if (accepted) 1 else 0)
        connection.output.flush()
        return accepted
    }

    fun clientHello(connection: LocalConnection, purpose: String): Boolean {
        connection.output.write("fileapex-ipc $VERSION $purpose\n".encodeToByteArray())
        connection.output.flush()
        return connection.input.read() == 1
    }

    private fun readHello(connection: LocalConnection): String {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val next = connection.input.read()
            if (next < 0 || next == '\n'.code) break
            if (bytes.size() >= MAX_HELLO) throw IOException("Invalid local hello")
            bytes.write(next)
        }
        return bytes.toString(Charsets.UTF_8)
    }

    fun readFrame(connection: LocalConnection): ByteArray {
        val input = DataInputStream(connection.input)
        val size = input.readInt()
        if (size !in 1..MAX_FRAME) throw IOException("Invalid local request size")
        return ByteArray(size).also { input.readFully(it) }
    }

    fun writeFrame(connection: LocalConnection, bytes: ByteArray) {
        if (bytes.size !in 1..MAX_FRAME) throw IOException("Local request is too large")
        DataOutputStream(connection.output).apply { writeInt(bytes.size); write(bytes); flush() }
    }

    fun <T> deadline(connection: LocalConnection, action: () -> T): T {
        val timeout = timers.schedule({
            try { connection.close() } catch (e: IOException) { println("DesktopInstance: socket cleanup failed :: ${e::class.simpleName}") }
        }, 3, TimeUnit.SECONDS)
        return try { action() } finally { timeout.cancel(false) }
    }
}
