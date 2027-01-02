package com.fileapex.domain.clipboard

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipboardImageCapturePolicyTest {

    @Test
    fun allowsLaunchWhenAllPreconditionsMetAndOutsideDebounce() {
        assertTrue(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = false,
                isApplyingRemote = false,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 0L
            )
        )
        assertTrue(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = false,
                isApplyingRemote = false,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 5_000L - ClipboardImageCapturePolicy.DEBOUNCE_MS
            )
        )
    }

    @Test
    fun blocksLaunchWhenDisabledOrPlayBuildOrApplyingRemoteOrFocused() {
        assertFalse(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = false,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = false,
                isApplyingRemote = false,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 0L
            )
        )
        assertFalse(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = false,
                isPlayStoreBuild = false,
                isApplyingRemote = false,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 0L
            )
        )
        assertFalse(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = true,
                isApplyingRemote = false,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 0L
            )
        )
        assertFalse(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = false,
                isApplyingRemote = true,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 0L
            )
        )
        assertFalse(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = false,
                isApplyingRemote = false,
                hasWindowFocus = true,
                nowMs = 5_000L,
                lastLaunchMs = 0L
            )
        )
    }

    @Test
    fun blocksLaunchInsideDebounceWindow() {
        assertFalse(
            ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
                sharingEnabled = true,
                accessibilityEnabled = true,
                imagesEnabled = true,
                isPlayStoreBuild = false,
                isApplyingRemote = false,
                hasWindowFocus = false,
                nowMs = 5_000L,
                lastLaunchMs = 5_000L - ClipboardImageCapturePolicy.DEBOUNCE_MS + 1L
            )
        )
    }
}
