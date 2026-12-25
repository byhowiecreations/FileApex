package com.fileapex.domain.browse

import kotlin.concurrent.Volatile
import com.fileapex.util.AccessOrderedMap
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.PinSessionRequiredException
import com.fileapex.session.DeviceSessionManager
import com.fileapex.util.PathUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class BrowserCoordinator(
    private val target: BrowseTarget,
    private val transfer: FileTransferService,
    /** Local targets only: the user's Show hidden files choice, read on every listing. */
    private val includeHidden: () -> Boolean = { false },
    /** Local targets only: the drives of this device. */
    private val localDrives: () -> List<com.fileapex.platform.StorageVolume> = { com.fileapex.platform.listStorageVolumes() }
) : com.fileapex.platform.Trimmable {
    val browseRoot: String = PathUtils.normalize(target.rootPath)
    val isRemote: Boolean = target is BrowseTarget.Remote
    private val remotePinRequired: Boolean =
        (target as? BrowseTarget.Remote)?.pinRequired == true

    fun ensureBrowseAccess() {
        if (!isRemote || !remotePinRequired) return
        if (DeviceSessionManager.isSessionValid(target.deviceId)) return
        throw PinSessionRequiredException()
    }

    private data class CachedBrowse(val timestamp: Long, val listing: BrowseListing, val version: Int)
    private val browseCache = AccessOrderedMap<String, CachedBrowse>()
    private val cacheLock = Lock()

    init {
        com.fileapex.platform.MemoryTrim.register(this)
    }

    override fun trimMemory() = invalidateCache()

    @Volatile private var drives: List<com.fileapex.platform.StorageVolume> = emptyList()
    @Volatile private var drivesLoaded = false
    @Volatile private var drivesVersion = 0

    fun isDriveRoot(path: String): Boolean = drives.any { PathUtils.normalize(it.path) == PathUtils.normalize(path) }

    private fun driveRoots(): List<String> = drives.map { it.path }

    /** The drives of the device, asked once and again on a forced refresh; a peer that cannot be asked shows none for now. */
    private suspend fun loadDrives(force: Boolean) {
        val version = if (target is BrowseTarget.Local) com.fileapex.platform.ExternalFolders.version.value else 0
        if (drivesLoaded && !force && drivesVersion == version) return
        val loaded = when (val browseTarget = target) {
            is BrowseTarget.Local -> withContext(Dispatchers.IO) { localDrives() }
            is BrowseTarget.Remote -> try {
                transfer.listRemoteVolumes(browseTarget.host, browseTarget.port)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: PinSessionRequiredException) {
                throw error
            } catch (error: IllegalStateException) {
                return
            }
            is BrowseTarget.Demo -> emptyList()
        }
        drives = loaded
        drivesVersion = version
        drivesLoaded = true
    }

    suspend fun listAt(path: String, forceRefresh: Boolean = false): BrowseListing {
        val listing = listWithoutDrives(path, forceRefresh)
        if (normalizePath(path) != browseRoot) return listing
        loadDrives(forceRefresh)
        val library = photosLibrary() ?: return listing
        val albums = listWithoutDrives(library, forceRefresh).directories
        return listing.copy(directories = (listing.directories + albums).sortedBy { it.name.lowercase() })
    }

    /** The Photos library of the iPhone being browsed, here or on a peer that shares it; its albums are listed at the top beside the app's own folders. */
    private fun photosLibrary(): String? {
        if (isRemote) return drives.firstOrNull { it.isPhotoLibrary }?.let { PathUtils.normalize(it.path) }
        if (target !is BrowseTarget.Local) return null
        val root = com.fileapex.platform.ExternalFolders.access?.photosRoot?.let(PathUtils::normalize) ?: return null
        return root.takeIf(::isDriveRoot)
    }

    /** True when the listing of [path] changes with the Photos library, or with the access to it. */
    fun showsPhotos(path: String): Boolean {
        if (target !is BrowseTarget.Local || com.fileapex.platform.ExternalFolders.access == null) return false
        return normalizePath(path) == browseRoot || isInPhotos(path)
    }

    /** Pictures and albums belong to the Photos app: here they can be opened and sent, never removed, renamed or moved. */
    fun isInPhotos(path: String): Boolean = photosAlbumOf(path) != null

    /** The album [path] is in; empty for the library itself, null outside it. */
    fun photosAlbumOf(path: String): String? {
        val library = photosLibrary() ?: return null
        val normalized = PathUtils.normalize(path)
        if (!PathUtils.isWithinRoot(normalized, library)) return null
        return normalized.removePrefix(library).trim('/').substringBefore('/')
    }

    /**
     * Forgets every local listing but those of [paths], the folders on screen. A folder nobody watches changes unseen, so its
     * listing is only good while it is open; Photos listings carry the library's version instead and stay.
     */
    fun keepOnlyWatched(vararg paths: String) {
        if (target !is BrowseTarget.Local) return
        val watched = paths.map(::normalizePath).toSet()
        cacheLock.withLock { browseCache.keys.removeAll { it !in watched && !isInPhotos(it) } }
    }

    /** The places menu of this device: its drives and usual folders, read from the top of the device. */
    suspend fun places(): List<BrowsePlace> {
        loadDrives(true)
        val top = listWithoutDrives(browseRoot, false, keep = isRemote).directories
        val nested = BrowsePlaces.nestedParents.mapNotNull { name -> top.firstOrNull { it.name.equals(name, ignoreCase = true) } }
            .associate { it.absolutePath to listWithoutDrives(it.absolutePath, false, keep = isRemote).directories }
        return BrowsePlaces.of(top, drives, browseRoot, nested)
    }

    private suspend fun listWithoutDrives(path: String, forceRefresh: Boolean, keep: Boolean = true): BrowseListing {
        ensureBrowseAccess()
        val normalized = normalizePath(path)
        val now = com.fileapex.util.TimeUtils.now()
        if (!forceRefresh) {
            val cached = cacheLock.withLock { browseCache[normalized] }
            if (cached != null && cached.version == versionOf(normalized) && (now - cached.timestamp) < BROWSE_CACHE_TTL_MS) {
                if (isRemote && (now - cached.timestamp) > REVALIDATE_AFTER_MS) revalidateInBackground(path, normalized)
                return cached.listing
            }
        }
        return fetchAndCache(path, normalized, now, keep)
    }

    /** Emits a normalized path when a background refresh found that folder changed since it was shown. */
    private val _revalidated = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val revalidated: SharedFlow<String> = _revalidated.asSharedFlow()

    private val revalidateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val revalidating = HashSet<String>()

    private fun revalidateInBackground(path: String, normalized: String) {
        cacheLock.withLock { if (!revalidating.add(normalized)) return }
        revalidateScope.launch {
            try {
                val before = cacheLock.withLock { browseCache[normalized]?.listing }
                val fresh = fetchAndCache(path, normalized, com.fileapex.util.TimeUtils.now())
                // A changed list of albums shows at the top of the device, not in a folder of its own.
                if (before != fresh) _revalidated.tryEmit(if (normalized == photosLibrary()) browseRoot else normalized)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Coroutine entry point: the folder on screen came from cache, so a failed refresh leaves it as it was.
                println("BrowserCoordinator: background refresh failed - ${error::class.simpleName}")
            } finally {
                cacheLock.withLock { revalidating.remove(normalized) }
            }
        }
    }

    fun close() {
        revalidateScope.cancel()
    }

    private fun versionOf(path: String): Int = if (target is BrowseTarget.Local) com.fileapex.platform.ExternalFolders.versionOf(path) else 0

    private suspend fun fetchAndCache(path: String, normalized: String, now: Long, keep: Boolean = true): BrowseListing {
        val version = versionOf(normalized)
        val result = when (val browseTarget = target) {
            is BrowseTarget.Local -> {
                val listing = transfer.listLocal(path, bypassCache = true, includeHidden = includeHidden())
                BrowseListing(
                    directories = listing.directories,
                    files = listing.files
                )
            }
            is BrowseTarget.Remote -> {
                DeviceSessionManager.markDeviceAccessed(browseTarget.deviceId)
                val items = transfer.listRemote(browseTarget.host, browseTarget.port, path)
                BrowseListing(
                    directories = items.filter { it.isDirectory }.sortedBy { it.name.lowercase() },
                    files = items.filter { !it.isDirectory }.sortedBy { it.name.lowercase() }
                )
            }
            is BrowseTarget.Demo -> {
                BrowseListing(
                    directories = com.fileapex.domain.demo.DemoModeState.getDemoDirectories(path),
                    files = com.fileapex.domain.demo.DemoModeState.getDemoFiles(path)
                )
            }
        }
        if (keep) cacheLock.withLock {
            browseCache[normalized] = CachedBrowse(now, result, version)
            browseCache.values.removeAll { now - it.timestamp > BROWSE_CACHE_MAX_AGE_MS }
            trimCacheLocked()
        }
        return result
    }

    /** Least recently used listings go first so a long browsing session cannot grow the cache without bound. */
    private fun trimCacheLocked() {
        var items = browseCache.values.sumOf { it.listing.directories.size + it.listing.files.size }
        val iterator = browseCache.entries.iterator()
        while ((browseCache.size > MAX_CACHED_LISTINGS || items > MAX_CACHED_ITEMS) && browseCache.size > 1 && iterator.hasNext()) {
            val eldest = iterator.next()
            items -= eldest.value.listing.directories.size + eldest.value.listing.files.size
            iterator.remove()
        }
    }

    fun invalidateCache(path: String? = null) {
        cacheLock.withLock {
            if (path == null) {
                browseCache.clear()
            } else {
                browseCache.remove(normalizePath(path))
            }
        }
    }

    fun resolveWithinRoot(path: String): String =
        PathUtils.resolveWithinRoots(path, browseRoot, driveRoots())

    fun isWithinRoot(path: String): Boolean =
        PathUtils.isWithinAnyRoot(path, browseRoot, driveRoots())

    fun parentWithinRoot(path: String): String? {
        val parent = PathUtils.parentWithinRoots(path, browseRoot, driveRoots()) ?: return null
        return if (parent == photosLibrary()) browseRoot else parent
    }

    fun normalizePath(path: String): String =
        PathUtils.normalizeOr(path, browseRoot)

}

/** Served without asking the device again; pull to refresh and any change made here bypass it. */
private const val BROWSE_CACHE_TTL_MS = 5 * 60_000L

/** A remote folder older than this is shown from cache at once and checked again behind the scenes. */
private const val REVALIDATE_AFTER_MS = 15_000L

/** Nothing older than this stays in memory, fresh or not. */
private const val BROWSE_CACHE_MAX_AGE_MS = 10 * 60_000L
private const val MAX_CACHED_LISTINGS = 24
private const val MAX_CACHED_ITEMS = 60_000

data class BrowseListing(
    val directories: List<RemoteFileItem>,
    val files: List<RemoteFileItem>
)
