package com.fileapex.ui.motion

import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

actual fun systemReducedMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()
