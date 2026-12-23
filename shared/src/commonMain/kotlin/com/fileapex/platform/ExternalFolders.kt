package com.fileapex.platform

import com.fileapex.util.PathUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Folders outside the app's own storage that the owner granted through the system picker; only the iPhone sets [ExternalFolders.access]. */
interface ExternalFolderAccess {
    /** Shows the system folder picker; a chosen folder is remembered and listed by [openFolders]. */
    fun pickFolder()

    fun openFolders(): List<StorageVolume>

    fun forget(path: String)

    /** The Photos drive's path; it is listed by [openFolders] once the owner has allowed access. */
    val photosRoot: String

    /** Bytes of exported Photos originals kept in the cache for sending. */
    fun cacheBytes(): Long

    /** Removes the exported originals no send is reading; they are exported again on next use. */
    fun clearCache()

    /** Asks for read access to Photos the first time; [onDone] gets the album with every picture, or null when access is refused. */
    fun openPhotos(onDone: (String?) -> Unit)

    /** The owner said no before: iOS does not ask twice, only its Settings can allow it now. */
    val photosRefused: Boolean get() = false
}

/** Opens the library, or calls [explain] when an earlier refusal keeps iOS from asking again. */
internal fun ExternalFolderAccess.openPhotosOrExplain(onOpen: (String) -> Unit, explain: () -> Unit) {
    if (photosRefused) explain() else openPhotos { root -> root?.let(onOpen) }
}

object ExternalFolders {
    @kotlin.concurrent.Volatile
    var access: ExternalFolderAccess? = null

    private val _version = MutableStateFlow(0)

    /** Goes up each time the granted folders or the Photos library changed. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun changed() = _version.update { it + 1 }

    /** The version a listing of [path] belongs to. Only the Photos drive has one: every other folder is watched on disk. */
    fun versionOf(path: String): Int = if (isInPhotos(path)) _version.value else 0

    /** Emits when the Photos library changed while [openPath] is inside it. */
    fun photosChanges(openPath: () -> String): Flow<Unit> = _version.drop(1).filter { isInPhotos(openPath()) }.map { }

    /** A picture or album of the iPhone library: it can be opened, copied and sent from here, never changed. */
    fun isInPhotos(path: String): Boolean = access?.let { PathUtils.isWithinRoot(path, it.photosRoot) } == true
}
