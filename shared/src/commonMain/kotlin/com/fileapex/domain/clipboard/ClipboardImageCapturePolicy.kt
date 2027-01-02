package com.fileapex.domain.clipboard

/**
 * Single owner of launch gating and timeout constants for the Android 10+ background clipboard
 * image capture proxy activity.
 */
object ClipboardImageCapturePolicy {
    const val DEBOUNCE_MS = 700L
    const val SAFETY_TIMEOUT_MS = 2_000L
    const val IMAGE_READ_SAFETY_TIMEOUT_MS = 8_000L

    fun shouldLaunchCaptureActivity(
        sharingEnabled: Boolean,
        accessibilityEnabled: Boolean,
        imagesEnabled: Boolean,
        isPlayStoreBuild: Boolean,
        isApplyingRemote: Boolean,
        hasWindowFocus: Boolean,
        nowMs: Long,
        lastLaunchMs: Long
    ): Boolean {
        if (!sharingEnabled || !accessibilityEnabled || !imagesEnabled) return false
        if (isPlayStoreBuild || isApplyingRemote || hasWindowFocus) return false
        if (lastLaunchMs > 0L && (nowMs - lastLaunchMs) < DEBOUNCE_MS) return false
        return true
    }
}
