package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Which way a file reaches the system trash on this machine. */
internal enum class TrashRoute {
    Java, Gio, None;

    companion object {
        fun choose(javaSupportsTrash: Boolean, linux: Boolean): TrashRoute = when {
            javaSupportsTrash -> Java
            linux -> Gio
            else -> None
        }
    }
}

/** Java cannot trash on Linux; `gio trash` is what the desktop file managers use, including each drive's own `.Trash-<uid>`. */
internal object LinuxGioTrash {
    const val TOOL_MISSING = -1
    private const val TIMEOUT_SECONDS = 30L

    fun trash(file: File, run: (List<String>) -> Int = ::runCommand): Boolean =
        run(listOf("gio", "trash", "--", file.absolutePath)) == 0

    private fun runCommand(command: List<String>): Int {
        val process = try {
            ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (_: IOException) {
            return TOOL_MISSING
        }
        return cancellableCatching("LinuxGioTrash wait") {
            if (process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) process.exitValue() else {
                process.destroyForcibly()
                TOOL_MISSING
            }
        }.getOrElse { TOOL_MISSING }
    }
}
