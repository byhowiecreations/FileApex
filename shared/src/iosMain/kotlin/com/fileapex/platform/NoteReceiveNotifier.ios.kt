package com.fileapex.platform

import com.fileapex.data.device.DeviceDisplayNames
import com.fileapex.data.note.NoteNotifyPolicy
import com.fileapex.di.FileApexServices

actual fun notifyNoteReceived(
    sourceDeviceName: String,
    content: String,
    noteId: String,
    critical: Boolean,
) {
    if (noteId.isBlank()) return
    if (!FileApexServices.settings.notifications.notesEnabled.value) {
        println("NoteReceiveNotifier: skipped - note notifications disabled in Settings")
        return
    }
    val message = notificationContentOrNull(NoteNotifyPolicy.notificationTitle(sourceDeviceName), content, noteId) ?: return
    IosNotifications.post(noteNotificationIdentifier(noteId), message)
}

actual fun retractNoteNotification(noteId: String) = retractNoteNotifications(listOf(noteId), emptyList())

actual fun retractNoteNotifications(noteIds: List<String>, previewTexts: List<String>) =
    IosNotifications.retract(noteIds.filter { it.isNotBlank() }.map(::noteNotificationIdentifier))

actual fun notifyDirectAlert(sourceDeviceName: String, content: String) {
    val message = notificationContentOrNull(DeviceDisplayNames.resolve(sourceDeviceName, null), content, null) ?: return
    IosNotifications.post(alertNotificationIdentifier(sourceDeviceName, content), message)
}
