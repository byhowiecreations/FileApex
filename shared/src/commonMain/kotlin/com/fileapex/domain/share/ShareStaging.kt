package com.fileapex.domain.share

import com.fileapex.io.File
import com.fileapex.io.lastModified
import com.fileapex.io.listFiles
import com.fileapex.io.name
import com.fileapex.io.path

/** The folders the iPhone share sheet copies shared files into before sending. A sheet removes its own when it closes. */
object ShareStaging {
    const val FOLDER_PREFIX = "share-"
    private const val ABANDONED_AFTER_MS = 24 * 60 * 60 * 1000L

    /** Folders of sheets iOS ended before they could clean up. The age keeps clear of a sheet that is still sending. */
    fun abandoned(tempPath: String, nowMs: Long): List<String> =
        File(tempPath).listFiles().orEmpty()
            .filter { it.name.startsWith(FOLDER_PREFIX) && nowMs - it.lastModified() > ABANDONED_AFTER_MS }
            .map { it.path }
}
