@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIPasteboard
import platform.posix.memcpy

actual object PlatformClipboard {
    actual fun getSystemClipboardText(): String? = UIPasteboard.generalPasteboard.string

    actual fun getSystemClipboardImageBytes(): ByteArray? {
        val data = UIPasteboard.generalPasteboard.image?.let { UIImagePNGRepresentation(it) } ?: return null
        return ByteArray(data.length.toInt()).also { bytes ->
            if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    }

    /** iOS keeps no change time for the pasteboard. */
    actual fun getSystemClipboardTimestamp(): Long? = null

    actual fun isSystemClipboardSensitive(): Boolean = false

    actual fun setSystemClipboardText(text: String) = runOnMain { UIPasteboard.generalPasteboard.string = text }

    actual fun applyRemoteText(text: String, sourceDeviceName: String) = setSystemClipboardText(text)

    actual fun applyRemoteImage(bytes: ByteArray, mimeType: String, sourceDeviceName: String) {
        if (bytes.isEmpty()) return
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        val image = UIImage.imageWithData(data) ?: return
        runOnMain { UIPasteboard.generalPasteboard.image = image }
    }

    actual fun openUrlInDefaultBrowser(url: String) {
        if (!isOpenableWebUrl(url)) return
        val target = NSURL.URLWithString(url) ?: return
        runOnMain { UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any>(), completionHandler = null) }
    }

    actual fun sharePlainText(text: String, title: String) {
        runOnMain { presentShareSheet(listOf(text)) }
    }
}
