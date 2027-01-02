package com.fileapex.platform

actual fun isDesktopHost(): Boolean = false

actual fun isMacHost(): Boolean = false

actual fun isWindowsHost(): Boolean = false

actual fun hostFileSizeBase(): Int = 1000
