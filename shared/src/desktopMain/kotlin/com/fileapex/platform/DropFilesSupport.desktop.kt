package com.fileapex.platform

actual fun dropFilesSettingsSupported(): Boolean = true

actual fun dropFilesDragOpenSupported(): Boolean = DesktopPlatformPaths.isMacOs()
