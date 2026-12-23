package com.fileapex.ui.explorer

import com.fileapex.platform.ExternalFolders
import androidx.compose.material3.ExperimentalMaterial3Api
import com.fileapex.ui.ExplorerNavigationAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CopyAll
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fileapex.i18n.AppI18n
import com.fileapex.ui.ExplorerIcon
import com.fileapex.ui.explorerIcon
import com.fileapex.i18n.stringRes
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerActionCopy
import com.fileapex.ui.theme.fileApexAccent
import com.fileapex.ui.theme.KineticStyleLook

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExplorerScope.ExplorerTopBar() {
    with(inputs) { with(frame) { with(live) {
        if (showTopBar && !embeddedInCompactShell && onRegisterRefresh == null) {
            TopAppBar(
                title = {
                    Text(
                        text = if (target is BrowseTarget.Local) {
                            state.currentPath.substringAfterLast('/').ifBlank { state.currentPath }
                        } else {
                            topBarTitle
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    ExplorerNavigationAction(
                        state = state,
                        embeddedInCompactShell = false,
                        onNavigate = {
                            if (!viewModel.handleBackNavigation()) {
                                onBack()
                            }
                        },
                        onBack = onBack
                    )
                },
                actions = {
                    ExplorerTopBarActions(
                        state = state,
                        embeddedInCompactShell = false,
                        viewModel = viewModel,
                        hasExternalRefresh = false,
                        onOpenTools = if (toolsAvailable) ({ toolsOpen = true }) else null,
                        onOpenFavorites = if (favoritesAvailable) ({ favoritesOpen = true }) else null,
                        onPickFiles = onPickFiles
                    )
                },
                colors = if (jadedOrbital) {
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        titleContentColor = KineticStyleLook.ink,
                        navigationIconContentColor = KineticStyleLook.ink,
                        actionIconContentColor = KineticStyleLook.steel
                    )
                } else {
                    TopAppBarDefaults.topAppBarColors()
                }
            )
        }
    } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExplorerScope.ExplorerCopyButtons() {
    with(inputs) { with(frame) { with(live) {
        val pick = onPickFiles
        if (showCopyFabs && pick != null) {
            ExtendedFloatingActionButton(
                onClick = { viewModel.pickSelected(pick) },
                icon = { Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = null) },
                text = { Text(stringRes("send")) },
                containerColor = fileApexAccent(),
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        } else if (showCopyFabs) {
            var remoteDeleteOpen by remember { mutableStateOf(false) }
            val selectedCount = state.selectedFileIds.size
            if (remoteDeleteOpen) {
                RemoteDeleteConfirm(
                    name = AppI18n.plural("items_count", selectedCount),
                    onDismiss = { remoteDeleteOpen = false },
                    onConfirm = { remoteDeleteOpen = false; viewModel.mutations.deleteSelected() }
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val readOnly = !state.isRemoteTarget && viewModel.selection.selectedItems().all { ExternalFolders.isInPhotos(it.absolutePath) }
                if (ExplorerSelectionBarPolicy.showDelete(selectedCount, isPicker = false, isDemo = target is BrowseTarget.Demo, readOnly = readOnly)) {
                    ExtendedFloatingActionButton(
                        // Local items go to the trash and can be restored; a remote delete is confirmed first.
                        onClick = { if (state.isRemoteTarget) remoteDeleteOpen = true else viewModel.mutations.deleteSelected() },
                        icon = { Icon(imageVector = explorerIcon(ExplorerIcon.Delete), contentDescription = null) },
                        text = { Text(stringRes("delete")) },
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                }
                if (ExplorerSelectionBarPolicy.showCut(selectedCount, state.isRemoteTarget, isPicker = false)) {
                    ExtendedFloatingActionButton(
                        onClick = { viewModel.copySelected(cut = true) },
                        icon = { Icon(imageVector = Icons.Filled.ContentCut, contentDescription = null) },
                        text = { Text(stringRes("cut_action")) },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                ExtendedFloatingActionButton(
                    onClick = viewModel::copySelected,
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null
                        )
                    },
                    text = { Text(ExplorerActionCopy.COPY_ACTION) },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
                ExtendedFloatingActionButton(
                    onClick = viewModel::onMultiCopyFabClick,
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.CopyAll,
                            contentDescription = null
                        )
                    },
                    text = { Text(ExplorerActionCopy.SEND_TO_ACTION) },
                    containerColor = fileApexAccent(),
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    } } }
}
