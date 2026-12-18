package com.fileapex.platform

actual fun driveRelayOutboxDirectory(): String =
    java.io.File(DesktopPlatformPaths.applicationSupportDirectory(), "relay-outbox").absolutePath
