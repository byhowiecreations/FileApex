package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.mkdirs
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/** The app's Documents folder: the part of the sandbox the Files app shows. */
internal fun documentsDirectory(): String {
    val path = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String
        ?: error("no Documents folder")
    File(path).mkdirs()
    return path
}

actual fun defaultStorageRoot(): String = documentsDirectory()

actual fun platformDeviceName(): String =
    if (AppleDeviceInfo.isSimulator) "iOS Simulator" else NSProcessInfo.processInfo.hostName.removeSuffix(".local").replace('-', ' ').ifBlank { "iPhone" }
