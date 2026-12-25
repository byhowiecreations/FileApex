package com.fileapex.platform

import com.fileapex.ui.arrival.ArrivalOverlay

actual fun notifyFilesReceived(fileNames: List<String>, localPaths: List<String>) {
    ArrivalOverlay.show(fileNames, localPaths)
    DesktopNotifications.arrivals?.filesReceived(fileNames, localPaths)
}
