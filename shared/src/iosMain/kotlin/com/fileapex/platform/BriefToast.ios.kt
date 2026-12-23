@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UILabel
import platform.UIKit.UIView
import platform.UIKit.UIViewAnimationOptionCurveEaseInOut
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

private const val SHOW_NANOS = 2_500_000_000L
private const val FADE_SECONDS = 0.3

actual object BriefToast {
    actual fun show(message: String) {
        runOnMain {
            val window = keyWindow() ?: return@runOnMain
            val label = UILabel().apply {
                text = message
                textColor = UIColor.whiteColor
                backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.85)
                font = UIFont.systemFontOfSize(15.0)
                textAlignment = NSTextAlignmentCenter
                numberOfLines = 0
                layer.cornerRadius = 14.0
                clipsToBounds = true
            }
            val (width, height) = window.bounds.useContents { size.width to size.height }
            val maxWidth = width - 48.0
            val fitted = label.sizeThatFits(platform.CoreGraphics.CGSizeMake(maxWidth - 32.0, 400.0)).useContents { width to height }
            val boxWidth = minOf(maxWidth, fitted.first + 32.0)
            val boxHeight = fitted.second + 20.0
            label.setFrame(CGRectMake((width - boxWidth) / 2, height - boxHeight - 120.0, boxWidth, boxHeight))
            label.alpha = 0.0
            window.addSubview(label)
            UIView.animateWithDuration(FADE_SECONDS) { label.alpha = 1.0 }
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, SHOW_NANOS), dispatch_get_main_queue()) {
                UIView.animateWithDuration(FADE_SECONDS, animations = { label.alpha = 0.0 }, completion = { label.removeFromSuperview() })
            }
        }
    }
}
