package com.fileapex.domain.transfer

import com.fileapex.platform.composedAccents

/** [SameSize] is as far as a listing goes; [FolderCompare.verify] turns it into [Same] or [Different]. */
enum class FolderMatch { OnlyFirst, OnlySecond, Different, SameSize, Same, Unreadable }

/** [first] and [second] carry the path to copy to on the other side as their `relativeDestPath`. */
data class FolderDifference(val path: String, val first: MultiCopySource?, val second: MultiCopySource?, val match: FolderMatch)

/**
 * Compares two folder trees by name and size. Dates are left out: a file from an older version has the date it arrived.
 * Names are one name when they differ only in case or in how an accent is stored: Mac and Windows would refuse both.
 */
object FolderCompare {
    /** Both lists start with the folder itself, as the walks return them. Throws when one of the two could not be listed. */
    fun compare(first: List<MultiCopySource>, second: List<MultiCopySource>): List<FolderDifference> {
        val a = Side(first)
        val b = Side(second)
        val unreadable = (a.unreadable + b.unreadable).distinctBy(::fold)
        val closed = unreadable.map { fold(it) + "/" }
        fun readable(path: String) = closed.none { (fold(path) + "/").startsWith(it) }

        val rows = unreadable.mapTo(mutableListOf()) { FolderDifference(it, null, null, FolderMatch.Unreadable) }
        val partners = a.partnersIn(b)
        for ((path, source) in a.entries) {
            if (!readable(path)) continue
            val other = partners[path]
            if (other == null) {
                if (a.standsAlone(path, source)) rows += FolderDifference(path, source.landingAt(b.placeFor(path)), null, FolderMatch.OnlyFirst)
            } else if (!source.isDirectory || !b.entries.getValue(other).isDirectory) {
                val partner = b.entries.getValue(other)
                val equal = !source.isDirectory && !partner.isDirectory && source.sizeBytes == partner.sizeBytes
                rows += FolderDifference(path, source, partner, if (equal) FolderMatch.SameSize else FolderMatch.Different)
            }
        }
        val taken = partners.values.toSet()
        for ((path, source) in b.entries) {
            if (path in taken || !readable(path)) continue
            if (b.standsAlone(path, source)) rows += FolderDifference(path, null, source.landingAt(a.placeFor(path)), FolderMatch.OnlySecond)
        }
        // What lies in a folder whose name is a file on the other side has no place to go.
        val clashes = rows.filter { it.first != null && it.second != null && it.first.isDirectory != it.second.isDirectory }.map { fold(it.path) + "/" }
        return rows.filterNot { row -> clashes.any { fold(row.path).startsWith(it) } }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.path })
    }

    fun missingInSecond(rows: List<FolderDifference>): List<MultiCopySource> = rows.filter { it.match == FolderMatch.OnlyFirst }.mapNotNull { it.first }

    fun missingInFirst(rows: List<FolderDifference>): List<MultiCopySource> = rows.filter { it.match == FolderMatch.OnlySecond }.mapNotNull { it.second }

    /** Reads files of equal size on both sides and compares their checksums. A device that cannot give one leaves the row as it is. */
    suspend fun verify(
        rows: List<FolderDifference>,
        digestOf: suspend (MultiCopySource) -> String?,
        onChecked: (Int) -> Unit = {}
    ): List<FolderDifference> {
        var checked = 0
        return rows.map { row ->
            if (row.match != FolderMatch.SameSize || row.first == null || row.second == null) return@map row
            val first = digestOf(row.first)
            val second = if (first == null) null else digestOf(row.second)
            onChecked(++checked)
            when {
                first == null || second == null -> row
                first.equals(second, ignoreCase = true) -> row.copy(match = FolderMatch.Same)
                else -> row.copy(match = FolderMatch.Different)
            }
        }
    }

    private fun fold(path: String): String = composedAccents(path).lowercase()

    private fun MultiCopySource.landingAt(path: String): MultiCopySource = when (this) {
        is MultiCopySource.Local -> copy(relativeDestPath = path)
        is MultiCopySource.Remote -> copy(relativeDestPath = path)
    }

    private class Side(listed: List<MultiCopySource>) {
        /** Path below the compared folder to its entry. */
        val entries: Map<String, MultiCopySource>
        val unreadable: List<String>
        private val folders: Map<String, String>
        private val filled: Set<String>

        init {
            listed.firstOrNull()?.listingError?.let { throw it }
            entries = listed.drop(1).associateBy { it.relativeDestPath.substringAfter('/') }
            unreadable = entries.filterValues { it.listingError != null }.keys.toList()
            folders = entries.filterValues { it.isDirectory }.keys.associateBy(::fold)
            filled = entries.keys.mapNotNullTo(HashSet()) { path -> path.substringBeforeLast('/', "").ifEmpty { null } }
        }

        /** A folder that holds something is told by its content. */
        fun standsAlone(path: String, source: MultiCopySource) = !source.isDirectory || path !in filled

        fun partnersIn(other: Side): Map<String, String> {
            val exact = entries.keys.filterTo(LinkedHashSet()) { it in other.entries }
            val open = other.entries.keys.filterNot { it in exact }.groupByTo(HashMap(), ::fold)
            return exact.associateWith { it } + (entries.keys - exact).mapNotNull { path ->
                open[fold(path)]?.removeFirstOrNull()?.let { path to it }
            }
        }

        /** Where [path] of the other side belongs here, inside the folders that already exist. */
        fun placeFor(path: String): String {
            var place = ""
            for (segment in path.split('/')) {
                val next = if (place.isEmpty()) segment else "$place/$segment"
                place = folders[fold(next)] ?: next
            }
            return place
        }
    }
}
