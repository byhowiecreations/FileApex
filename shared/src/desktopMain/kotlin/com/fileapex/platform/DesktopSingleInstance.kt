package com.fileapex.platform

import com.fileapex.domain.launch.DesktopLaunchRequest
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.StandardWatchEventKinds
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Holds process ownership independently of database, share-server and GUI readiness. The lock file is never unlinked. */
class DesktopSingleInstance private constructor(
    private val directory: File,
    private val channel: FileChannel,
    private val lease: FileLock
) : Closeable {
    @Volatile private var server: LocalListener? = null
    private val clients = ConcurrentHashMap.newKeySet<LocalConnection>()
    private val workers = ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8),
        { task -> Thread(task, "FileApex-LaunchClient").apply { isDaemon = true } })
    @Volatile private var stopped = false

    private fun listen(initial: DesktopLaunchRequest, receive: (DesktopLaunchRequest) -> Boolean) {
        if (!receive(initial)) throw IOException("Initial app request was refused (${initial.shape()})")
        val listener = LocalIpc.listen(LocalIpc.directoryFor(directory), SOCKET)
        server = listener
        Thread({
            try {
                while (!stopped) {
                    val client = listener.accept()
                    clients.add(client)
                    try { workers.execute { handle(client, receive) } }
                    catch (_: RejectedExecutionException) { clients.remove(client); client.close() }
                }
            } catch (e: IOException) {
                if (!stopped) println("DesktopInstance: listener stopped :: ${e::class.simpleName}")
            }
        }, "FileApex-LaunchListener").apply { isDaemon = true; start() }
    }

    private fun handle(client: LocalConnection, receive: (DesktopLaunchRequest) -> Boolean) {
        try {
            client.use {
                client.soTimeout = 1500
                DesktopInstanceWire.deadline(client) {
                    if (!DesktopInstanceWire.serverAccept(client, "launch")) return@deadline
                    val request = Json.decodeFromString<DesktopLaunchRequest>(DesktopInstanceWire.readFrame(client).decodeToString())
                    client.output.apply { write(if (receive(request)) 1 else 0); flush() }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            println("DesktopInstance: launch request ended :: ${e::class.simpleName}")
        } finally { clients.remove(client) }
    }

    /** App shutdown stops requests but retains ownership until the JVM exits, while databases may still be closing. */
    fun stopForwarding() {
        stopped = true
        attempt("listener") { server?.close() }
        clients.forEach { client -> attempt("client") { client.close() } }
        workers.shutdownNow()
    }

    /** Every shutdown step runs even when an earlier one fails; the failure is logged by type only. */
    private inline fun attempt(step: String, block: () -> Unit) {
        try { block() } catch (e: IOException) { println("DesktopInstance: could not close $step :: ${e::class.simpleName}") }
    }

    override fun close() = synchronized(owners) {
        try { stopForwarding() } finally {
            owners.remove(directory.canonicalPath, this)
            try { lease.release() } finally { channel.close() }
        }
    }

    companion object {
        const val SOCKET = "launch"
        private val owners = HashMap<String, DesktopSingleInstance>()

        fun start(directory: File, request: DesktopLaunchRequest, receive: (DesktopLaunchRequest) -> Boolean): DesktopSingleInstance? {
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create app data directory")
            val path = directory.canonicalPath
            FileSystems.getDefault().newWatchService().use { watch ->
                directory.toPath().register(watch, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE)
                val began = System.nanoTime()
                while (System.nanoTime() - began < TimeUnit.SECONDS.toNanos(10)) {
                    val owner = synchronized(owners) {
                        if (path in owners) null else claim(directory)?.also { owners[path] = it }
                    }
                    if (owner != null) {
                        try { owner.listen(request, receive); return owner }
                        catch (e: Exception) { owner.close(); throw e }
                    }
                    val accepted = try { forward(directory, request) } catch (_: IOException) { null }
                    if (accepted == true) return null
                    if (accepted == false) throw IOException("The running app cannot accept this request")
                    // File events wake startup waiters; the bounded poll also observes an owner's crash releasing its OS lock.
                    watch.poll(250, TimeUnit.MILLISECONDS)?.let { it.pollEvents(); it.reset() }
                }
            }
            throw IOException("The existing app did not accept the launch; no second app was started")
        }

        /** Takes the OS lock for [directory], or returns null while another process holds it; the channel never outlives a failed claim. */
        internal fun claim(directory: File, tryLock: (FileChannel) -> FileLock? = { it.tryLock() }): DesktopSingleInstance? {
            val opened = FileChannel.open(File(directory, "app-instance.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            var owner: DesktopSingleInstance? = null
            var lock: FileLock? = null
            try {
                lock = try { tryLock(opened) } catch (_: OverlappingFileLockException) { null }
                if (lock != null) owner = DesktopSingleInstance(directory, opened, lock)
            } finally {
                if (owner == null) {
                    try { lock?.release() } finally { opened.close() }
                }
            }
            return owner
        }

        private fun forward(directory: File, request: DesktopLaunchRequest): Boolean {
            val connection = try { LocalIpc.connect(LocalIpc.directoryFor(directory), SOCKET, 1000) }
                catch (e: LocalIpc.NotListening) { throw IOException("App handoff is not ready", e) }
            connection.use {
                connection.soTimeout = 1500
                return DesktopInstanceWire.deadline(connection) {
                    if (!DesktopInstanceWire.clientHello(connection, "launch")) throw IOException("App authentication failed")
                    DesktopInstanceWire.writeFrame(connection, Json.encodeToString(request).encodeToByteArray())
                    when (connection.input.read()) { 1 -> true; 0 -> false; else -> throw IOException("App handoff was interrupted") }
                }
            }
        }

        fun stopLiveForwarding() {
            synchronized(owners) { owners.values.toList() }.forEach { it.stopForwarding() }
        }
    }
}
