@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.platform

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.settings.ExternalFolderEntry
import com.fileapex.di.FileApexServices
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import com.fileapex.util.Base64Std
import com.fileapex.util.PathUtils
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLLocalizedNameKey
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.darwin.NSObject

/**
 * The iPhone sees only its own container until the owner picks a folder. The picker hands back a security scoped URL;
 * its bookmark is stored so the folder reopens on every launch, and the open folders are listed as extra drives.
 */
object IosExternalFolders : ExternalFolderAccess {
    private class Opened(val url: NSURL, val volume: StorageVolume, val bookmark: String)

    private val lock = Lock()
    private val opened = LinkedHashMap<String, Opened>()
    private var picker: PickerDelegate? = null

    fun install() {
        ExternalFolders.access = this
        PhotosLibrary.purge()
        PhotosLibrary.watch()
        FileApexServices.settings.externalFolders.folders.value.forEach { entry -> reopen(entry) }
    }

    override val photosRoot: String get() = PhotosLibrary.root

    override fun openFolders(): List<StorageVolume> =
        lock.withLock { opened.values.map { it.volume } } + listOfNotNull(PhotosLibrary.volume().takeIf { PhotosLibrary.isAuthorized() })

    override fun cacheBytes(): Long = PhotosLibrary.cacheBytes()

    override fun clearCache() = PhotosLibrary.clear()

    override fun openPhotos(onDone: (String?) -> Unit) = PhotosLibrary.requestAccess { granted ->
        runOnMain { onDone(if (granted) PhotosLibrary.landingPath() else null) }
    }

    override val photosRefused: Boolean get() = PhotosLibrary.isRefused()

    override fun pickFolder() = runOnMain {
        val top = topViewController() ?: return@runOnMain
        val delegate = PickerDelegate { url -> remember(url) }
        picker = delegate
        val controller = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder), asCopy = false)
        controller.delegate = delegate
        controller.allowsMultipleSelection = false
        top.presentViewController(controller, animated = true, completion = null)
    }

    override fun forget(path: String) {
        val gone = lock.withLock {
            val key = opened.entries.firstOrNull { PathUtils.normalize(it.value.volume.path) == PathUtils.normalize(path) }?.key
            key?.let { opened.remove(it) }
        } ?: return
        gone.url.stopAccessingSecurityScopedResource()
        FileApexServices.settings.externalFolders.remove(gone.bookmark)
        ExternalFolders.changed()
    }

    private fun remember(url: NSURL) {
        if (!url.startAccessingSecurityScopedResource()) {
            println("IosExternalFolders: the picked folder could not be opened")
            return
        }
        val path = url.path ?: return
        val known = lock.withLock { opened.values.any { PathUtils.normalize(it.volume.path) == PathUtils.normalize(path) } }
        if (known) {
            url.stopAccessingSecurityScopedResource()
            return
        }
        val bookmark = bookmarkOf(url)
        if (bookmark == null) {
            url.stopAccessingSecurityScopedResource()
            return
        }
        val label = (url.resourceValuesForKeys(listOf(NSURLLocalizedNameKey), error = null)?.get(NSURLLocalizedNameKey) as? String)?.takeIf { it.isNotBlank() }
            ?: url.lastPathComponent?.takeIf { it.isNotBlank() } ?: "Folder"
        lock.withLock { opened[bookmark] = Opened(url, volumeOf(path, label), bookmark) }
        FileApexServices.settings.externalFolders.add(ExternalFolderEntry(label, bookmark))
        ExternalFolders.changed()
    }

    private fun reopen(entry: ExternalFolderEntry) = memScoped {
        val data = Base64Std.decode(entry.bookmark).toNSData()
        val stale = alloc<BooleanVar>()
        val error = alloc<ObjCObjectVar<NSError?>>()
        val url = NSURL.URLByResolvingBookmarkData(data, options = 0u, relativeToURL = null, bookmarkDataIsStale = stale.ptr, error = error.ptr)
        if (url == null) {
            println("IosExternalFolders: a stored folder did not resolve - ${error.value?.code}")
            return@memScoped
        }
        if (!url.startAccessingSecurityScopedResource()) {
            println("IosExternalFolders: a stored folder could not be opened")
            return@memScoped
        }
        val path = url.path ?: return@memScoped
        val bookmark = if (stale.value) bookmarkOf(url)?.also { FileApexServices.settings.externalFolders.replaceBookmark(entry.bookmark, it) } ?: entry.bookmark else entry.bookmark
        lock.withLock { opened[bookmark] = Opened(url, volumeOf(path, entry.label), bookmark) }
    }

    private fun bookmarkOf(url: NSURL): String? = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        val data = url.bookmarkDataWithOptions(0u, includingResourceValuesForKeys = null, relativeToURL = null, error = error.ptr)
        if (data == null) println("IosExternalFolders: no bookmark for the folder - ${error.value?.code}")
        data?.let { Base64Std.encode(it.toByteArray()) }
    }

    private fun volumeOf(path: String, label: String) = StorageVolume(path = path, label = label, isHome = false, totalBytes = -1L, freeBytes = -1L)

    private class PickerDelegate(private val onPicked: (NSURL) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.let(onPicked)
        }
    }
}
