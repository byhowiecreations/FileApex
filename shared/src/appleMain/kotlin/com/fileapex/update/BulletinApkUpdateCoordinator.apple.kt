package com.fileapex.update

import com.fileapex.data.note.NoteRecord

actual object BulletinApkUpdateCoordinator {
    actual fun handleIncomingApkUpdate(note: NoteRecord) {}

    actual fun triggerDirectApkInstall(
        localPath: String,
        version: String,
        fileName: String,
        transactionId: String,
        transactionTimestampEpochMs: Long,
        senderDeviceId: String) {}

    actual fun isUpdateInFlight(noteId: String): Boolean = false
}
