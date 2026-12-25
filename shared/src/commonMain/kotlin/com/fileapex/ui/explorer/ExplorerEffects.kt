package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.platform.FileApexBackHandler
import com.fileapex.platform.openLocalFile
import com.fileapex.platform.revealInFolder
import com.fileapex.ui.ExplorerHeaderCommands
import com.fileapex.ui.LocalShowsTransferBanner
import com.fileapex.ui.SendingSnackbar

@Composable
internal fun ExplorerScope.ExplorerEffects() {
    with(inputs) { with(frame) { with(live) {
    LaunchedEffect(viewModel) { viewModel.onScreenShown() }
    DisposableEffect(viewModel) {
        onDispose {
            if (viewModel.uiState.value.isSelectionMode) {
                viewModel.exitSelectionMode()
            }
        }
    }
    AccessingDeviceSnackbar(snackbarHostState, state.isRemoteTarget, state.firstListingSettled, state.deviceTitle)
    LaunchedEffect(Unit) {
        com.fileapex.platform.StorageToolsEvents.closeRequests.collect { toolsOpen = false }
    }
    LaunchedEffect(toolsAvailable) {
        com.fileapex.ui.adaptive.simple.LocalExplorerOpenToolsSignal.requests.collect { version ->
            if (version > 0 && toolsAvailable) {
                toolsOpen = true
                com.fileapex.ui.adaptive.simple.LocalExplorerOpenToolsSignal.consume(version)
            }
        }
    }
    LaunchedEffect(state.isRefreshing, viewModel) {
        onRegisterRefresh?.invoke(state.isRefreshing, viewModel::refresh)
    }
    LaunchedEffect(state.isSelectionMode, state.selectedFileIds.size, state.canPaste, viewModel, toolsAvailable, favoritesAvailable) {
        onRegisterHeaderCommands?.invoke(
            ExplorerHeaderCommandsPolicy.build(
                isSelectionMode = state.isSelectionMode,
                selectedCount = state.selectedFileIds.size,
                canPaste = state.canPaste,
                toolsAvailable = toolsAvailable,
                favoritesAvailable = favoritesAvailable,
                onEnterSelection = viewModel::enterSelectionMode,
                onExitSelection = viewModel::exitSelectionMode,
                onPaste = viewModel::pasteHere,
                onOpenTools = { toolsOpen = true },
                onOpenFavorites = { favoritesOpen = true }
            )
        )
    }
    FileApexBackHandler(enabled = backEnabled) {
        when {
            state.showMultiCopyPicker -> viewModel.dismissMultiCopyPicker()
            state.showMultiCopyIntro -> viewModel.dismissMultiCopyIntro()
            !viewModel.handleBackNavigation() -> onBack()
        }
    }
    SendingSnackbar(state.sendingMessage, snackbarHostState, LocalShowsTransferBanner.current, viewModel.copying::dismissSendingMessage)
    LaunchedEffect(state.statusMessage, state.errorMessage) {
        state.statusMessage?.let { message ->
            val downloaded = state.lastDownloadedPaths
            val undo = state.undoableMove
            if (undo != null) {
                val result = snackbarHostState.showSnackbar(message, actionLabel = undoLabel, duration = SnackbarDuration.Long)
                viewModel.dismissMessages()
                if (result == SnackbarResult.ActionPerformed) viewModel.mutations.undoMove(undo)
                return@let
            }
            if (downloaded.isEmpty()) {
                snackbarHostState.showSnackbar(message)
                viewModel.dismissMessages()
                return@let
            }
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (downloaded.size == 1) openActionLabel else showInFolderLabel,
                duration = SnackbarDuration.Long
            )
            viewModel.dismissMessages()
            if (result == SnackbarResult.ActionPerformed) {
                if (downloaded.size == 1) {
                    openLocalFile(downloaded.first())
                } else {
                    revealInFolder(downloaded.first())
                }
            }
        }
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessages()
        }
    }
    state.permanentDeleteOffer?.let { offer ->
        PermanentDeleteConfirm(offer, onDismiss = viewModel.mutations::dismissPermanentDeleteOffer, onConfirm = viewModel.mutations::deletePermanently)
    }
    } } }
}

internal object ExplorerHeaderCommandsPolicy {
    fun build(
        isSelectionMode: Boolean,
        selectedCount: Int,
        canPaste: Boolean,
        toolsAvailable: Boolean,
        favoritesAvailable: Boolean,
        onEnterSelection: () -> Unit,
        onExitSelection: () -> Unit,
        onPaste: () -> Unit,
        onOpenTools: () -> Unit,
        onOpenFavorites: () -> Unit
    ): ExplorerHeaderCommands = if (isSelectionMode) {
        ExplorerHeaderCommands(
            onSelect = onExitSelection,
            onPaste = null,
            onOpenTools = null,
            onOpenFavorites = null,
            isSelectionMode = true,
            selectedCount = selectedCount,
            onCancelSelection = onExitSelection
        )
    } else {
        ExplorerHeaderCommands(
            onSelect = onEnterSelection,
            onPaste = if (canPaste) onPaste else null,
            onOpenTools = if (toolsAvailable) onOpenTools else null,
            onOpenFavorites = if (favoritesAvailable) onOpenFavorites else null
        )
    }
}
