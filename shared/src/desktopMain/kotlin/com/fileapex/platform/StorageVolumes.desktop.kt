package com.fileapex.platform

import java.io.File

actual fun listStorageVolumes(): List<StorageVolume> {
    val candidates = DesktopVolumeScanner.scan()
    val details = DesktopDriveKinds.detailsOf(candidates)
    return candidates.mapNotNull { candidate ->
        val dir = File(candidate.path)
        if (!dir.isDirectory || !dir.canRead()) return@mapNotNull null
        StorageVolume(candidate.path, candidate.label, isHome = false, totalBytes = dir.totalSpace, freeBytes = dir.usableSpace, isRemovable = details[candidate.path]?.isRemovable ?: candidate.isRemovable, kind = details[candidate.path]?.kind ?: DriveKind.Unknown)
    }
}
