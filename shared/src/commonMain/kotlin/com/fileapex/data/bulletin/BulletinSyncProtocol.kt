package com.fileapex.data.bulletin

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BulletinFileMetadata(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val originNode: String,
    val localPath: String? = null,
    val driveFileId: String? = null,
    val previewBase64: String? = null,
    /** The iPhone Photos item an own post streams from; kept only on the device that posted it and never sent. Left out when unset, so other posts encode as before. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val photosAssetId: String? = null,
    /** Files posted together (see [BulletinFileSets]). Left out for a single file, so it encodes as before. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val setId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val setIndex: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val setCount: Int? = null
)

@Serializable
data class BulletinSyncItem(
    val payloadType: Int,
    val payloadId: String,
    val body: String,
    /** The author, its signing key and its signature over the item; empty from builds that do not sign. */
    val signer: String = "",
    val signerKey: String = "",
    val signature: String = ""
)

@Serializable
data class BulletinSyncBatch(
    val packetId: String,
    val originDeviceId: String,
    val items: List<BulletinSyncItem>
)

@Serializable
data class BulletinSyncAck(
    val packetId: String,
    val originDeviceId: String,
    val acceptedPayloadIds: List<String>
)

@Serializable
data class BulletinMessagePayload(
    val id: String,
    val originDeviceId: String,
    val senderName: String,
    val content: String,
    val contentType: Int,
    val timestamp: Long,
    val isPinned: Boolean = false
) {
    fun toEntity(storedContent: String) = MessageEntity(
        id = id,
        originDeviceId = originDeviceId,
        senderName = senderName,
        content = storedContent,
        contentType = contentType,
        timestamp = timestamp,
        isDeleted = false,
        isPinned = isPinned
    )
}

@Serializable
data class BulletinFlagPayload(
    val messageId: String,
    val kind: String,
    val enabled: Boolean,
    val stamp: Long,
    val setBy: String
)

@Serializable
data class BulletinChecklistItemPayload(
    val itemId: String,
    val messageId: String,
    val text: String,
    val done: Boolean,
    val deleted: Boolean,
    val position: Long,
    val stamp: Long,
    val setBy: String
)

@Serializable
data class BulletinTombstonePayload(
    val id: String,
    val deletedAt: Long,
    val originDeviceId: String,
    val remotePurge: Boolean = false
)

@Serializable
data class BulletinRetractByKindPayload(
    val originDeviceId: String,
    val contentType: Int,
    val deletedAt: Long
)

/** One page of changes a returning device pulls from an online peer. [cursor] is on the answering peer's clock. */
@Serializable
data class BulletinDeltaResponse(
    val batch: BulletinSyncBatch,
    val cursor: Long,
    val more: Boolean = false,
    /** True when the answer is everything the peer has (no cursor, a stale one, or one from after a reset). */
    val snapshot: Boolean = false
)
