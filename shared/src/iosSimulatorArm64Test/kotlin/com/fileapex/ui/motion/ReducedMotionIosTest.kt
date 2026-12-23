package com.fileapex.ui.motion

import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import kotlin.test.Test
import kotlin.test.assertEquals

class ReducedMotionIosTest {
    @Test fun followsTheSystemReduceMotionSwitch() {
        assertEquals(UIAccessibilityIsReduceMotionEnabled(), systemReducedMotion())
    }
}
