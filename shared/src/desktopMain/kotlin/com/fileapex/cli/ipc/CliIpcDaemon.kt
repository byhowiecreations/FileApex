package com.fileapex.cli.ipc

import com.fileapex.cli.dash.CliClusterEngine
import com.fileapex.cli.commands.CliCommandHandler
import com.fileapex.util.cancellableCatching
import java.io.PrintWriter
import java.io.File
import java.io.IOException
import com.fileapex.platform.DesktopInstanceWire
import com.fileapex.platform.LocalConnection
import com.fileapex.platform.LocalIpc
import com.fileapex.platform.LocalListener
import com.fileapex.platform.DesktopPlatformPaths
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object CliIpcDaemon {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private var listener: LocalListener? = null
    private val clients = ConcurrentHashMap.newKeySet<LocalConnection>()
    private val slots = Semaphore(8)
    private const val REQUEST_TIMEOUT_MS = 10_000
    private const val PROMPT_TIMEOUT_MS = 10 * 60_000

    /** Listens on this user's CLI socket under [directory]; false when it cannot, which is logged by type only. */
    @Synchronized fun start(directory: File = DesktopPlatformPaths.applicationSupportDirectory(), requestTimeoutMs: Int = REQUEST_TIMEOUT_MS): Boolean {
        if (listener != null) return true
        return cancellableCatching {
            val bound = LocalIpc.listen(LocalIpc.directoryFor(directory), SOCKET)
            listener = bound
            scope.launch {
                try {
                    while (true) {
                        slots.acquire()
                        var assigned = false
                        try {
                            val client = bound.accept()
                            clients.add(client)
                            scope.launch {
                                try { handleClient(client, requestTimeoutMs) }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { println("CliIpcDaemon: client ended :: ${e::class.simpleName}"); client.close() }
                                finally { clients.remove(client) }
                            }.invokeOnCompletion { slots.release() }
                            assigned = true
                        } finally { if (!assigned) slots.release() }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: IOException) { if (listener === bound) println("CliIpcDaemon: listener ended :: ${e::class.simpleName}") }
            }
            true
        }.onFailure { error ->
            println("CliIpcDaemon: Could not start :: ${error::class.simpleName}")
        }.getOrDefault(false)
    }

    fun stop() {
        cancellableCatching("CliIpcDaemon stop") {
            listener?.close()
            listener = null
            clients.forEach { it.close() }
        }
    }

    const val SOCKET = "cli"

    private suspend fun handleClient(socket: LocalConnection, requestTimeoutMs: Int) {
        socket.use { s ->
            s.soTimeout = 1500
            if (!DesktopInstanceWire.deadline(s) { DesktopInstanceWire.serverAccept(s, "cli") }) return
            val reader = java.io.BufferedInputStream(s.input)
            val writer = PrintWriter(s.output, true, Charsets.UTF_8)

            // The request must arrive promptly; once a command runs the socket may stay quiet for as long as it takes.
            s.soTimeout = requestTimeoutMs
            val firstLine = reader.readBoundedLine() ?: return
            s.soTimeout = 0
            // Check if this is a structured CLI request or legacy path handoff
            val request = cancellableCatching("CliIpcDaemon handleClient") {
                json.decodeFromString<CliRequest>(firstLine)
            }.getOrNull()

            if (request != null) {
                if (request.requestType != "COMMAND") {
                    handleDashboardRequest(request, writer)
                    return
                }

                val handler = CliCommandHandler(
                    out = { text ->
                        val packet = CliIpcPacket.Stdout(text)
                        writer.println(json.encodeToString<CliIpcPacket>(packet))
                    },
                    err = { text ->
                        val packet = CliIpcPacket.Stderr(text)
                        writer.println(json.encodeToString<CliIpcPacket>(packet))
                    },
                    onProgress = { percent, speed, eta, sent, total ->
                        val packet = CliIpcPacket.Progress(percent, speed, eta, sent, total)
                        writer.println(json.encodeToString<CliIpcPacket>(packet))
                    },
                    prompt = { question ->
                        val packet = CliIpcPacket.Prompt(question)
                        writer.println(json.encodeToString<CliIpcPacket>(packet))
                        s.soTimeout = PROMPT_TIMEOUT_MS
                        val responseLine = try { reader.readBoundedLine() } catch (_: java.net.SocketTimeoutException) { null } finally { s.soTimeout = 0 }
                        if (responseLine != null) {
                            cancellableCatching("CliIpcDaemon handleClient 2") {
                                val inputPacket = json.decodeFromString<CliIpcPacket>(responseLine)
                                (inputPacket as? CliIpcPacket.Input)?.text
                            }.getOrNull() ?: responseLine
                        } else {
                            null
                        }
                    }
                )

                val exitCode = handler.execute(request.args, request.cwd)
                val exitPacket = CliIpcPacket.Exit(exitCode)
                writer.println(json.encodeToString<CliIpcPacket>(exitPacket))
            }
        }
    }

    private suspend fun handleDashboardRequest(request: CliRequest, writer: PrintWriter) {
        when (request.requestType) {
            "DASH_STATE" -> {
                val parts = request.payload.split(",")
                val highlight = parts.getOrNull(0)?.toBooleanStrictOrNull() ?: false
                val force = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: false
                val state = CliClusterEngine.fetchClusterState(highlight, force)
                val packet = CliIpcPacket.DashState(state)
                writer.println(json.encodeToString<CliIpcPacket>(packet))
            }
            "DASH_SEND" -> {
                val paths = request.args
                val deviceIds = request.payload.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val result = CliClusterEngine.sendLocalPaths(paths, deviceIds)
                writer.println(json.encodeToString<CliIpcPacket>(result))
            }
            "DASH_REMOTE_LIST" -> {
                val deviceId = request.payload
                val path = request.args.firstOrNull().orEmpty()
                val result = CliClusterEngine.listRemoteFiles(deviceId, path)
                writer.println(json.encodeToString<CliIpcPacket>(result))
            }
            "DASH_RETRIEVE" -> {
                val deviceId = request.payload
                val remotePath = request.args.firstOrNull().orEmpty()
                val isDir = request.args.getOrNull(1)?.toBooleanStrictOrNull() ?: false
                val result = CliClusterEngine.retrieveRemoteItem(deviceId, remotePath, isDir)
                writer.println(json.encodeToString<CliIpcPacket>(result))
            }
            "DASH_CLIP_SEND" -> {
                val deviceId = request.payload
                val result = CliClusterEngine.sendClipboard(deviceId)
                writer.println(json.encodeToString<CliIpcPacket>(result))
            }
            "DASH_CLIP_PULL" -> {
                val deviceId = request.payload
                val result = CliClusterEngine.pullClipboard(deviceId)
                writer.println(json.encodeToString<CliIpcPacket>(result))
            }
            "DASH_QUEUE_LIST" -> {
                val queue = CliClusterEngine.getQueue()
                val packet = CliIpcPacket.DashQueueList(queue)
                writer.println(json.encodeToString<CliIpcPacket>(packet))
            }
            "DASH_QUEUE_REMOVE" -> {
                val indices = request.args.mapNotNull { it.toIntOrNull() }
                val result = CliClusterEngine.removeFromQueue(indices)
                writer.println(json.encodeToString<CliIpcPacket>(result))
            }
            else -> {
                val packet = CliIpcPacket.Stderr("Unknown dashboard request type: ${request.requestType}")
                writer.println(json.encodeToString<CliIpcPacket>(packet))
            }
        }
    }
}

