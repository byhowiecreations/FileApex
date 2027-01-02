@file:OptIn(ExperimentalNativeApi::class)

package com.fileapex.platform

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.OsFamily
import kotlin.native.Platform

actual fun isDesktopHost(): Boolean = Platform.osFamily == OsFamily.MACOSX

actual fun isMacHost(): Boolean = Platform.osFamily == OsFamily.MACOSX

actual fun isWindowsHost(): Boolean = false

/** Apple platforms show file sizes in powers of 1000. */
actual fun hostFileSizeBase(): Int = 1000
