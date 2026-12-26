package com.fileapex.platform

import com.fileapex.util.PathUtils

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

    /** The folder the owner chose for [type], while it is there. */
    fun typeFolder(type: StorageCategory): String? =
        com.fileapex.di.FileApexServices.settings.sharing.receiveTypeFolders.value[type]?.takeIf { ReceiveFolder.usable(it) }

    /**
     * True for a file that lies directly in the folder chosen for its type, or inside [mediaInbox]: the places received
     * files go by themselves besides the receive folder. The rest of a type folder is not opened to other devices.
     */
    fun isTypeLanding(absolutePath: String): Boolean {
        val media = mediaInbox()
        if (media != null && PathUtils.normalize(media) != "/" && PathUtils.isConfinedOnDisk(absolutePath, media)) return true
        val name = absolutePath.substringAfterLast('/').substringAfterLast('\\')
        val folder = StorageCategory.of(name, mimeType = null)?.let(::typeFolder) ?: return false
        return PathUtils.normalize(PathUtils.join(folder, name)) == PathUtils.normalize(absolutePath) &&
            PathUtils.isConfinedOnDisk(absolutePath, folder)
    }

    /**
     * Where a received file goes when nobody named a folder: the folder chosen for its type, else [mediaInbox] for a photo
     * or video, else [defaultDir]. A file [insideFolder] arrives as part of a folder, which is not taken apart by type.
     */
    fun landingFolder(fileName: String, defaultDir: String, insideFolder: Boolean = false): String {
        if (!insideFolder) StorageCategory.of(fileName, mimeType = null)?.let(::typeFolder)?.let { return it }
        val media = mediaInbox()
        return route(fileName, defaultDir, media, enabled = media != null)
    }

    fun route(fileName: String, defaultDir: String, mediaDir: String?, enabled: Boolean): String {
        if (!enabled || mediaDir.isNullOrBlank()) return defaultDir
        val kind = mediaKindOfName(fileName)
        return if (kind == MediaKind.IMAGE || kind == MediaKind.VIDEO) mediaDir else defaultDir
    }
}
