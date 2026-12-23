package com.fileapex.platform

/** User-facing short label for where received files land on this platform. */
expect fun downloadsFolderDisplayLabel(): String

/** Public Downloads/FileApex directory for saving remote files onto this device. */
expect fun defaultDownloadsDir(): String

/** DCIM/FileApex on Android, created on the call; null elsewhere. Ask [DownloadsPaths.mediaInbox], which honors the switch. */
expect fun defaultMediaReceiveDir(): String?

/**
 * Inbound file landing folders.
 *
 * Android public folder: `Download/FileApex` (or `DCIM/FileApex` for media when enabled)
 * macOS/desktop: `~/Downloads/FileApex`
 * Senders do not compute this path for another device: they send `@inbox/<name>` (see InboxTarget) and the
 * receiver expands it to its own folder.
 */
object DownloadsPaths {
    const val FOLDER_NAME = "FileApex"

    fun displayLabel(): String = downloadsFolderDisplayLabel()

    /** Where a download landed, for the user; a sandboxed device's container path means nothing to them. */
    fun displayPath(path: String, sandboxLabel: String? = PlatformFeatures.sandboxRootLabel(com.fileapex.cloud.currentPlatformLabel())): String =
        if (sandboxLabel == null) path else "$sandboxLabel/${path.substringAfterLast('/')}"

    /** The folder for received photos and videos while the owner has that switched on; null otherwise, and then none is created. */
    fun mediaInbox(): String? =
        if (com.fileapex.di.FileApexServices.settings.sharing.saveMediaToDcim.value) defaultMediaReceiveDir() else null

    /** Where a received file goes when nobody named a folder: [defaultDir], or [mediaInbox] for a photo or video. */
    fun landingFolder(fileName: String, defaultDir: String): String {
        val media = mediaInbox()
        return route(fileName, defaultDir, media, enabled = media != null)
    }

    fun route(fileName: String, defaultDir: String, mediaDir: String?, enabled: Boolean): String {
        if (!enabled || mediaDir.isNullOrBlank()) return defaultDir
        val kind = mediaKindOfName(fileName)
        return if (kind == MediaKind.IMAGE || kind == MediaKind.VIDEO) mediaDir else defaultDir
    }
}
