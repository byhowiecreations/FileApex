package com.fileapex.ui.explorer

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.platform.PlatformFeatures
import com.fileapex.platform.ExternalFolders
import com.fileapex.io.File
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.LocalKineticStyle
import com.fileapex.data.settings.traits
import com.fileapex.di.FileApexServices
import com.fileapex.drop.ui.GuestDropDialog
import com.fileapex.drop.ui.guestLinkOffered
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.stringRes
import com.fileapex.platform.installLocalPackage
import com.fileapex.platform.isDesktopHost
import com.fileapex.update.ApkInstallPolicy
import com.fileapex.update.ApkInstallRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.fileapex.util.cancellableCatching
import com.fileapex.platform.readLocalFileDetails
import com.fileapex.platform.LocalFileDetails
import androidx.compose.runtime.LaunchedEffect
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.LocalExplorerBrowseTarget
import com.fileapex.ui.LocalExplorerItemInspector
import com.fileapex.ui.LocalExplorerMutations
import com.fileapex.ui.explorerIcon
import com.fileapex.ui.explorerIconFamily
import com.fileapex.ui.formatBytes
import com.fileapex.ui.theme.KineticStyleLook
import com.fileapex.ui.theme.themedMenuShape

@Composable
internal fun ItemContextMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    isRemoteTarget: Boolean,
    onCopy: () -> Unit,
    onSendToDevice: () -> Unit,
    onDownload: () -> Unit,
    item: RemoteFileItem? = null,
    onOpen: () -> Unit = {},
    onSelect: () -> Unit = {},
    anchor: ContextMenuAnchor? = null,
) {
    val mutations = LocalExplorerMutations.current
    val itemInspector = LocalExplorerItemInspector.current
    val browseTarget = LocalExplorerBrowseTarget.current
    var infoOpen by remember { mutableStateOf(false) }
    var checksumOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var moveOpen by remember { mutableStateOf(false) }
    var shareLinkOpen by remember { mutableStateOf(false) }
    var remoteDeleteOpen by remember { mutableStateOf(false) }
    var renameText by remember(item?.id) { mutableStateOf(TextFieldValue(item?.name.orEmpty())) }
    val traits = LocalAppTheme.current.traits
    val menuShape = themedMenuShape()
    val family = explorerIconFamily()
    val iconTint = if (traits.orbitalHome && LocalKineticStyle.current == KineticStyle.JADED_STEEL) {
        KineticStyleLook.steel
    } else MaterialTheme.colorScheme.primary
    @Composable
    fun MenuGlyph(icon: ExplorerIcon, tint: Color = iconTint) {
        Icon(explorerIcon(icon, family), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
    val favorites by FileApexServices.settings.explorerFavoritesStore.favorites.collectAsState()
    val local = item != null && !isRemoteTarget && mutations != null
    val changeable = local && !ExternalFolders.isInPhotos(item.absolutePath)
    PointerMenu(
        expanded = expanded,
        anchor = anchor,
        onDismissRequest = onDismissRequest,
        shape = menuShape
    ) {
        if (item != null) {
            DropdownMenuItem(
                text = { Text(stringRes("open")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Open) },
                onClick = {
                    onDismissRequest()
                    onOpen()
                }
            )
        }
        if (item != null && local) LocalFileMenuExtras(item, onDismissRequest) { MenuGlyph(it) }
        DropdownMenuItem(
            text = { Text(stringRes("copy_action")) },
            leadingIcon = { MenuGlyph(ExplorerIcon.Copy) },
            onClick = {
                onDismissRequest()
                onCopy()
            }
        )
        if (changeable && PlatformFeatures.movesLocalFiles(currentPlatformLabel())) {
            DropdownMenuItem(
                text = { Text(stringRes("move_action")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Move) },
                onClick = {
                    onDismissRequest()
                    moveOpen = true
                }
            )
        }
        DropdownMenuItem(
            text = { Text(stringRes("send_to")) },
            leadingIcon = { MenuGlyph(ExplorerIcon.SendTo) },
            onClick = {
                onDismissRequest()
                onSendToDevice()
            }
        )
        if (local && !item.isDirectory && guestLinkOffered()) {
            DropdownMenuItem(
                text = { Text(stringRes("share_link_action")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.SendTo) },
                onClick = {
                    onDismissRequest()
                    shareLinkOpen = true
                }
            )
        }
        if (isRemoteTarget) {
            DropdownMenuItem(
                text = { Text(stringRes("download")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Download) },
                onClick = {
                    onDismissRequest()
                    onDownload()
                }
            )
        }
        if (item != null && !isRemoteTarget) {
            val starred = item.absolutePath in favorites
            DropdownMenuItem(
                text = { Text(stringRes(if (starred) "unfavorite" else "favorite")) },
                leadingIcon = { MenuGlyph(if (starred) ExplorerIcon.FavoriteOn else ExplorerIcon.Favorite) },
                onClick = {
                    onDismissRequest()
                    FileApexServices.settings.explorerFavoritesStore.toggle(item.absolutePath)
                }
            )
        }
        if (item != null && mutations != null && (changeable || isRemoteTarget)) {
            DropdownMenuItem(
                text = { Text(stringRes("rename")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Rename) },
                onClick = {
                    onDismissRequest()
                    // Pre-select the name without its extension so typing replaces just the stem.
                    val stem = item.name.substringBeforeLast('.', item.name).length
                    renameText = TextFieldValue(item.name, TextRange(0, stem))
                    renameOpen = true
                }
            )
        }
        if (changeable) {
            val zip = item.name.endsWith(".zip", ignoreCase = true)
            DropdownMenuItem(
                text = { Text(stringRes(if (zip) "uncompress" else "compress")) },
                leadingIcon = { MenuGlyph(if (zip) ExplorerIcon.Uncompress else ExplorerIcon.Compress) },
                onClick = {
                    onDismissRequest()
                    if (zip) mutations.uncompress(item) else mutations.compress(item)
                }
            )
        }
        if (item != null) {
            DropdownMenuItem(
                text = { Text(stringRes("get_info")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Info) },
                onClick = {
                    onDismissRequest()
                    if (itemInspector != null && browseTarget != null) {
                        itemInspector(item, isRemoteTarget, browseTarget, onSendToDevice)
                    } else {
                        infoOpen = true
                    }
                }
            )
        }
        if (local && !item.isDirectory) {
            DropdownMenuItem(
                text = { Text(stringRes("checksum_sha256")) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Info) },
                onClick = {
                    onDismissRequest()
                    checksumOpen = true
                }
            )
        }
        if ((changeable || isRemoteTarget) && item != null && mutations != null) {
            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringRes("delete"), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { MenuGlyph(ExplorerIcon.Delete, MaterialTheme.colorScheme.error) },
                onClick = {
                    onDismissRequest()
                    // Local deletes go to the trash and can be undone; a remote one is confirmed first.
                    if (isRemoteTarget) remoteDeleteOpen = true else mutations.delete(item)
                }
            )
        }
    }
    if (shareLinkOpen && item != null) {
        GuestDropDialog(File(item.absolutePath), onDismiss = { shareLinkOpen = false })
    }
    if (remoteDeleteOpen && item != null && mutations != null) {
        RemoteDeleteConfirm(item.name, onDismiss = { remoteDeleteOpen = false }, onConfirm = { remoteDeleteOpen = false; mutations.delete(item) })
    }
    if (moveOpen && item != null && mutations != null) {
        MoveToFolderDialog(item, item.name, onDismiss = { moveOpen = false }) { mutations.move(item, it) }
    }
    if (infoOpen && item != null) ItemInfoDialog(item, local) { infoOpen = false }
    if (checksumOpen && item != null) ItemChecksumDialog(item) { checksumOpen = false }
    if (renameOpen && item != null && mutations != null) {
        ItemNameDialog(
            titleKey = "rename",
            text = renameText,
            onTextChange = { renameText = it },
            onDismiss = { renameOpen = false },
            onConfirm = { renameOpen = false; mutations.rename(item, renameText.text) }
        )
    }
}

@Composable
private fun ItemInfoDialog(item: RemoteFileItem, local: Boolean, onClose: () -> Unit) {
    var details by remember(item.absolutePath) { mutableStateOf<LocalFileDetails?>(null) }
    if (local) {
        LaunchedEffect(item.absolutePath) {
            details = withContext(Dispatchers.IO) {
                cancellableCatching("ItemContextMenu readLocalFileDetails") { readLocalFileDetails(item.absolutePath) }.getOrNull()
            }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.name) },
        text = {
            Text(
                (listOf(item.absolutePath, formatBytes(item.sizeBytes), item.mimeType) +
                    ExplorerItemLabels.detailLines(details, item.lastModified))
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
            )
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringRes("close")) }
        }
    )
}

/** Install where this build may install a package ([ApkInstallPolicy]), then the system handoffs for one local item ([LocalFileActions]). */
@Composable
private fun LocalFileMenuExtras(item: RemoteFileItem, onDismissRequest: () -> Unit, glyph: @Composable (ExplorerIcon) -> Unit) {
    if (ApkInstallPolicy.route(item.name, true, !isDesktopHost(), FileApexServices.managedByStore) != ApkInstallRoute.None) {
        val installScope = rememberCoroutineScope()
        DropdownMenuItem(
            text = { Text(stringRes("install")) },
            leadingIcon = { glyph(ExplorerIcon.Download) },
            onClick = {
                onDismissRequest()
                installScope.launch(Dispatchers.IO) { installLocalPackage(item.absolutePath) }
            }
        )
    }
    val files = if (item.isDirectory) 0 else 1
    LocalFileActions.available(isDesktopHost(), files = files, folders = 1 - files)
        .filter { it in LocalFileActions.handoffs }
        .forEach { action ->
            DropdownMenuItem(
                text = { Text(stringRes(LocalFileActions.labelKey(action))) },
                leadingIcon = {
                    glyph(
                        when (action) {
                            LocalFileAction.Share -> ExplorerIcon.SendTo
                            LocalFileAction.ShowInFileManager -> ExplorerIcon.Folder
                            LocalFileAction.CopyPath -> ExplorerIcon.Copy
                            else -> ExplorerIcon.Open
                        }
                    )
                },
                onClick = {
                    onDismissRequest()
                    runLocalHandoff(action, listOf(item))
                }
            )
        }
}
