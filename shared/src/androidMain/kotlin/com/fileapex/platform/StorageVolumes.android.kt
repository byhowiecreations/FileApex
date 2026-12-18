package com.fileapex.platform

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File

internal object AndroidVolumeMapper {
    data class Raw(val path: String?, val label: String, val isPrimary: Boolean, val state: String, val isRemovable: Boolean = true)

    private val browsableStates = setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)

    fun map(raw: List<Raw>, stat: (String) -> Pair<Long, Long>): List<StorageVolume> = raw.mapNotNull { volume ->
        val path = volume.path
        if (volume.isPrimary || path == null || volume.state !in browsableStates) return@mapNotNull null
        val (total, free) = try {
            stat(path)
        } catch (_: IllegalArgumentException) {
            return@mapNotNull null
        }
        StorageVolume(
            path = path,
            label = volume.label.trim().ifEmpty { File(path).name },
            isHome = false,
            totalBytes = total,
            freeBytes = free,
            isRemovable = volume.isRemovable
        )
    }
}

private lateinit var volumeContext: Context

fun initAndroidStorageVolumes(context: Context) {
    volumeContext = context.applicationContext
}

actual fun listStorageVolumes(): List<StorageVolume> {
    if (!::volumeContext.isInitialized) return emptyList()
    val manager = volumeContext.getSystemService(StorageManager::class.java) ?: return emptyList()
    val raw = volumeContext.getExternalFilesDirs(null).filterNotNull().mapNotNull { appDir ->
        val root = appDir.absolutePath.substringBefore("/Android/data", missingDelimiterValue = "")
        if (root.isEmpty()) return@mapNotNull null
        val volume = manager.getStorageVolume(appDir) ?: return@mapNotNull null
        AndroidVolumeMapper.Raw(root, volume.getDescription(volumeContext), volume.isPrimary, volume.state, volume.isRemovable)
    }
    return AndroidVolumeMapper.map(raw) { path ->
        val stats = StatFs(path)
        stats.totalBytes to stats.availableBytes
    }
}
