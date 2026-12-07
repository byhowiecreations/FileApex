package com.fileapex.platform

actual fun dockIconSupported(): Boolean = DesktopPlatformPaths.isMacOs()
