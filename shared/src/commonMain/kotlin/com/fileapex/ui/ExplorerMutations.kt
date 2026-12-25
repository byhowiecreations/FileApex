package com.fileapex.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.BrowseTarget

class ExplorerMutations(
    /** Set for items of an iPhone's Photos library, here or on another device: they can be opened and sent, never changed. */
    val photosAlbumOf: (RemoteFileItem) -> String?,
    val rename: (RemoteFileItem, String) -> Unit,
    val compress: (RemoteFileItem) -> Unit,
    val uncompress: (RemoteFileItem) -> Unit,
    val delete: (RemoteFileItem) -> Unit,
    val move: (RemoteFileItem, String) -> Unit,
    val importDropped: (List<String>) -> Unit,
)

val LocalExplorerMutations = staticCompositionLocalOf<ExplorerMutations?> { null }
val LocalExplorerBrowseTarget = staticCompositionLocalOf<BrowseTarget?> { null }
val LocalExplorerItemInspector = staticCompositionLocalOf<((RemoteFileItem, Boolean, BrowseTarget, String?, () -> Unit) -> Unit)?> { null }
