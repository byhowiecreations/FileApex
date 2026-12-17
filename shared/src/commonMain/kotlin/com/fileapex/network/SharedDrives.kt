package com.fileapex.network

import com.fileapex.di.FileApexServices
import com.fileapex.platform.StorageVolume
import com.fileapex.platform.listStorageVolumes
import com.fileapex.util.PathUtils

/** What this device offers to paired devices beyond its home folder: its mounted drives, unless the owner switched that off. */
internal object SharedDrives {
    fun current(): List<StorageVolume> =
        if (FileApexServices.settings.sharing.shareOtherDrives.value) listStorageVolumes() else emptyList()

    /** On the drive itself or below it, with `..` and links resolved on disk. */
    fun holds(volumes: List<StorageVolume>, absolutePath: String): Boolean =
        volumes.any { PathUtils.normalize(absolutePath) == PathUtils.normalize(it.path) || PathUtils.isConfinedOnDisk(absolutePath, it.path) }

    /** Below one of [bases] and never a base itself or "/". */
    fun deletable(bases: List<String>, absolutePath: String): Boolean {
        val normalized = PathUtils.normalize(absolutePath)
        if (normalized == "/") return false
        val canonical = java.io.File(absolutePath).canonicalPath
        return bases.any { base ->
            normalized != PathUtils.normalize(base) &&
                PathUtils.isConfinedOnDisk(absolutePath, base) &&
                canonical != java.io.File(base).canonicalPath
        }
    }
}
