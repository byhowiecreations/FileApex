package com.fileapex.network

import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.io.File
import com.fileapex.io.isFile
import com.fileapex.io.lastModified
import com.fileapex.io.listFiles
import com.fileapex.io.name
import com.fileapex.io.path

/**
 * Removes the parts of transfers that never came back. A queued send expires after a day, so a part nobody wrote to for
 * that long has no sender left; anything younger may still be resumed.
 */
class AbandonedParts {
    private val sweptAt = ConcurrentHashMap<String, Long>()

    fun sweep(directory: String, nowMs: Long) {
        val last = sweptAt[directory]
        if (last != null && nowMs - last < SWEEP_EVERY_MS) return
        sweptAt[directory] = nowMs
        File(directory).listFiles().orEmpty()
            .filter { SocketFileStreamer.isTransferScratchFile(it.name) && it.isFile && nowMs - it.lastModified() > ABANDONED_AFTER_MS }
            .forEach { SocketFileStreamer.deleteQuietly(it.path) }
    }

    private companion object {
        const val ABANDONED_AFTER_MS = 24 * 60 * 60 * 1000L
        const val SWEEP_EVERY_MS = 60 * 60 * 1000L
    }
}
