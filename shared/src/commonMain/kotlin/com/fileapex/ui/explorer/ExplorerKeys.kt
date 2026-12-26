package com.fileapex.ui.explorer

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.TextFieldValue
import com.fileapex.platform.isDesktopHost
import com.fileapex.platform.isMacHost
import com.fileapex.presentation.BrowseTarget

enum class ExplorerKeyCommand { Delete, Rename, SelectAll, Copy, Cut, Paste, NewFolder, Up, Open }

/** Desktop file manager keys. The shortcut key is Command on macOS and Control elsewhere. */
internal object ExplorerKeyMap {
    fun resolve(key: Key, ctrl: Boolean, meta: Boolean, shift: Boolean, isMac: Boolean): ExplorerKeyCommand? {
        val shortcut = if (isMac) meta && !ctrl else ctrl && !meta
        return when {
            shortcut && shift -> ExplorerKeyCommand.NewFolder.takeIf { key == Key.N }
            shortcut -> when (key) {
                Key.A -> ExplorerKeyCommand.SelectAll
                Key.C -> ExplorerKeyCommand.Copy
                Key.X -> ExplorerKeyCommand.Cut
                Key.V -> ExplorerKeyCommand.Paste
                // Finder moves to the trash with Command+Delete; a Mac laptop has no forward Delete key.
                Key.Backspace -> ExplorerKeyCommand.Delete.takeIf { isMac }
                else -> null
            }
            ctrl || meta || shift -> null
            else -> when (key) {
                Key.Delete -> ExplorerKeyCommand.Delete
                Key.F2 -> ExplorerKeyCommand.Rename
                Key.Enter, Key.NumPadEnter -> ExplorerKeyCommand.Open
                Key.Backspace -> ExplorerKeyCommand.Up
                else -> null
            }
        }
    }
}

/**
 * Takes keyboard focus when the listing is clicked and runs [ExplorerKeyMap] commands. A focused text field handles its
 * own keys first, so typing in the filter never reaches these.
 */
@Composable
internal fun ExplorerScope.explorerKeys(): Modifier {
    val focus = remember { FocusRequester() }
    if (!isDesktopHost()) return Modifier
    return Modifier
        .focusRequester(focus)
        .focusable()
        .pointerInput(focus) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) focus.requestFocus()
                }
            }
        }
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val command = ExplorerKeyMap.resolve(event.key, event.isCtrlPressed, event.isMetaPressed, event.isShiftPressed, isMacHost())
            command != null && run(command)
        }
}

private fun ExplorerScope.run(command: ExplorerKeyCommand): Boolean = with(inputs) { with(frame) {
    val shown = visibleDirectories + visibleFiles
    val selected = shown.filter { it.id in state.selectedFileIds }
    val local = target is BrowseTarget.Local
    val remote = target is BrowseTarget.Remote
    val picking = onPickFiles != null
    when (command) {
        ExplorerKeyCommand.SelectAll -> viewModel.selection.selectAll(shown)
        ExplorerKeyCommand.Open -> viewModel.activateFile(selected.singleOrNull() ?: return false)
        ExplorerKeyCommand.Up -> if (state.canNavigateUp) viewModel.navigateUp() else return false
        ExplorerKeyCommand.Copy -> if (selected.isNotEmpty() && !picking) viewModel.copySelected() else return false
        ExplorerKeyCommand.Cut -> if (selected.isNotEmpty() && (local || remote) && !picking) viewModel.copySelected(cut = true) else return false
        ExplorerKeyCommand.Paste -> if (state.canPaste && !picking) viewModel.pasteHere() else return false
        ExplorerKeyCommand.Delete -> if (selected.isNotEmpty() && local && !picking) viewModel.mutations.deleteSelected() else return false
        ExplorerKeyCommand.Rename -> if (selected.isNotEmpty() && (local || remote) && !picking) renameRequest = selected else return false
        ExplorerKeyCommand.NewFolder -> if (onNewFolder != null && !picking) newFolderName = TextFieldValue() else return false
    }
    true
} }
