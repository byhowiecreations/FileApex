package com.fileapex.ui.explorer

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Which floating buttons the explorer shows for the current selection, whatever chrome the shell draws around it. */
enum class ExplorerFabMode {
    None,

    /** Copy and Send To, in the files browser. */
    Copy,

    /** One Send button while the user picks files for a friend. */
    Pick;

    companion object {
        /** Space kept under the list so its last rows can scroll above Delete, Copy and Send To. */
        val ColumnClearance: Dp = 210.dp

        fun of(picking: Boolean, selecting: Boolean, selectedCount: Int, multiCopying: Boolean): ExplorerFabMode = when {
            !selecting || selectedCount == 0 -> None
            picking -> Pick
            multiCopying -> None
            else -> Copy
        }
    }
}
