package com.fileapex.domain.browse

import com.fileapex.util.PathUtils

/** The file views that keep their own location menu choices unless the override is on. */
enum class LocationView { LocalFiles, Remote, SplitView }

enum class TrailMode { Breadcrumb, Recent }

/** The usual folders the owner can show or hide in the location menu. */
enum class UsualFolder {
    Desktop, Documents, Downloads, Pictures, Screenshots, Music, Videos, Camera, ScreenRecordings;

    companion object {
        fun of(place: BrowsePlace): UsualFolder? {
            if (place.isDrive) return null
            return when (place.label.trim().lowercase()) {
                "desktop" -> Desktop
                "documents" -> Documents
                "download", "downloads" -> Downloads
                "pictures" -> Pictures
                "screenshots" -> Screenshots
                "music" -> Music
                "movies", "videos" -> Videos
                "camera" -> Camera
                "screen recordings" -> ScreenRecordings
                else -> null
            }
        }
    }
}

data class LocationMenuConfig(val hiddenFolders: Set<UsualFolder>, val hiddenFavorites: Set<String>, val mode: TrailMode)

data class LocationEntry(val label: String, val path: String)

data class LocationMenu(
    val drives: List<BrowsePlace>,
    val folders: List<BrowsePlace>,
    val favorites: List<LocationEntry>,
    val trail: List<LocationEntry>
)

object LocationMenuModel {
    const val MAX_FAVORITES = 8

    fun isPhonePlatform(platform: String): Boolean = platform.trim().equals("android", ignoreCase = true)
    const val MAX_RECENTS = 8

    /**
     * [albumsAtRoot] is a drive whose folders are listed at the top of the device, so it gets no entry and the way back from it
     * is [browseRoot]. With [rootListed] the menu already offers [browseRoot], so the way back leaves it out.
     */
    fun build(
        places: List<BrowsePlace>,
        favorites: List<String>,
        recents: List<String>,
        current: String,
        browseRoot: String,
        driveRoots: List<String>,
        config: LocationMenuConfig,
        albumsAtRoot: String? = null,
        rootListed: Boolean = false
    ): LocationMenu {
        val here = PathUtils.normalize(current)
        val merged = albumsAtRoot?.let(PathUtils::normalize)
        val skipped = setOfNotNull(merged, PathUtils.normalize(browseRoot).takeIf { rootListed })
        val trail = when (config.mode) {
            TrailMode.Breadcrumb -> parents(here, PathUtils.normalize(browseRoot), driveRoots)
            TrailMode.Recent -> recents.map(PathUtils::normalize).filter { it != here && it !in skipped }.distinct().take(MAX_RECENTS)
        }
        return LocationMenu(
            drives = places.filter { it.isDrive && PathUtils.normalize(it.path) != merged },
            folders = places.filter { !it.isDrive && UsualFolder.of(it) !in config.hiddenFolders },
            favorites = favorites.filter { it.isNotBlank() && it !in config.hiddenFavorites }.take(MAX_FAVORITES).map(::entryOf),
            trail = trail.filterNot { it in skipped }.map(::entryOf)
        )
    }

    /**
     * A sandboxed device shows its root as [rootLabel], and each granted folder in [roots] under its own name, instead of container
     * paths nobody can open; the deepest matching root wins. A null [rootLabel] leaves every path as it is.
     */
    fun displayPath(path: String, browseRoot: String, rootLabel: String?, roots: List<BrowsePlace> = emptyList()): String {
        if (rootLabel == null) return path
        val here = PathUtils.normalize(path)
        val named = roots.map { PathUtils.normalize(it.path) to it.label } + (PathUtils.normalize(browseRoot) to rootLabel)
        val (root, label) = named.filter { (candidate, _) -> PathUtils.isWithinRoot(here, candidate) }.maxByOrNull { it.first.length } ?: return path
        return label + here.removePrefix(root)
    }

    /** The drives as [displayPath] names them: the albums of [albumsAtRoot] are listed under [rootLabel], so their paths start with it. */
    fun namedRoots(drives: List<BrowsePlace>, albumsAtRoot: String?, rootLabel: String?): List<BrowsePlace> {
        val merged = albumsAtRoot?.let(PathUtils::normalize)
        return drives.map { if (rootLabel != null && PathUtils.normalize(it.path) == merged) it.copy(label = rootLabel) else it }
    }

    /** A path outside the top folder of a sandboxed device lies on one of its drives, whose name replaces the container path. */
    fun needsDriveNames(path: String, browseRoot: String, rootLabel: String?): Boolean =
        rootLabel != null && !PathUtils.isWithinRoot(PathUtils.normalize(path), PathUtils.normalize(browseRoot))

    private fun parents(current: String, root: String, driveRoots: List<String>): List<String> {
        val normalizedDrives = driveRoots.map(PathUtils::normalize)
        val result = mutableListOf<String>()
        var at = current
        while (at != root && at !in normalizedDrives) {
            val parent = PathUtils.parentWithinRoots(at, root, driveRoots) ?: break
            result += parent
            at = parent
        }
        return result
    }

    private fun entryOf(path: String) = LocationEntry(path.trimEnd('/').substringAfterLast('/').ifEmpty { path }, path)
}
