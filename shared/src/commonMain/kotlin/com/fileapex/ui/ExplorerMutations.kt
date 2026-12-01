package com.fileapex.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.BrowseTarget

class ExplorerMutations(
    val rename: (RemoteFileItem, String) -> Unit,
    val compress: (RemoteFileItem) -> Unit,
    val uncompress: (RemoteFileItem) -> Unit,
    val delete: (RemoteFileItem) -> Unit,
    val move: (RemoteFileItem, String) -> Unit,
    val importDropped: (List<String>) -> Unit,
)

val LocalExplorerMutations = staticCompositionLocalOf<ExplorerMutations?> { null }
val LocalExplorerBrowseTarget = staticCompositionLocalOf<BrowseTarget?> { null }
val LocalExplorerItemInspector = staticCompositionLocalOf<((RemoteFileItem, Boolean, BrowseTarget, () -> Unit) -> Unit)?> { null }
