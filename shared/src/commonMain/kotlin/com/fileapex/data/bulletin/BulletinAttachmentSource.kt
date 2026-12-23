package com.fileapex.data.bulletin

/** Where this device reads a post's file from when a peer asks for it. */
internal sealed interface BulletinAttachmentSource {
    data class LocalFile(val path: String) : BulletinAttachmentSource
    data class PhotosItem(val id: String) : BulletinAttachmentSource

    companion object {
        /** A Photos item serves only this device's own post: no other post may name an item of this library. */
        fun of(originDeviceId: String, meta: BulletinFileMetadata, selfId: String): BulletinAttachmentSource? {
            val photosId = meta.photosAssetId?.takeIf { it.isNotBlank() }
            if (photosId != null) return if (originDeviceId == selfId && selfId.isNotBlank()) PhotosItem(photosId) else null
            return meta.localPath?.takeIf { it.isNotBlank() }?.let(::LocalFile)
        }
    }
}
