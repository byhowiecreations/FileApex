package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap

actual fun appCacheToolsSupported(): Boolean = false

actual fun queryAppCaches(): AppCacheState = AppCacheState(supported = false)

actual fun loadAppCacheIcon(packageName: String): ImageBitmap? = null

actual fun openUsageAccessSettings() = Unit

actual fun openAppStorageSettings(packageName: String) = Unit

actual fun launchSystemClearAppCache(): Boolean = false

actual fun clearAppCachesDirectly(targets: List<String>): DirectClearOutcome =
    DirectClearOutcome(0, 0L, 0)

actual fun clearAppCachesViaShizuku(packageNames: List<String>): Int = 0

actual fun startAccessibilityCacheClear(entries: List<AppCacheEntry>): Boolean = false

actual fun stopAccessibilityCacheClear() = Unit

actual fun openShizukuForAppCache() = Unit

actual fun openAccessibilityForAppCache() = Unit
