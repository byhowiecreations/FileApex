package com.fileapex.platform

import java.io.File

/**
 * A staged file or folder with its kind read once at staging time, so drawing the list never touches the disk.
 * [addedAtMs] is wall-clock time, so time the computer slept counts toward the item's hour. [identity] follows the file
 * through renames and moves; null when the file system gave none, and then only its path counts.
 */
data class DesktopStagedEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val addedAtMs: Long,
    val identity: DesktopFileIdentity? = null
)

/**
 * The one Drop Files box state on every desktop: chosen devices, staged files and how the box was opened.
 * [inspect] and [missing] read the disk: call them off the UI thread.
 */
class DesktopDropBoxStagingState(private val now: () -> Long = System::currentTimeMillis) {
    var targetDeviceIds: List<String> = emptyList()
        private set
    /** The devices last sent to or opened with, offered again when a drag opens the box. */
    var rememberedTargetIds: List<String> = emptyList()
        private set
    var stagedEntries: List<DesktopStagedEntry> = emptyList()
        private set(value) {
            field = value
            val kept = value.mapTo(HashSet()) { it.path }
            selectedPaths = selectedPaths.filterTo(LinkedHashSet()) { it in kept }
            if (anchorPath !in kept) anchorPath = null
        }
    /** The files the person clicked; dragging one of them drags them all. */
    var selectedPaths: Set<String> = emptySet()
        private set
    private var anchorPath: String? = null
    var isSending: Boolean = false
    var isPinned: Boolean = false
    /** True while the box is open because a file drag opened it, until that drag ends. */
    var openedByDrag: Boolean = false
    private var addedSinceOpened = false

    /** The box opens; files the app window staged before that are not a drop into it. */
    fun beginBoxSession(byDrag: Boolean) {
        openedByDrag = byDrag
        addedSinceOpened = false
    }

    val stagedPaths: List<String>
        get() = stagedEntries.map { it.path }

    fun setTargets(ids: List<String>) {
        targetDeviceIds = ids.distinct()
    }

    fun rememberTargets() {
        if (targetDeviceIds.isNotEmpty()) rememberedTargetIds = targetDeviceIds
    }

    fun toggleTarget(id: String) =
        setTargets(if (id in targetDeviceIds) targetDeviceIds - id else targetDeviceIds + id)

    /** The remembered devices that are still paired, or the only paired device, or none. */
    fun targetsForSummon(paired: List<DesktopTrayDeviceSnapshot>): List<String> {
        val known = paired.mapTo(HashSet()) { it.id }
        val remembered = rememberedTargetIds.filter { it in known }
        if (remembered.isNotEmpty()) return remembered
        return if (paired.size == 1) listOf(paired.single().id) else emptyList()
    }

    /** The devices a tray device row asked for, or with none (the Drop Files button) the remembered ones. */
    fun targetsForOpen(requested: List<String>, paired: List<DesktopTrayDeviceSnapshot>): List<String> =
        requested.ifEmpty { targetsForSummon(paired) }

    /** A drag opened the box and ended outside it with nothing dropped, not pinned, and the person wants it closed then. */
    fun closesWhenDragEnds(pointerInside: Boolean, closeSetting: Boolean): Boolean =
        openedByDrag && closeSetting && !isPinned && !addedSinceOpened && !pointerInside

    fun appendValidPaths(paths: List<String>) = append(inspect(paths, now()))

    /** Adds entries that are not staged yet; cheap, so it can run on the UI thread. */
    fun append(entries: List<DesktopStagedEntry>) {
        val known = stagedEntries.mapTo(HashSet()) { it.path }
        val added = entries.filter { known.add(it.path) }
        if (added.isEmpty()) return
        stagedEntries = stagedEntries + added
        addedSinceOpened = true
    }

    fun removePath(path: String) {
        stagedEntries = stagedEntries.filterNot { it.path == path }
    }

    fun clear() {
        stagedEntries = emptyList()
        isSending = false
    }

    /**
     * A click on [path]: alone it selects just that file, with [toggle] (Command or Control) it adds or takes away
     * that one, with [range] (Shift) it selects the run from the last clicked file.
     */
    fun select(path: String, toggle: Boolean = false, range: Boolean = false) {
        val order = stagedPaths
        val anchor = anchorPath
        selectedPaths = when {
            range && anchor != null && anchor in order -> {
                val from = order.indexOf(anchor)
                val to = order.indexOf(path)
                order.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
            }
            toggle -> if (path in selectedPaths) selectedPaths - path else selectedPaths + path
            else -> setOf(path)
        }
        if (!range) anchorPath = path
    }

    /** What a drag starting on [path] carries: every selected file in list order when it is selected, else just it. */
    fun dragOutPaths(path: String): List<String> =
        if (path in selectedPaths) stagedPaths.filter { it in selectedPaths } else listOf(path)

    /** When the oldest item's hour is up, or null with nothing staged. */
    fun nextExpiryMs(): Long? = stagedEntries.minOfOrNull { it.addedAtMs }?.plus(ITEM_LIFE_MS)

    /** Takes out every item staged an hour or more before [nowMs] and returns them. */
    fun dropExpired(nowMs: Long): List<DesktopStagedEntry> {
        val (expired, kept) = stagedEntries.partition { nowMs - it.addedAtMs >= ITEM_LIFE_MS }
        if (expired.isNotEmpty()) stagedEntries = kept
        return expired
    }

    /**
     * Applies what [DesktopFileLocator] found: a moved item takes its new path and name and stays selected, a gone one
     * leaves. An item that moved onto a path already in the box is that same file, so it shows once. Returns what left.
     */
    fun applyWhereabouts(found: Map<String, DesktopFileWhereabouts>): List<DesktopStagedEntry> {
        if (found.isEmpty()) return emptyList()
        val removed = mutableListOf<DesktopStagedEntry>()
        val renamedTo = HashMap<String, String>()
        val seen = HashSet<String>()
        val next = stagedEntries.mapNotNull { entry ->
            val updated = when (val where = found[entry.path]) {
                DesktopFileWhereabouts.Gone -> null
                is DesktopFileWhereabouts.Moved -> {
                    renamedTo[entry.path] = where.path
                    entry.copy(path = where.path, name = File(where.path).name, identity = where.identity ?: entry.identity)
                }
                DesktopFileWhereabouts.Same, null -> entry
            }
            if (updated == null) removed += entry
            updated?.takeIf { seen.add(it.path) }
        }
        if (next == stagedEntries) return removed
        val selected = selectedPaths.map { renamedTo[it] ?: it }
        anchorPath = anchorPath?.let { renamedTo[it] ?: it }
        stagedEntries = next
        selectedPaths = selected.filterTo(LinkedHashSet()) { path -> next.any { it.path == path } }
        return removed
    }

    fun removePaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val gone = paths.toHashSet()
        stagedEntries = stagedEntries.filterNot { it.path in gone }
    }

    companion object {
        /** How long an item may wait in an open box (owner 2026-12-13); closing the box empties it at once. */
        const val ITEM_LIFE_MS: Long = 60 * 60 * 1000L

        /** The one chosen device's name, a count for several, or [chooseText] when none is chosen. */
        fun destinationLabel(
            targetIds: List<String>,
            devices: List<DesktopTrayDeviceSnapshot>,
            chooseText: String,
            formatCount: (Int) -> String
        ): String {
            if (targetIds.isEmpty()) return chooseText
            if (targetIds.size == 1) devices.firstOrNull { it.id == targetIds.single() }?.name?.takeIf { it.isNotBlank() }?.let { return it }
            return formatCount(targetIds.size)
        }

        fun matchingDevices(devices: List<DesktopTrayDeviceSnapshot>, query: String): List<DesktopTrayDeviceSnapshot> {
            val needle = query.trim()
            if (needle.isEmpty()) return devices
            return devices.filter { it.name.contains(needle, ignoreCase = true) }
        }

        /** The ones of [paths] no longer on the disk, such as files just moved out of the box. Call it off the UI thread. */
        fun missing(paths: List<String>): List<String> = paths.filterNot { File(it).exists() }

        /** Looks up every item that has an identity. Call it off the UI thread. */
        fun locate(entries: List<DesktopStagedEntry>): Map<String, DesktopFileWhereabouts> =
            entries.mapNotNull { entry -> entry.identity?.let { entry.path to DesktopFileLocator.locate(entry.path, it) } }.toMap()

        /** Reads the disk for each path and keeps the ones that exist. Call it off the UI thread. */
        fun inspect(paths: List<String>, addedAtMs: Long): List<DesktopStagedEntry> =
            paths.filter { it.isNotBlank() }
                .map(::File)
                .filter { it.exists() }
                .map { DesktopStagedEntry(it.path, it.name, it.isDirectory, addedAtMs, DesktopFileLocator.capture(it.path)) }
    }
}
