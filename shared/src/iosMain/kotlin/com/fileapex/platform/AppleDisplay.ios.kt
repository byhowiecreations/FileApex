@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.domain.diagnostics.DisplayDiagnostics
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIScreen
import kotlin.math.roundToInt

internal fun resolutionLabel(widthPx: Double, heightPx: Double): String = "${widthPx.roundToInt()}x${heightPx.roundToInt()}"

internal fun brightnessPercentOf(brightness: Double): Int = (brightness * 100.0).roundToInt().coerceIn(0, 100)

internal actual fun platformDisplayDiagnostics(): DisplayDiagnostics {
    val screen = UIScreen.mainScreen
    return DisplayDiagnostics(
        resolution = screen.nativeBounds.useContents { resolutionLabel(size.width, size.height) },
        refreshRateHz = screen.maximumFramesPerSecond.toFloat(),
        brightnessPercent = brightnessPercentOf(screen.brightness)
    )
}
