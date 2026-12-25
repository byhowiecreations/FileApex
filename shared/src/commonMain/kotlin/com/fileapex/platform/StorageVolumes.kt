package com.fileapex.platform

import kotlinx.serialization.Serializable

@Serializable
enum class DriveKind { Unknown, Hdd, Ssd, Nvme }

/** A place a device can browse from: its home folder or one mounted drive. */
@Serializable
data class StorageVolume(
    val path: String,
    val label: String,
    val isHome: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
    /** A stick, card or external disk, as opposed to a disk built into the device. */
    val isRemovable: Boolean = false,
    /** The disk technology when the system tells; shown as the drive's icon. */
    val kind: DriveKind = DriveKind.Unknown,
    /** An iPhone's Photos library: its albums are listed at the top of the device, and nothing in it is changed from FileApex. */
    val isPhotoLibrary: Boolean = false
)

/** Mounted drives of this device other than the home folder, read live on every call. */
expect fun listStorageVolumes(): List<StorageVolume>
