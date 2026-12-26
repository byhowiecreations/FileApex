package com.fileapex.domain.share

/**
 * Files ready for the Android system Share → device picker flow.
 * Paths are already staged on disk for [com.fileapex.domain.transfer.TransferManager].
 */
data class IncomingSharePayload(
    val sessionId: String,
    val files: List<IncomingShareFile>,
    /** Without files: the shared text or link itself. With files: the caption the other app sent along. */
    val text: String = ""
)

data class IncomingShareFile(
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long
)

val IncomingSharePayload.isText: Boolean
    get() = files.isEmpty() && text.isNotBlank()

val IncomingSharePayload.isReady: Boolean
    get() = isText || hasResolvedPaths

/** Path resolution is complete; send-time validation still checks that each source exists and is readable. */
val IncomingSharePayload.hasResolvedPaths: Boolean
    get() = files.isNotEmpty() && files.all { it.absolutePath.isNotBlank() && it.sizeBytes >= 0L }
