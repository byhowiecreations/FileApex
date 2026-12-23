package com.fileapex.platform

import android.media.MediaScannerConnection
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.util.cancellableCatching
import java.io.File

internal actual fun scanLocalMediaFile(absolutePath: String) {
    val context = androidAppContextOrNull() ?: trashContext ?: return
    val target = File(absolutePath)
    if (!target.exists()) return
    val canonical = cancellableCatching("MediaScanNotifier canonical") { target.canonicalPath }.getOrNull() ?: return
    val privateRoots = listOfNotNull(
        cancellableCatching("MediaScanNotifier filesDir") { context.filesDir.canonicalPath }.getOrNull(),
        cancellableCatching("MediaScanNotifier cacheDir") { context.cacheDir.canonicalPath }.getOrNull(),
    )
    if (privateRoots.any { canonical == it || canonical.startsWith("$it${File.separator}") }) return
    val paths = if (target.isDirectory) {
        target.walkTopDown().filter { it.isFile }.take(200).map { it.absolutePath }.toList().toTypedArray()
    } else {
        arrayOf(target.absolutePath)
    }
    if (paths.isEmpty()) return
    cancellableCatching("MediaScanNotifier scanFile") {
        MediaScannerConnection.scanFile(context, paths, null, null)
    }
}
