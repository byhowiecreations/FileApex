package com.fileapex.platform

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Remembers which Skia renderers did not reach a first frame on this PC. The state is a plain file in the app data folder
 * because it is read before Skiko loads. A start writes `pending`; the first drawn frame clears it. A start that finds
 * `pending` left behind means the previous process died before it could draw, so that renderer is skipped from now on
 * (a proven renderer gets one retry first). Settings or a new app version forget every failure.
 */
class GraphicsFallback(private val dir: File, private val appVersion: String) {
    data class Start(val renderApi: String, val proven: Boolean, val exhausted: Boolean, val failed: List<String>)

    private data class State(
        val version: String = "",
        val pending: String? = null,
        val pendingPid: Long = 0,
        val proven: String? = null,
        val strikes: Int = 0,
        val failed: List<String> = emptyList(),
    )

    @Synchronized
    fun begin(mode: WindowsGraphicsMode, track: Boolean, pid: Long, forced: String? = null): Start {
        if (!forced.isNullOrBlank()) return Start(forced, proven = false, exhausted = true, failed = emptyList())
        var state = settle(read())
        val order = listOf(mode.renderApi) + CHAIN.filter { it != mode.renderApi }
        val usable = order.filter { it !in state.failed }
        val chosen = usable.firstOrNull() ?: order.last()
        val exhausted = usable.size <= 1
        if (track) state = state.copy(pending = chosen, pendingPid = pid)
        write(state)
        return Start(chosen, proven = state.proven == chosen, exhausted = exhausted, failed = state.failed)
    }

    @Synchronized
    fun markHealthy() {
        val state = read()
        val renderer = state.pending ?: return
        write(state.copy(pending = null, pendingPid = 0, proven = renderer, strikes = 0, failed = state.failed - renderer))
    }

    @Synchronized
    fun markCleanExit() {
        val state = read()
        if (state.pending != null) write(state.copy(pending = null, pendingPid = 0))
    }

    @Synchronized
    fun reset() {
        write(State(version = appVersion))
    }

    @Synchronized
    fun isPending(pid: Long): Boolean = read().let { it.pending != null && it.pendingPid == pid }

    /** Counts the death of [pid] when it never drew a frame; false when it had drawn or the mark belongs to another process. */
    @Synchronized
    fun settleDeadProcess(pid: Long): Boolean {
        val state = read()
        if (state.pending == null || state.pendingPid != pid) return false
        write(settle(state))
        return true
    }

    @Synchronized
    fun allFailed(): Boolean = read().failed.containsAll(CHAIN)

    private fun settle(state: State): State {
        val renderer = state.pending ?: return state
        val cleared = state.copy(pending = null, pendingPid = 0)
        if (renderer == state.proven && state.strikes + 1 < PROVEN_STRIKES) return cleared.copy(strikes = state.strikes + 1)
        return cleared.copy(
            failed = (state.failed + renderer).distinct(),
            proven = state.proven.takeIf { it != renderer },
            strikes = 0,
        )
    }

    private fun read(): State {
        val parsed = try {
            val file = File(dir, FILE_NAME)
            if (!file.isFile) return State(version = appVersion)
            file.readLines().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1).trim() } }.toMap()
        } catch (error: IOException) {
            return State(version = appVersion)
        }
        if (parsed["version"] != appVersion) return State(version = appVersion)
        fun known(name: String?): String? = name?.takeIf { it in CHAIN }
        return State(
            version = appVersion,
            pending = known(parsed["pending"]),
            pendingPid = parsed["pendingPid"]?.toLongOrNull() ?: 0,
            proven = known(parsed["proven"]),
            strikes = parsed["strikes"]?.toIntOrNull()?.coerceIn(0, PROVEN_STRIKES) ?: 0,
            failed = parsed["failed"].orEmpty().split(',').mapNotNull { known(it.trim()) }.distinct(),
        )
    }

    private fun write(state: State) {
        try {
            dir.mkdirs()
            val text = buildString {
                appendLine("version=${state.version}")
                state.pending?.let { appendLine("pending=$it"); appendLine("pendingPid=${state.pendingPid}") }
                state.proven?.let { appendLine("proven=$it") }
                appendLine("strikes=${state.strikes}")
                appendLine("failed=${state.failed.joinToString(",")}")
            }
            val temp = File(dir, "$FILE_NAME.tmp")
            temp.writeText(text)
            try {
                Files.move(temp.toPath(), File(dir, FILE_NAME).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (error: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), File(dir, FILE_NAME).toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: IOException) {
            System.err.println("GraphicsFallback: state not saved :: ${error::class.simpleName}")
        }
    }

    companion object {
        const val FILE_NAME = "graphics-fallback.txt"
        private const val PROVEN_STRIKES = 2
        private val CHAIN = listOf("OPENGL", "DIRECT3D", "SOFTWARE_FAST")

        val live: GraphicsFallback by lazy {
            GraphicsFallback(DesktopPlatformPaths.applicationSupportDirectory(), com.fileapex.update.FileApexAppVersion.NAME)
        }
    }
}
