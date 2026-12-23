package com.fileapex.ui.notes

import com.fileapex.domain.clipboard.ClipboardCopySignals
import com.fileapex.domain.clipboard.ClipboardImageStorage
import com.fileapex.io.File
import com.fileapex.io.isFile
import com.fileapex.io.path
import com.fileapex.io.readBytes
import com.fileapex.platform.PlatformClipboard
import com.fileapex.platform.defaultDownloadsDir
import com.fileapex.platform.platformDeviceName

/** Where a pasted picture is kept. The post points at this file for good, so it must not be a folder iOS empties. */
internal fun bulletinPasteFolder(): File = File(defaultDownloadsDir())

/** A copied picture is saved as a PNG so it attaches like any file; otherwise the copied text. */
internal fun pastePayloadOf(text: String?, imageBytes: ByteArray?, folder: File): BulletinPastePayload {
    val saved = imageBytes?.let { ClipboardImageStorage.saveToDirectory(it, "image/png", platformDeviceName(), folder.path) }
    if (saved != null) return BulletinPastePayload.Files(listOf(saved))
    val bounded = ClipboardCopySignals.boundedRaw(text)
    return if (!bounded.isNullOrBlank()) BulletinPastePayload.Text(bounded) else BulletinPastePayload.Empty
}

actual internal fun readBulletinPastePayload(): BulletinPastePayload = pastePayloadOf(
    text = PlatformClipboard.getSystemClipboardText(),
    imageBytes = PlatformClipboard.getSystemClipboardImageBytes(),
    folder = bulletinPasteFolder()
)

actual internal fun copyImageFileToClipboard(path: String): Boolean {
    val file = File(path)
    if (!file.isFile) return false
    PlatformClipboard.applyRemoteImage(file.readBytes(), "image/*", "")
    return true
}
