package com.fileapex.platform

actual fun notifyNoteReceived(
    sourceDeviceName: String,
    content: String,
    noteId: String,
    critical: Boolean,
) {
    DesktopNotifications.arrivals?.noteReceived(sourceDeviceName, content, noteId)
}

actual fun retractNoteNotification(noteId: String) = retractNoteNotifications(listOf(noteId), emptyList())

actual fun retractNoteNotifications(noteIds: List<String>, previewTexts: List<String>) {
    DesktopNotifications.arrivals?.notesRemoved(noteIds)
}

actual fun notifyDirectAlert(
    sourceDeviceName: String,
    content: String,
) {
    DesktopNotifications.arrivals?.directAlert(sourceDeviceName, content)
}
