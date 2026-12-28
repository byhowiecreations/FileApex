package com.fileapex.data.bulletin

import com.fileapex.data.device.DeviceDisplayNames
import com.fileapex.data.note.NoteRecord
import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching
import com.fileapex.wear.link.WearLink

object BulletinSenderPolicy {
    /** The watch a post came from, null for every other post. The device in the post is the phone that sent it on. */
    fun watchName(noteId: String, senderName: String): String? =
        senderName.trim().takeIf { it.isNotEmpty() && WearLink.isWatchPost(noteId) }

    suspend fun senderOf(note: NoteRecord): String =
        watchName(note.noteId, note.sourceDeviceName)
            ?: if (note.isMine) note.sourceDeviceName else displayName(note.sourceDeviceId, note.sourceDeviceName)

    suspend fun displayName(originDeviceId: String, legacySenderName: String = ""): String {
        val id = originDeviceId.trim()
        if (id.isEmpty()) {
            return DeviceDisplayNames.resolve(legacySenderName, null)
        }
        return cancellableCatching("BulletinSenderPolicy displayName") {
            FileApexServices.deviceRepository.displayNameFor(id, legacySenderName)
        }.getOrDefault(DeviceDisplayNames.resolve(legacySenderName, null))
    }
}
