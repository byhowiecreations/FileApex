package com.fileapex.data.settings

enum class ExplorerSortMode { Name, Date, Size, Type }

/** The user's sort choice; [reversed] flips the mode's natural direction (A to Z, newest, largest, extension A to Z). */
data class ExplorerSort(val mode: ExplorerSortMode = ExplorerSortMode.Name, val reversed: Boolean = false) {
    /** Choosing the active mode again flips its direction; another mode starts in its natural direction. */
    fun select(chosen: ExplorerSortMode): ExplorerSort =
        if (chosen == mode) copy(reversed = !reversed) else ExplorerSort(chosen)

    fun toStorage(): String = if (reversed) "${mode.name}$REVERSED_SUFFIX" else mode.name

    companion object {
        private const val REVERSED_SUFFIX = ":reversed"

        fun fromStorage(raw: String?): ExplorerSort {
            val value = raw?.trim().orEmpty()
            val reversed = value.endsWith(REVERSED_SUFFIX)
            val name = value.removeSuffix(REVERSED_SUFFIX)
            val mode = ExplorerSortMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: return ExplorerSort()
            return ExplorerSort(mode, reversed)
        }
    }
}

/** Cell width of the explorer grid; the grid fits as many cells of at least [minCellDp] as the width allows. */
enum class ExplorerGridSize(val minCellDp: Int) {
    Small(84),
    Medium(108),
    Large(148);

    companion object {
        fun fromStorage(raw: String?): ExplorerGridSize =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: Medium
    }
}
