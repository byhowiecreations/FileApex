package com.fileapex.platform

import com.fileapex.di.FileApexServices

actual object DriveRelayNotifier {
    actual fun onDriveEnabledAndGranted() {
        FileApexServices.settings.notifications.setDriveRelayEnabled(true)
    }

    actual fun notifyPosted(fileNames: List<String>, targetNames: List<String>) {
        if (!FileApexServices.settings.notifications.driveRelayEnabled.value) return
        if (fileNames.isEmpty()) return
        println("DriveRelayNotifier: posted ${fileNames.joinToString()} → ${targetNames.joinToString()}")
    }

    actual fun notifyFailed(fileName: String, queued: Boolean) {
        if (!FileApexServices.settings.notifications.driveRelayEnabled.value) return
        println("DriveRelayNotifier: failed $fileName queued=$queued")
    }

    actual fun notifyReceiveBlocked(fileName: String, reason: String) {
        if (!FileApexServices.settings.notifications.driveRelayEnabled.value) return
        println("DriveRelayNotifier: receive blocked $fileName: $reason")
    }

    actual fun notifyRetrieved(fileNames: List<String>) {
        if (!FileApexServices.settings.notifications.driveRelayEnabled.value) return
        if (fileNames.isEmpty()) return
        println("DriveRelayNotifier: retrieved ${fileNames.joinToString()}")
    }

    actual fun retractRetrieved(fileName: String) {
    }
}
