package com.fileapex.platform

actual object DriveRelayNotifier {
    actual fun onDriveEnabledAndGranted() {}

    actual fun notifyPosted(fileNames: List<String>, targetNames: List<String>) {}

    actual fun notifyFailed(fileName: String, queued: Boolean) {}

    actual fun notifyReceiveBlocked(fileName: String, reason: String) {}

    actual fun notifyRetrieved(fileNames: List<String>) {}

    actual fun retractRetrieved(fileName: String) {}
}
