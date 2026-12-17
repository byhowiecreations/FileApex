package com.fileapex.platform

import kotlinx.serialization.Serializable

/** A place a device can browse from: its home folder or one mounted drive. */
@Serializable
data class StorageVolume(
    val path: String,
    val label: String,
    val isHome: Boolean,
    val totalBytes: Long,
    val freeBytes: Long
)

/** Mounted drives of this device other than the home folder, read live on every call. */
expect fun listStorageVolumes(): List<StorageVolume>
