package com.fileapex.domain.notifications

import java.io.File

internal actual fun notificationDebugLogFile(): File? {
    if (System.getProperty("org.gradle.test.worker") != null) return null
    if (!System.getProperty("os.name").orEmpty().startsWith("Mac")) return null
    return File(System.getProperty("user.home"), "Library/Logs/FileApex-notifications.log")
}
