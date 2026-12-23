package com.fileapex.platform

import com.fileapex.di.FileApexServices
import java.io.File

actual fun downloadsFolderDisplayLabel(): String =
    ReceiveFolder.displayLabel(defaultDownloadsDir(), System.getProperty("user.home").orEmpty(), DesktopPlatformPaths.isWindows())

actual fun defaultDownloadsDir(): String {
    val home = System.getProperty("user.home") ?: "."
    val systemDownloads = DesktopPlatformPaths.xdgUserDirectory("DOWNLOAD")?.takeIf { DesktopPlatformPaths.isLinux() && it.isDirectory }
        ?: File(home, "Downloads")
    val sharing = FileApexServices.settings.sharing
    return ReceiveFolder.resolve(sharing.receiveFolder.value, systemDownloads, sharing.receiveInSubfolder.value).absolutePath
}

actual fun defaultMediaReceiveDir(): String? = null
