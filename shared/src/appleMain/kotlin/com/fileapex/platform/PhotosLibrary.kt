@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.files.guessMimeType
import com.fileapex.domain.model.MediaFacts
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.io.File
import com.fileapex.io.arrivedAt
import com.fileapex.io.deleteIfExists
import com.fileapex.io.delete
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.length
import com.fileapex.io.listFiles
import com.fileapex.io.mkdirs
import com.fileapex.io.parentFile
import com.fileapex.io.path
import com.fileapex.io.renameTo
import com.fileapex.network.SocketFileStreamer
import com.fileapex.security.crypto.toByteArray
import com.fileapex.util.PushedChunks
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock as withMutex
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSNumber
import platform.Foundation.NSPredicate
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSSortDescriptor
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.valueForKey
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAsset
import platform.Photos.PHAssetCollection
import platform.Photos.PHAssetCollectionSubtypeAny
import platform.Photos.PHAssetCollectionSubtypeSmartAlbumFavorites
import platform.Photos.PHAssetCollectionSubtypeSmartAlbumScreenRecordings
import platform.Photos.PHAssetCollectionSubtypeSmartAlbumScreenshots
import platform.Photos.PHAssetCollectionSubtypeSmartAlbumUserLibrary
import platform.Photos.PHAssetCollectionSubtypeSmartAlbumVideos
import platform.Photos.PHAssetCollectionTypeSmartAlbum
import platform.Photos.PHAssetMediaTypeImage
import platform.Photos.PHAssetMediaTypeVideo
import platform.Photos.PHAssetResource
import platform.Photos.PHAssetResourceManager
import platform.Photos.PHAssetResourceRequestOptions
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAssetResourceTypeVideo
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHChange
import platform.Photos.PHFetchOptions
import platform.Photos.PHFetchResult
import platform.Photos.PHImageContentModeAspectFill
import platform.Photos.PHImageManager
import platform.Photos.PHImageRequestOptions
import platform.Photos.PHImageRequestOptionsDeliveryModeHighQualityFormat
import platform.Photos.PHPhotoLibrary
import platform.Photos.PHPhotoLibraryChangeObserverProtocol
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The Photos library as a drive. Albums are folders and pictures and videos are files; listing reads PhotoKit and costs nothing on disk.
 * An original is exported into the cache only when something reads its bytes, and the cache is bounded.
 */
internal object PhotosLibrary {
    private const val PART = ".part"

    private class AlbumEntry(val folder: String, val collection: PHAssetCollection) {
        fun assets(newestFirst: Boolean = false): PHFetchResult {
            val options = PHFetchOptions()
            if (newestFirst) options.sortDescriptors = listOf(NSSortDescriptor(key = "creationDate", ascending = false))
            PhotosAlbumRules.filter(collection.isWholeLibrary)?.let { options.predicate = NSPredicate.predicateWithFormat(it) }
            return PHAsset.fetchAssetsInAssetCollection(collection, options)
        }
    }
    private class AssetEntry(val name: String, val asset: PHAsset, val resource: PHAssetResource)

    private val lock = Lock()
    private val exportMutex = Mutex()
    private val leases = PhotosCacheLeases()
    private var albums: List<AlbumEntry> = emptyList()
    private var observer: LibraryObserver? = null

    private val caches: String by lazy {
        NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).firstOrNull() as? String ?: error("no Caches folder")
    }

    val root: String by lazy { "$caches/PhotosLibrary".also { File(it).mkdirs() } }

    /** Exports opened by library id. Outside [root] on purpose: no album name can point at them. */
    private val itemsRoot: String by lazy { "$caches/PhotosLibraryItems".also { File(it).mkdirs() } }

    private val PHAssetCollection.isWholeLibrary: Boolean
        get() = assetCollectionSubtype == PHAssetCollectionSubtypeSmartAlbumUserLibrary

    fun isAuthorized(): Boolean = authorized(PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite))

    /** Asked before and not allowed, by the owner or by a restriction on the device. */
    fun isRefused(): Boolean = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite).let { it != PHAuthorizationStatusNotDetermined && !authorized(it) }

    private fun authorized(status: Long) = status == PHAuthorizationStatusAuthorized || status == PHAuthorizationStatusLimited

    /** Asks the owner the first time; [onDone] gets whether the library may be read. */
    fun requestAccess(onDone: (Boolean) -> Unit) {
        val status = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite)
        if (status != PHAuthorizationStatusNotDetermined) return onDone(authorized(status))
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { granted ->
            if (authorized(granted)) {
                watch()
                ExternalFolders.changed()
            }
            onDone(authorized(granted))
        }
    }

    /** Listens for library changes. Only once access is given: registering before that makes iOS ask for it. */
    fun watch() {
        if (!isAuthorized()) return
        val added = lock.withLock { if (observer != null) null else LibraryObserver().also { observer = it } } ?: return
        PHPhotoLibrary.sharedPhotoLibrary().registerChangeObserver(added)
    }

    private fun onLibraryChanged() {
        lock.withLock { albums = emptyList() }
        ExternalFolders.changed()
    }

    private class LibraryObserver : NSObject(), PHPhotoLibraryChangeObserverProtocol {
        override fun photoLibraryDidChange(changeInstance: PHChange) = onLibraryChanged()
    }

    fun volume(): StorageVolume = StorageVolume(path = root, label = com.fileapex.i18n.AppI18n.t("media_drive"), isHome = false, totalBytes = 0L, freeBytes = -1L, isPhotoLibrary = true)

    /** Where the owner lands after allowing access: the album with every picture, not the list of albums. */
    fun landingPath(): String = loadAlbums().firstOrNull()?.let { "$root/${it.folder}" } ?: root

    fun itemCount(path: String): Int? = when (val parsed = PhotosLibraryPath.parse(root, path)) {
        null, is PhotosLibraryPath.Asset -> null
        PhotosLibraryPath.Root -> if (isAuthorized()) loadAlbums().size else 0
        is PhotosLibraryPath.Album -> if (!isAuthorized()) 0 else {
            albumOf(parsed.folder)?.assets()?.count?.toInt() ?: 0
        }
    }

    fun hold(path: String) { if (owns(path)) leases.hold(path) }

    fun release(path: String, keep: Boolean) {
        if (owns(path)) leases.release(path) { if (!keep) drop(path) }
    }

    /** Exports are scratch copies; whatever a closed app left behind is removed at launch. */
    fun purge() = clear()

    /** Removes every exported original except those a send is reading. */
    fun clear() {
        cachedFiles().forEach { file -> leases.ifFree(file.path.removeSuffix(PART)) { drop(file.path) } }
    }

    fun cacheBytes(): Long = cachedFiles().sumOf { it.length() }

    private fun cachedFiles(): List<File> = filesUnder(File(root)) + filesUnder(File(itemsRoot))

    private fun filesUnder(folder: File): List<File> =
        folder.listFiles().orEmpty().flatMap { if (it.isDirectory) filesUnder(it) else listOf(it) }

    /** Removes an export and its item folder; album folders stay, a send of an album looks for them on disk. */
    private fun drop(path: String) {
        val file = File(path)
        file.deleteIfExists()
        file.parentFile?.takeIf { it.parentFile?.path != root }?.delete()
    }

    fun owns(path: String): Boolean = PhotosLibraryPath.parse(root, path) != null

    fun scan(path: String): Pair<List<RemoteFileItem>, List<RemoteFileItem>>? {
        val parsed = PhotosLibraryPath.parse(root, path) ?: return null
        if (!isAuthorized()) return emptyList<RemoteFileItem>() to emptyList()
        return when (parsed) {
            PhotosLibraryPath.Root -> {
                val folders = loadAlbums().map { entry ->
                    File("$root/${entry.folder}").mkdirs()
                    RemoteFileItem(entry.folder, "$root/${entry.folder}", 0L, 0L, true, "inode/directory")
                }
                folders to emptyList()
            }
            is PhotosLibraryPath.Album -> {
                val files = loadAssets(parsed.folder).map { entry ->
                    RemoteFileItem(
                        name = entry.name,
                        absolutePath = PhotosLibraryPath.Asset(parsed.folder, entry.asset.localIdentifier, entry.name).pathIn(root),
                        sizeBytes = fileSizeOf(entry.resource),
                        lastModified = takenAt(entry.asset),
                        isDirectory = false,
                        mimeType = guessMimeType(entry.name),
                        media = MediaFacts(
                            widthPx = entry.asset.pixelWidth.toInt(),
                            heightPx = entry.asset.pixelHeight.toInt(),
                            durationMs = (entry.asset.duration * 1000.0).toLong()
                        )
                    )
                }
                emptyList<RemoteFileItem>() to files
            }
            is PhotosLibraryPath.Asset -> null
        }
    }

    /** Makes sure the original at [path] is a real file in the cache; a path outside the Photos drive is left alone. */
    suspend fun materialize(path: String) {
        val parsed = PhotosLibraryPath.parse(root, path) as? PhotosLibraryPath.Asset ?: return
        val target = File(path)
        if (isExported(target)) return
        val entry = findAsset(parsed) ?: throw PhotosAssetUnavailableException("The picture is no longer in the library")
        exportOnce(entry.resource, target, takenAt(entry.asset))
    }

    private fun takenAt(asset: PHAsset): Long = ((asset.creationDate?.timeIntervalSince1970 ?: 0.0) * 1000.0).toLong()

    private fun isExported(target: File): Boolean = target.exists() && target.length() > 0L

    private suspend fun exportOnce(resource: PHAssetResource, target: File, takenAtMs: Long) = exportMutex.withMutex {
        leases.hold(target.path)
        try {
            if (isExported(target)) return@withMutex
            target.parentFile?.mkdirs()
            val part = File(target.path + PART)
            part.deleteIfExists()
            export(resource, part.path)
            SocketFileStreamer.keepDate(part, takenAtMs)
            if (!part.renameTo(target)) throw PhotosAssetUnavailableException("The exported picture could not be kept")
            evictOldest()
        } finally {
            leases.release(target.path)
        }
    }

    fun thumbnail(path: String, edge: Int): ImageBitmap? {
        val parsed = PhotosLibraryPath.parse(root, path) as? PhotosLibraryPath.Asset ?: return null
        if (!isAuthorized()) return null
        val entry = findAsset(parsed) ?: return null
        val jpeg = thumbnailJpeg(entry.asset, edge) ?: return null
        return decodeImageBytes(jpeg, edge)
    }

    /** The library item behind a Media drive path; its name is the camera's, without the suffix that keeps album names apart. */
    fun info(path: String): PhotosAssetInfo? {
        val parsed = PhotosLibraryPath.parse(root, path) as? PhotosLibraryPath.Asset ?: return null
        if (!isAuthorized()) return null
        val entry = findAsset(parsed) ?: return null
        return PhotosAssetInfo(
            id = entry.asset.localIdentifier,
            fileName = entry.resource.originalFilename,
            sizeBytes = fileSizeOf(entry.resource),
            isImage = entry.asset.mediaType == PHAssetMediaTypeImage
        )
    }

    fun exists(id: String): Boolean = originalOf(id) != null

    /** Streams the original from PhotoKit; the chunks it pushes wait for the reader, so a slow peer never fills memory. */
    suspend fun read(id: String, onChunk: suspend (ByteArray) -> Unit) {
        val resource = originalOf(id)?.second ?: throw PhotosAssetUnavailableException("The picture is no longer in the library")
        val manager = PHAssetResourceManager.defaultManager()
        val options = PHAssetResourceRequestOptions().apply { networkAccessAllowed = true }
        PushedChunks.read(
            start = { push, finish ->
                val request = manager.requestDataForAssetResource(
                    resource,
                    options,
                    dataReceivedHandler = { data -> if (data != null) push(data.toByteArray()) },
                    completionHandler = { error -> finish(error?.let { PhotosAssetUnavailableException("Photos read failed: ${it.code}") }) }
                )
                PushedChunks.Cancel { manager.cancelDataRequest(request) }
            },
            onChunk = onChunk
        )
    }

    fun previewJpeg(id: String, edge: Int, quality: Int): ByteArray? =
        originalOf(id)?.first?.let { thumbnailJpeg(it, edge, quality / 100.0) }

    /** Exports the original for opening here, keyed by id so a later photo with the same camera name never takes its place. */
    suspend fun exportForViewing(id: String): String? {
        val (asset, resource) = originalOf(id) ?: return null
        val target = File("$itemsRoot/${PhotosLibraryPath.segmentOf(id)}/${PhotoAssetNames.clean(resource.originalFilename)}")
        if (!isExported(target)) exportOnce(resource, target, takenAt(asset))
        return target.path
    }

    private fun originalOf(id: String): Pair<PHAsset, PHAssetResource>? {
        if (!isAuthorized() || id.isBlank()) return null
        val asset = PHAsset.fetchAssetsWithLocalIdentifiers(listOf(id), null).firstObject as? PHAsset ?: return null
        return originalResource(asset)?.let { asset to it }
    }

    private fun originalResource(asset: PHAsset): PHAssetResource? =
        PHAssetResource.assetResourcesForAsset(asset).filterIsInstance<PHAssetResource>()
            .firstOrNull { it.type == PHAssetResourceTypePhoto || it.type == PHAssetResourceTypeVideo }

    fun thumbnailJpegBytes(path: String, edge: Int): ByteArray? {
        val parsed = PhotosLibraryPath.parse(root, path) as? PhotosLibraryPath.Asset ?: return null
        if (!isAuthorized()) return null
        return findAsset(parsed)?.let { thumbnailJpeg(it.asset, edge) }
    }

    private fun thumbnailJpeg(asset: PHAsset, edge: Int, quality: Double = 0.8): ByteArray? {
        var image: UIImage? = null
        val options = PHImageRequestOptions().apply {
            synchronous = true
            networkAccessAllowed = true
            deliveryMode = PHImageRequestOptionsDeliveryModeHighQualityFormat
        }
        PHImageManager.defaultManager().requestImageForAsset(
            asset, CGSizeMake(edge.toDouble(), edge.toDouble()), PHImageContentModeAspectFill, options
        ) { result, _ -> image = result }
        val data = image?.let { UIImageJPEGRepresentation(it, quality) } ?: return null
        return data.toByteArray()
    }

    private fun loadAlbums(): List<AlbumEntry> {
        val found = ArrayList<PHAssetCollection>()
        val smart = listOf(
            PHAssetCollectionSubtypeSmartAlbumUserLibrary,
            PHAssetCollectionSubtypeSmartAlbumScreenshots,
            PHAssetCollectionSubtypeSmartAlbumVideos,
            PHAssetCollectionSubtypeSmartAlbumScreenRecordings,
            PHAssetCollectionSubtypeSmartAlbumFavorites
        )
        val smartResult = PHAssetCollection.fetchAssetCollectionsWithType(PHAssetCollectionTypeSmartAlbum, PHAssetCollectionSubtypeAny, null)
        for (i in 0 until smartResult.count.toInt()) {
            (smartResult.objectAtIndex(i.toULong()) as? PHAssetCollection)?.takeIf { it.assetCollectionSubtype in smart }?.let(found::add)
        }
        found.sortBy { smart.indexOf(it.assetCollectionSubtype) }
        val userResult = PHAssetCollection.fetchTopLevelUserCollectionsWithOptions(null)
        for (i in 0 until userResult.count.toInt()) (userResult.objectAtIndex(i.toULong()) as? PHAssetCollection)?.let(found::add)
        val folders = PhotoAssetNames.unique(found.map {
            if (it.isWholeLibrary) com.fileapex.i18n.AppI18n.t("media_all_photos")
            else PhotosLibraryPath.albumFolderName(it.localizedTitle ?: "Album")
        })
        val entries = found.mapIndexed { index, collection -> AlbumEntry(folders[index], collection) }
            .filter { it.assets().count > 0uL }
        lock.withLock { albums = entries }
        return entries
    }

    private fun albumOf(folder: String): AlbumEntry? =
        lock.withLock { albums.firstOrNull { it.folder == folder } } ?: loadAlbums().firstOrNull { it.folder == folder }

    private fun loadAssets(folder: String): List<AssetEntry> {
        val album = albumOf(folder) ?: return emptyList()
        val result = album.assets(newestFirst = true)
        val raw = ArrayList<Pair<PHAsset, PHAssetResource>>()
        for (i in 0 until result.count.toInt()) {
            val asset = result.objectAtIndex(i.toULong()) as? PHAsset ?: continue
            if (asset.mediaType != PHAssetMediaTypeImage && asset.mediaType != PHAssetMediaTypeVideo) continue
            val original = originalResource(asset) ?: continue
            raw.add(asset to original)
        }
        val names = PhotoAssetNames.unique(raw.map { PhotoAssetNames.clean(it.second.originalFilename) })
        return raw.mapIndexed { index, (asset, resource) -> AssetEntry(names[index], asset, resource) }
    }

    /** The item [path] names by id. A peer can send any path, so the album and the name must be ones this drive would list. */
    private fun findAsset(path: PhotosLibraryPath.Asset): AssetEntry? {
        val (asset, resource) = originalOf(path.id) ?: return null
        if (!PhotoAssetNames.belongsTo(path.name, PhotoAssetNames.clean(resource.originalFilename))) return null
        return albumOf(path.folder)?.let { AssetEntry(path.name, asset, resource) }
    }

    /** PhotoKit has no public size; the key is the one the Photos picker apps read, and a missing value shows as unknown. */
    private fun fileSizeOf(resource: PHAssetResource): Long = (resource.valueForKey("fileSize") as? NSNumber)?.longLongValue ?: 0L

    private suspend fun export(resource: PHAssetResource, toPath: String) = suspendCancellableCoroutine { continuation ->
        val options = PHAssetResourceRequestOptions().apply { networkAccessAllowed = true }
        PHAssetResourceManager.defaultManager().writeDataForAssetResource(resource, NSURL.fileURLWithPath(toPath), options) { error ->
            if (error != null) continuation.resumeWithException(PhotosAssetUnavailableException("Photos export failed: ${error.code}")) else continuation.resume(Unit)
        }
    }

    private fun evictOldest() {
        val cached = cachedFiles()
            .filter { file -> !leases.isHeld(file.path) && !file.path.endsWith(PART) }
            .map { file -> CachedPhoto(file.path, file.length(), file.arrivedAt()) }
        PhotosCachePolicy.evictions(cached).forEach { path -> leases.ifFree(path) { drop(path) } }
    }
}
