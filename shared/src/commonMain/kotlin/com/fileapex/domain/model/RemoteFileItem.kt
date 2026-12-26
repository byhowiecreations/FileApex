package com.fileapex.domain.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** What the Photos library knows about a picture or video without opening it; zero is unknown. */
@Serializable
data class MediaFacts(val widthPx: Int = 0, val heightPx: Int = 0, val durationMs: Long = 0L)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class RemoteFileItem(
    val name: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isDirectory: Boolean,
    val mimeType: String,
    /** Sent only where it is known: a listing carries thousands of items. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val media: MediaFacts? = null
) {
    /** Not on the wire; older peers still send `id`, which decoding ignores. */
    val id: String get() = absolutePath
}

/**
 * Cross-device transfer clipboard payload.
 * Identity is deviceId; host/port are last-known and refreshed when possible.
 */
data class ClipboardPayload(
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val sourceHost: String,
    val sourcePort: Int,
    val remoteAbsolutePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val isLocalSource: Boolean,
    val isDirectory: Boolean = false,
    val modifiedEpochMs: Long = 0L
)
