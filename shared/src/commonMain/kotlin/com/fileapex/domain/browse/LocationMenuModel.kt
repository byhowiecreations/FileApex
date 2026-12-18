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

    fun build(
        places: List<BrowsePlace>,
        favorites: List<String>,
        recents: List<String>,
        current: String,
        browseRoot: String,
        driveRoots: List<String>,
        config: LocationMenuConfig
    ): LocationMenu {
        val here = PathUtils.normalize(current)
        val trail = when (config.mode) {
            TrailMode.Breadcrumb -> parents(here, PathUtils.normalize(browseRoot), driveRoots)
            TrailMode.Recent -> recents.map(PathUtils::normalize).filter { it != here }.distinct().take(MAX_RECENTS)
        }
        return LocationMenu(
            drives = places.filter { it.isDrive },
            folders = places.filter { !it.isDrive && UsualFolder.of(it) !in config.hiddenFolders },
            favorites = favorites.filter { it.isNotBlank() && it !in config.hiddenFavorites }.take(MAX_FAVORITES).map(::entryOf),
            trail = trail.map(::entryOf)
        )
    }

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
