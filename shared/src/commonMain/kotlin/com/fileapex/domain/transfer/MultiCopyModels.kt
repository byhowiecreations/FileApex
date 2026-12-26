package com.fileapex.domain.transfer

import com.fileapex.io.File
import com.fileapex.io.lastModified

/**
 * One selectable destination in the Multi Copy picker.
 * Local is optional, files go there only when the user selects This device.
 */
data class MultiCopyDeviceOption(
    val deviceId: String,
    val deviceName: String,
    val isLocal: Boolean,
    val host: String,
    val port: Int,
    val destinationRoot: String,
    val appVersion: String? = null
)

sealed interface MultiCopySource {
    val fileName: String
    val sizeBytes: Long
    val absolutePath: String
    val isDirectory: Boolean
    /**
     * Destination path relative to the peer receive root, preserving folder structure.
     * Flat files use [fileName]; folder drops use `FolderName/sub/file.ext`.
     */
    val relativeDestPath: String
    /** Why this folder's content could not be listed. The folder counts as failed, so a copy with files missing is never reported as complete. */
    val listingError: Throwable?

    data class Local(
        override val fileName: String,
        override val sizeBytes: Long,
        override val absolutePath: String,
        override val isDirectory: Boolean = false,
        override val relativeDestPath: String = fileName,
        override val listingError: Throwable? = null
    ) : MultiCopySource

    data class Remote(
        override val fileName: String,
        override val sizeBytes: Long,
        override val absolutePath: String,
        val host: String,
        val port: Int,
        override val isDirectory: Boolean = false,
        override val relativeDestPath: String = fileName,
        override val listingError: Throwable? = null,
        /** From the listing of the source device; 0 when unknown. A local file is asked when it is sent. */
        val modifiedEpochMs: Long = 0L
    ) : MultiCopySource
}

/** 0 when unknown. */
internal val MultiCopySource.modifiedOnSource: Long
    get() = when (this) {
        is MultiCopySource.Local -> File(absolutePath).lastModified()
        is MultiCopySource.Remote -> modifiedEpochMs
    }

sealed interface MultiCopyDestination {
    val deviceId: String
    val deviceName: String

    data class LocalDevice(
        override val deviceId: String,
        override val deviceName: String,
        val absolutePath: String
    ) : MultiCopyDestination

    data class RemoteDevice(
        override val deviceId: String,
        override val deviceName: String,
        val host: String,
        val port: Int,
        val absolutePath: String
    ) : MultiCopyDestination
}

data class MultiCopyResult(
    val fileName: String,
    val succeededDeviceIds: Set<String>,
    val failures: Map<String, String>,
    /** Subset of [failures] where no TCP connection could be opened to the stored endpoint. */
    val unreachableDeviceIds: Set<String> = emptySet(),
    /** Subset of [failures] where the receiving user cancelled. The send ends; it is not retried. */
    val cancelledByReceiverDeviceIds: Set<String> = emptySet()
)

internal fun MultiCopyResult.mergedWith(retry: MultiCopyResult): MultiCopyResult {
    val retriedIds = retry.succeededDeviceIds + retry.failures.keys
    return copy(
        succeededDeviceIds = succeededDeviceIds + retry.succeededDeviceIds,
        failures = failures.filterKeys { it !in retriedIds } + retry.failures,
        unreachableDeviceIds = unreachableDeviceIds.filterTo(HashSet()) { it !in retriedIds } + retry.unreachableDeviceIds,
        cancelledByReceiverDeviceIds = cancelledByReceiverDeviceIds.filterTo(HashSet()) { it !in retriedIds } + retry.cancelledByReceiverDeviceIds
    )
}
