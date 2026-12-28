package com.fileapex.ui.explorer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.drop.ui.GuestDropDialog
import com.fileapex.io.File
import com.fileapex.presentation.BrowseTarget
import com.fileapex.ui.KeptWhile
import com.fileapex.ui.LocalExplorerBrowseTarget
import com.fileapex.ui.LocalExplorerMutations
import com.fileapex.ui.rememberKept

internal enum class ItemDialogKind { Rename, Info, Checksum, Zip, Move, ShareLink, RemoteDelete }

internal data class ItemDialog(val kind: ItemDialogKind, val item: RemoteFileItem, val isRemote: Boolean)

/** The dialog the item menu asked for. Rows come and go with scrolling and layout changes, so the page holds it, not the row. */
@Composable
internal fun rememberItemDialog(): MutableState<ItemDialog?> = rememberKept("item-dialog") { mutableStateOf<ItemDialog?>(null) }

/** Shows what [ItemContextMenu] asks for; every page with that menu has one. */
@Composable
internal fun ItemDialogHost() {
    var dialog by rememberItemDialog()
    KeptWhile("item-dialog-state", dialog) {
        dialog?.let { ItemDialogContent(it) { dialog = null } }
    }
}

@Composable
private fun ItemDialogContent(dialog: ItemDialog, onClose: () -> Unit) {
    val mutations = LocalExplorerMutations.current
    val browseTarget = LocalExplorerBrowseTarget.current
    val item = dialog.item
    when (dialog.kind) {
        ItemDialogKind.Info -> ItemInfoDialog(
            item, !dialog.isRemote && mutations != null, mutations?.photosAlbumOf?.invoke(item), (browseTarget as? BrowseTarget.Remote)?.displayName, onClose
        )
        ItemDialogKind.Checksum -> ItemChecksumDialog(item, onClose)
        ItemDialogKind.Zip -> ZipBrowseDialog(item, browseTarget, onClose)
        ItemDialogKind.ShareLink -> GuestDropDialog(File(item.absolutePath), onClose)
        ItemDialogKind.Rename -> if (mutations != null) RenameItemDialog(item, onClose) { name -> onClose(); mutations.rename(item, name) }
        ItemDialogKind.Move -> if (mutations != null) MoveToFolderDialog(item, item.name, onClose) { mutations.move(item, it) }
        ItemDialogKind.RemoteDelete -> if (mutations != null) RemoteDeleteConfirm(item.name, onClose) { onClose(); mutations.delete(item) }
    }
}
