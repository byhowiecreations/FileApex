package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * An AppImage mounts itself under /tmp/.mount_FileApXXXX through a helper process and normally unmounts when the app exits.
 * When the helper is killed first (a stop by systemd, a logout, a kill) the mount stays behind with no process serving it.
 * [sweepStale] removes such mounts at the next start; [detachOwn] lets a service go of its own mount as its last step.
 */
internal class AppImageMounts(
    private val mountInfo: () -> String = { File("/proc/self/mountinfo").readText() },
    private val isDisconnected: (String) -> Boolean = ::helperIsGone,
    private val unmount: (String) -> Boolean = ::lazyUnmount,
    private val removeDir: (String) -> Unit = { File(it).delete() },
    private val env: (String) -> String? = System::getenv
) {
    /** Unmounts every FileApex AppImage mount whose helper is gone; the number of mounts removed. */
    fun sweepStale(): Int = mountPoints(mountInfo()).filter { isDisconnected(it) }.count { release(it) }

    /** Unmounts the mount this process runs from, if APPDIR names one; the files already open stay readable until the process ends. */
    fun detachOwn(): Boolean {
        val dir = env("APPDIR")?.takeIf { it.isNotEmpty() } ?: return false
        return dir in mountPoints(mountInfo()) && release(dir)
    }

    private fun release(dir: String): Boolean {
        if (!unmount(dir)) return false
        removeDir(dir)
        return true
    }

    companion object {
        private val MOUNT_DIR = Regex("""/tmp/\.mount_FileAp[A-Za-z0-9]+""")

        val live: AppImageMounts by lazy { AppImageMounts() }

        /** Mount points of FileApex AppImages in /proc/self/mountinfo text; anything with an escaped or odd name is ignored. */
        fun mountPoints(mountInfo: String): List<String> = mountInfo.lineSequence().mapNotNull { line ->
            val (before, after) = line.split(" - ", limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            val point = before.split(' ').getOrNull(4) ?: return@mapNotNull null
            point.takeIf { after.startsWith("fuse") && MOUNT_DIR.matches(it) }
        }.toList()

        /** Only an AppImage run needs it, so a normal install pays nothing. */
        fun sweepAtStart() {
            if (System.getenv("APPIMAGE").isNullOrBlank() || !DesktopPlatformPaths.isLinux()) return
            Thread({
                cancellableCatching("AppImageMounts: sweep") { live.sweepStale() }
                    .onSuccess { if (it > 0) println("AppImageMounts: removed $it dead mounts of earlier runs") }
                    .onFailure { println("AppImageMounts: sweep failed - ${it::class.simpleName}") }
            }, "FileApex-AppImageSweep").apply { isDaemon = true }.start()
        }

        fun detachOwnAtExit() {
            if (System.getenv("APPIMAGE").isNullOrBlank() || !DesktopPlatformPaths.isLinux()) return
            cancellableCatching("AppImageMounts: detach") { live.detachOwn() }
        }

        /** A mount whose helper process died still answers stat from its cache; listing it fails with "Transport endpoint is not connected". */
        private fun helperIsGone(dir: String): Boolean = try {
            Files.newDirectoryStream(File(dir).toPath()).use { it.iterator().hasNext() }
            false
        } catch (e: FileSystemException) {
            e.message?.contains("Transport endpoint is not connected") == true
        }

        private fun lazyUnmount(dir: String): Boolean = listOf("fusermount3", "fusermount").any { tool ->
            cancellableCatching("AppImageMounts lazy unmount with $tool") {
                val process = ProcessBuilder(tool, "-u", "-z", dir).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                process.waitFor(UNMOUNT_WAIT_S, TimeUnit.SECONDS) && process.exitValue() == 0
            }.getOrDefault(false)
        }

        private const val UNMOUNT_WAIT_S = 3L
    }
}
