@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentInteractionController
import platform.UIKit.UIDocumentInteractionControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.UIKit.UIApplication
import platform.darwin.NSObject

private class PreviewDelegate : NSObject(), UIDocumentInteractionControllerDelegateProtocol {
    override fun documentInteractionControllerViewControllerForPreview(controller: UIDocumentInteractionController): UIViewController =
        topViewController() ?: error("no window to preview in")
}

private var live: UIDocumentInteractionController? = null
private var delegate: PreviewDelegate? = null

private val exportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** A picture in the Photos drive is exported first; [then] runs once the file is on disk. */
private fun whenReadable(paths: List<String>, then: () -> Unit) {
    if (paths.none { PhotosLibrary.owns(it) }) return then()
    exportScope.launch {
        val ready = paths.all { path -> try { PhotosLibrary.materialize(path); true } catch (e: CancellationException) { throw e } catch (e: IllegalStateException) { println("OpenLocalFile: ${e.message}"); false } }
        if (ready) then()
    }
}

actual fun openLocalFile(absolutePath: String, displayName: String) = whenReadable(listOf(absolutePath)) { openReadable(absolutePath) }

private fun openReadable(absolutePath: String) {
    val url = existingFileUrls(listOf(absolutePath)).firstOrNull() ?: return
    runOnMain {
        if (topViewController() == null) return@runOnMain
        val controller = UIDocumentInteractionController.interactionControllerWithURL(url)
        delegate = PreviewDelegate().also { controller.delegate = it }
        live = controller
        if (!controller.presentPreviewAnimated(true)) {
            val top = topViewController() ?: return@runOnMain
            controller.presentOptionsMenuFromRect(top.view.bounds, inView = top.view, animated = true)
        }
    }
}

actual fun installLocalPackage(absolutePath: String) {}

actual fun openLocalFileWith(absolutePath: String) = whenReadable(listOf(absolutePath)) { openReadableWith(absolutePath) }

private fun openReadableWith(absolutePath: String) {
    val url = existingFileUrls(listOf(absolutePath)).firstOrNull() ?: return
    runOnMain {
        val top = topViewController() ?: return@runOnMain
        val controller = UIDocumentInteractionController.interactionControllerWithURL(url)
        live = controller
        controller.presentOpenInMenuFromRect(top.view.bounds, inView = top.view, animated = true)
    }
}

actual fun shareLocalFiles(absolutePaths: List<String>) = whenReadable(absolutePaths) {
    val urls = existingFileUrls(absolutePaths)
    runOnMain { presentShareSheet(urls) }
}

/** The Files app opens at the folder holding the item; a path outside the app's own container cannot be shown there. */
actual fun showInSystemFileManager(absolutePath: String) {
    val folder = NSURL.fileURLWithPath(absolutePath).URLByDeletingLastPathComponent?.path ?: return
    val files = NSURL.URLWithString("shareddocuments://" + folder) ?: return
    runOnMain { UIApplication.sharedApplication.openURL(files, options = emptyMap<Any?, Any>(), completionHandler = null) }
}

actual fun systemFileManagerLabelKey(): String = "show_in_folder"
