package com.fileapex.platform

import java.io.File

actual fun listStorageVolumes(): List<StorageVolume> =
    DesktopVolumeScanner.scan().mapNotNull { candidate ->
        val dir = File(candidate.path)
        if (!dir.isDirectory || !dir.canRead()) return@mapNotNull null
        StorageVolume(candidate.path, candidate.label, isHome = false, totalBytes = dir.totalSpace, freeBytes = dir.usableSpace)
    }
