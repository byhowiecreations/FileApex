@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

internal fun runOnMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { block() }

/** The key window of the foreground scene; a unit test replaces it because a test process has no UIApplication. */
internal var keyWindow: () -> UIWindow? = {
    (UIApplication.sharedApplication.connectedScenes.firstOrNull { it is UIWindowScene } as? UIWindowScene)?.keyWindow
}

internal fun topViewController(): UIViewController? {
    var top = keyWindow()?.rootViewController ?: return null
    while (true) top = top.presentedViewController ?: return top
}

internal fun existingFileUrls(paths: List<String>): List<NSURL> =
    paths.filter { NSFileManager.defaultManager.fileExistsAtPath(it) }.map { NSURL.fileURLWithPath(it) }

internal fun isOpenableWebUrl(url: String): Boolean {
    val scheme = NSURL.URLWithString(url)?.scheme?.lowercase() ?: return false
    return scheme == "https" || scheme == "http"
}

/** FileApex's own page in Settings, which holds its Local Network switch. */
internal fun openAppSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    runOnMain { UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null) }
}

/** Presents the system share sheet for [items]; false when there is nothing to share or no window to show it in. */
internal fun presentShareSheet(items: List<Any>): Boolean {
    if (items.isEmpty()) return false
    val top = topViewController() ?: return false
    val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
    sheet.popoverPresentationController?.let {
        it.sourceView = top.view
        it.sourceRect = top.view.bounds
    }
    top.presentViewController(sheet, animated = true, completion = null)
    return true
}
