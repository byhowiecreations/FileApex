package com.fileapex.cli.ipc

import java.io.PrintWriter
import java.io.File
import java.io.IOException
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.platform.DesktopInstanceWire
import com.fileapex.platform.LocalConnection
import com.fileapex.platform.LocalIpc
import com.fileapex.util.cancellableCatching
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object CliIpcClient {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Forwards the command to the running app and returns its exit code, or null when no app is reachable.
     * A connection the app refuses, or loses before the command finished, is a failure with its own message.
     */
    fun forwardCommand(args: List<String>, cwd: String, directory: File = DesktopPlatformPaths.applicationSupportDirectory()): Int? {
        val socket = try {
            connectAuthenticated(directory, 800)
        } catch (_: AppNotReachable) {
            return null
        } catch (_: IOException) {
            System.err.println(REFUSED)
            return 1
        }
        try {
            socket.use { s ->
                val writer = PrintWriter(s.output, true, Charsets.UTF_8)
                val reader = java.io.BufferedInputStream(s.input)

                val request = CliRequest(args = args, cwd = cwd)
                writer.println(json.encodeToString(request))

                var lastWasProgress = false
                while (true) {
                    val line = reader.readBoundedLine() ?: break
                    val packet = cancellableCatching("CliIpcClient forwardCommand") {
                        json.decodeFromString<CliIpcPacket>(line)
                    }.getOrNull() ?: continue

                    when (packet) {
                        is CliIpcPacket.Stdout -> {
                            if (lastWasProgress) {
                                println()
                                lastWasProgress = false
                            }
                            println(packet.text)
                        }
                        is CliIpcPacket.Stderr -> {
                            if (lastWasProgress) {
                                println()
                                lastWasProgress = false
                            }
                            System.err.println(packet.text)
                        }
                        is CliIpcPacket.Progress -> {
                            renderProgressBar(packet)
                            lastWasProgress = true
                        }
                        is CliIpcPacket.Prompt -> {
                            if (lastWasProgress) {
                                println()
                                lastWasProgress = false
                            }
                            print(packet.question)
                            System.out.flush()
                            val answer = kotlin.io.readLine().orEmpty()
                            val inputPacket = CliIpcPacket.Input(answer)
                            writer.println(json.encodeToString<CliIpcPacket>(inputPacket))
                        }
                        is CliIpcPacket.Input -> {
                            // Daemon to client input not expected
                        }
                        is CliIpcPacket.Exit -> {
                            if (lastWasProgress) {
                                println()
                            }
                            return packet.code
                        }
                        else -> {
                            // Dashboard packets not processed in legacy forwardCommand
                        }
                    }
                }
                System.err.println(LOST)
                return 1
            }
        } catch (_: IOException) {
            System.err.println(LOST)
            return 1
        }
    }

    private fun renderProgressBar(p: CliIpcPacket.Progress) {
        val barWidth = 28
        if (p.percent >= 1f) {
            val bar = "█".repeat(barWidth)
            print("\r[$bar] 100%\u001b[K")
            System.out.flush()
            return
        }
        val filled = (p.percent * barWidth).toInt().coerceIn(0, barWidth)
        val empty = barWidth - filled
        val bar = "█".repeat(filled) + "░".repeat(empty)
        val pct = (p.percent * 100).toInt()
        val speedPart = if (p.speed.isNotBlank()) " ${p.speed}" else ""
        val etaPart = if (p.eta.isNotBlank()) " • ETA ${p.eta}" else ""
        print("\r[$bar] $pct%$speedPart$etaPart\u001b[K")
        System.out.flush()
    }

    fun appStatus(directory: File = DesktopPlatformPaths.applicationSupportDirectory()): CliAppStatus {
        return try {
            connectAuthenticated(directory, 300).use { CliAppStatus.Running }
        } catch (_: AppNotReachable) {
            CliAppStatus.NotRunning
        } catch (_: IOException) {
            CliAppStatus.Refused
        }
    }

    fun isDaemonRunning(directory: File = DesktopPlatformPaths.applicationSupportDirectory()): Boolean =
        appStatus(directory) == CliAppStatus.Running

    fun sendDashboardRequest(request: CliRequest, timeoutMs: Int = 4000, directory: File = DesktopPlatformPaths.applicationSupportDirectory()): CliIpcPacket? {
        return cancellableCatching("CliIpcClient sendDashboardRequest") {
            connectAuthenticated(directory, 800).use { s ->
                s.soTimeout = timeoutMs
                val writer = PrintWriter(s.output, true, Charsets.UTF_8)
                val reader = java.io.BufferedInputStream(s.input)

                writer.println(json.encodeToString(request))
                val line = reader.readBoundedLine() ?: return null
                json.decodeFromString<CliIpcPacket>(line)
            }
        }.getOrNull()
    }

    /** Nothing is listening on the app's CLI socket: no app is running for this user. */
    private class AppNotReachable(cause: Throwable) : IOException(cause)

    private const val REFUSED = "FileApex refused the CLI connection. Restart the app so the app and the CLI are the same version."
    private const val LOST = "The connection to FileApex was lost before the command finished."

    private fun connectAuthenticated(directory: File, timeout: Int): LocalConnection {
        val connection = try {
            LocalIpc.connect(LocalIpc.directoryFor(directory), CliIpcDaemon.SOCKET, timeout)
        } catch (e: LocalIpc.NotListening) {
            throw AppNotReachable(e)
        }
        var accepted = false
        try {
            connection.soTimeout = 1500
            DesktopInstanceWire.deadline(connection) {
                if (!DesktopInstanceWire.clientHello(connection, "cli")) throw IOException("App CLI authentication failed")
            }
            connection.soTimeout = 0
            accepted = true
            return connection
        } finally {
            if (!accepted) connection.close()
        }
    }
}
