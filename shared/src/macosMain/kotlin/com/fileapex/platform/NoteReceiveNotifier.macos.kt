package com.fileapex.platform

actual fun notifyNoteReceived(
    sourceDeviceName: String,
    content: String,
    noteId: String,
    critical: Boolean,
) {}

actual fun retractNoteNotification(noteId: String) {}

actual fun retractNoteNotifications(noteIds: List<String>, previewTexts: List<String>) {}

actual fun notifyDirectAlert(
    sourceDeviceName: String,
    content: String,
) {}
