package com.fileapex.platform

import com.fileapex.data.settings.androidAppContextOrNull

actual fun driveRelayOutboxDirectory(): String {
    val context = androidAppContextOrNull() ?: error("Android context not ready")
    return java.io.File(context.filesDir, "relay-outbox").absolutePath
}
