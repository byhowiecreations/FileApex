package com.fileapex.domain.browse

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.platform.StorageVolume
import com.fileapex.util.PathUtils

/** One entry of the places menu: a drive or a usual folder of the device being browsed. */
data class BrowsePlace(val label: String, val path: String, val isDrive: Boolean, val freeBytes: Long = -1L, val isRemovable: Boolean = false, val kind: com.fileapex.platform.DriveKind = com.fileapex.platform.DriveKind.Unknown, val isPhotoLibrary: Boolean = false)

/**
 * The short list of places worth jumping to: the drives when one lies outside home, then the usual folders the device has.
 * Makers keep the camera, screenshots and screen recordings in different folders, so the folders that hold media
 * ([nestedParents]) are read one level down and an entry is offered only for what is really there.
 */
object BrowsePlaces {
    /** Top-level folders that may hold the camera, screenshot and screen recording folders. */
    val nestedParents = listOf("DCIM", "Pictures", "Movies", "MIUI")

    private val beforeMedia = listOf(listOf("Desktop"), listOf("Documents"), listOf("Download", "Downloads"))
    private val afterMedia = listOf(listOf("Music"), listOf("Movies"), listOf("Videos"))
    private val screenshotNames = listOf("Screenshots")
    private val recordingNames = setOf("screenrecordings", "screenrecorder", "screenrecords", "screenrecord", "screenrecorders")

    fun of(
        topFolders: List<RemoteFileItem>,
        drives: List<StorageVolume>,
        browseRoot: String,
        nested: Map<String, List<RemoteFileItem>> = emptyMap()
    ): List<BrowsePlace> {
        val home = PathUtils.normalize(browseRoot)
        val anotherDrive = drives.any { !PathUtils.isWithinRoot(home, PathUtils.normalize(it.path)) }
        val driveEntries = if (anotherDrive) drives.map { BrowsePlace(it.label, PathUtils.normalize(it.path), isDrive = true, freeBytes = it.freeBytes, isRemovable = it.isRemovable, kind = it.kind, isPhotoLibrary = it.isPhotoLibrary) } else emptyList()
        val folders = topFolders.filter { it.isDirectory }
        fun top(names: List<String>) = names.firstNotNullOfOrNull { wanted -> folders.firstOrNull { it.name.equals(wanted, ignoreCase = true) } }
        fun place(item: RemoteFileItem?, label: String = item?.name.orEmpty()) = item?.let { BrowsePlace(label, it.absolutePath, isDrive = false) }
        fun childrenOf(parentName: String): List<RemoteFileItem> {
            val parent = top(listOf(parentName)) ?: return emptyList()
            return nested[parent.absolutePath].orEmpty().filter { it.isDirectory }
        }
        val parents = nestedParents.flatMap { childrenOf(it) }

        val camera = childrenOf("DCIM").firstOrNull { it.name.equals("Camera", ignoreCase = true) }?.let { place(it, "Camera") } ?: place(top(listOf("DCIM")))
        val screenshots = place(top(screenshotNames))
            ?: place(childrenOf("Pictures").plus(childrenOf("DCIM")).firstOrNull { it.name.equals("Screenshots", ignoreCase = true) }, "Screenshots")
        val recordings = place(parents.firstOrNull { it.name.lowercase().filter { c -> c.isLetter() } in recordingNames }, "Screen recordings")

        val entries = beforeMedia.map { place(top(it)) } + camera + place(top(listOf("Pictures"))) + screenshots +
            afterMedia.map { place(top(it)) } + recordings
        return driveEntries + entries.filterNotNull()
    }
}
