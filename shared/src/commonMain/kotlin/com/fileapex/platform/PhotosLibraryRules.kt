package com.fileapex.platform

import com.fileapex.concurrent.withLock

/**
 * Where a path sits in the iPhone's Photos drive: the drive itself, one album, or one picture or video in an album.
 * An item's path is `album/library id/name`: camera names repeat, so only the id says which picture is meant for as long as a path is kept.
 */
sealed interface PhotosLibraryPath {
    data object Root : PhotosLibraryPath
    data class Album(val folder: String) : PhotosLibraryPath
    data class Asset(val folder: String, val id: String, val name: String) : PhotosLibraryPath {
        fun pathIn(root: String): String = "${root.trimEnd('/')}/$folder/${segmentOf(id)}/$name"
    }

    companion object {
        fun parse(root: String, path: String): PhotosLibraryPath? {
            val base = root.trimEnd('/')
            if (path.trimEnd('/') == base) return Root
            if (!path.startsWith("$base/")) return null
            val parts = path.removePrefix("$base/").trimEnd('/').split('/')
            if (parts.any { it.isEmpty() || it == "." || it == ".." } ) return null
            return when (parts.size) {
                1 -> Album(parts[0])
                3 -> idOf(parts[1])?.let { Asset(parts[0], it, parts[2]) }
                else -> null
            }
        }

        /** Whether [path] is one picture or video; the drive and its albums are folders that stay on disk. */
        fun isItem(root: String, path: String): Boolean = parse(root, path) is Asset

        /** A library id (`UUID/L0/001`) as one folder name; ids hold no underscore of their own. */
        fun segmentOf(id: String): String = id.replace('/', '_')

        private fun idOf(segment: String): String? =
            segment.takeIf { '_' in it && it.all { c -> c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' } }?.replace('_', '/')

        fun albumFolderName(title: String): String {
            val clean = title.replace("/", "").replace("\\", "").trim()
            return if (clean.isEmpty() || clean.all { it == '.' }) "Album" else clean
        }
    }
}

/** Names in one album; the camera numbers pictures from IMG_0001 again after a reset, so the same name can repeat. */
object PhotoAssetNames {
    /** [original] as a single path segment. */
    fun clean(original: String): String {
        val name = original.replace("/", "").replace("\\", "").trim()
        return if (name.isEmpty() || name == "." || name == "..") "Photo" else name
    }

    /** Whether [name] is what an album may call an item whose camera name is [original]: the name itself or a numbered form of it. */
    fun belongsTo(name: String, original: String): Boolean {
        if (name == original) return true
        val dot = original.lastIndexOf('.')
        val stem = if (dot > 0) original.substring(0, dot) else original
        val ext = if (dot > 0) original.substring(dot) else ""
        if (!name.startsWith("$stem (") || !name.endsWith(")$ext") || name.length < stem.length + ext.length + 4) return false
        return name.substring(stem.length + 2, name.length - ext.length - 1).all { it in '0'..'9' }
    }

    fun unique(names: List<String>): List<String> {
        val taken = HashSet<String>()
        return names.map { original ->
            val dot = original.lastIndexOf('.')
            val stem = if (dot > 0) original.substring(0, dot) else original
            val ext = if (dot > 0) original.substring(dot) else ""
            var candidate = original
            var n = 1
            while (!taken.add(candidate)) candidate = "$stem (${n++})$ext"
            candidate
        }
    }
}

/** What an album of the drive shows, as a PhotoKit predicate; null shows everything in it. */
object PhotosAlbumRules {
    /** The whole library lists pictures only (`PHAssetMediaTypeImage` is 1): its videos are all in the Videos album. */
    fun filter(wholeLibrary: Boolean): String? = if (wholeLibrary) "mediaType == 1" else null
}

data class CachedPhoto(val path: String, val size: Long, val usedAt: Long)

/** The cache of exported originals is bounded; the least recently used go first. */
object PhotosCachePolicy {
    const val MAX_BYTES = 512_000_000L

    fun evictions(files: List<CachedPhoto>, maxBytes: Long = MAX_BYTES): List<String> {
        var total = files.sumOf { it.size }
        val gone = ArrayList<String>()
        for (file in files.sortedBy { it.usedAt }) {
            if (total <= maxBytes) break
            gone.add(file.path)
            total -= file.size
        }
        return gone
    }
}

/** Which exported originals a send is still reading; the last one out says the file can go. */
class PhotosCacheLeases {
    private val lock = com.fileapex.concurrent.Lock()
    private val counts = HashMap<String, Int>()

    fun hold(path: String) = lock.withLock { counts[path] = (counts[path] ?: 0) + 1 }

    /** True when [path] was held and nobody holds it any more; [remove] then runs before anyone can hold it again. */
    fun release(path: String, remove: () -> Unit = {}): Boolean = lock.withLock {
        val left = (counts[path] ?: return false) - 1
        if (left > 0) { counts[path] = left; return false }
        counts.remove(path)
        remove()
        true
    }

    /** Runs [remove] unless someone holds [path]; nobody can start holding it while it runs. */
    fun ifFree(path: String, remove: () -> Unit) = lock.withLock { if (!counts.containsKey(path)) remove() }

    fun isHeld(path: String): Boolean = lock.withLock { counts.containsKey(path) }
}

/** An export in progress has a name of its own, so one that was cancelled but still writes never touches the next try. */
object PhotosExportPart {
    private const val PART = ".part"

    fun isPart(path: String): Boolean = path.endsWith(PART)

    fun pathFor(target: String, attempt: String): String = "$target.$attempt$PART"

    /** The export a part file belongs to; any other path is its own. */
    fun targetOf(path: String): String = if (isPart(path)) path.removeSuffix(PART).substringBeforeLast('.') else path
}
