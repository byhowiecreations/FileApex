@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/** The folder this app keeps its own data in: Application Support/FileApex inside the sandbox on iOS, the user's Library on macOS. */
fun appSupportDirectory(): String {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String
        ?: error("no Application Support folder")
    return "$base/FileApex"
}
