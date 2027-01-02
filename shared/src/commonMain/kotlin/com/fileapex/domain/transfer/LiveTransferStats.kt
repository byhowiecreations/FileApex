package com.fileapex.domain.transfer

data class LiveTransferStats(
    val isActive: Boolean = false,
    val destinationDeviceId: String = "",
    val destinationDeviceName: String = "",
    val currentFileName: String = "",
    val sentBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float = 0f,
    val speedBytesPerSec: Long = 0L,
    val speedFormatted: String = "",
    val etaFormatted: String = "",
    /** True while a user-cancelable outbound batch is running. */
    val cancelable: Boolean = false,
    /** True when a cancel only pauses: a queue row owns the send and keeps it for a retry. A receive has no owner and is really cancelled. */
    val parksOnCancel: Boolean = false,
    /** True while the active transfer goes through the Google Drive relay (Cancel then asks what to do with Drive). */
    val driveRelay: Boolean = false,
    /** True while every active stream in the batch is an inbound receive. */
    val isReceiving: Boolean = false,
    /** True when the owner started one of the running transfers on this device: a send, or a download from a peer. */
    val startedHere: Boolean = false,
    /** True when the batch that ended last moved every byte it set out to. */
    val lastBatchCompleted: Boolean = false
)

internal fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return ""
    val kb = bytesPerSec / 1024.0
    return if (kb < 1024.0) {
        "${kb.toInt()} KB/s"
    } else {
        val mb = kb / 1024.0
        val rounded = (mb * 10).toInt() / 10.0
        "$rounded MB/s"
    }
}

internal fun formatEta(sentBytes: Long, totalBytes: Long, bytesPerSec: Long): String {
    if (bytesPerSec <= 0L || sentBytes >= totalBytes) return ""
    val remainingBytes = (totalBytes - sentBytes).coerceAtLeast(0L)
    val seconds = (remainingBytes / bytesPerSec).coerceAtLeast(1L)
    return if (seconds < 60L) {
        "${seconds}s left"
    } else {
        val m = seconds / 60L
        val s = seconds % 60L
        "${m}m ${s}s left"
    }
}
