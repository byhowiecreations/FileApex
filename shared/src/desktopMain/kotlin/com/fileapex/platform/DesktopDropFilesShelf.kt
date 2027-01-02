package com.fileapex.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.fileapex.i18n.AppI18n

/** The [shelf] as one surface shows it. The device list and the drag highlight belong to the surface; [onDone] closes it. */
@Composable
internal fun DropFilesShelf(
    shelf: DesktopDropShelfStore,
    surface: DropShelfSurface,
    isPickerOpen: Boolean,
    onPickerOpenChange: (Boolean) -> Unit,
    isDragOver: Boolean,
    onDragOverChange: (Boolean) -> Unit,
    onDone: () -> Unit,
    onClose: (() -> Unit)? = null
) {
    val state by shelf.state.collectAsState()
    val dragOutMoves by shelf.dragOutMoves.collectAsState()
    Box(Modifier.pointerInput(shelf) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Enter) shelf.refresh()
            }
        }
    }) {
        DropFilesBoxContent(
            ui = DropFilesBoxUi(
                entries = state.entries,
                selectedPaths = state.selectedPaths,
                destinationText = DesktopDropBoxStagingState.destinationLabel(state.targetIds, state.devices, AppI18n.t("choose_devices")) { count ->
                    AppI18n.plural("n_destinations", count, count.toString())
                },
                hasTargets = state.targetIds.isNotEmpty(),
                devices = state.devices,
                targetIds = state.targetIds,
                isPickerOpen = isPickerOpen,
                isSending = state.isSending,
                isPinned = state.isPinned,
                isDragOver = isDragOver,
                dragOutMoves = dragOutMoves
            ),
            actions = DropFilesBoxActions(
                onTogglePin = shelf::togglePin,
                onPickerOpenChange = onPickerOpenChange,
                onToggleTarget = shelf::toggleTarget,
                onDragOverChange = onDragOverChange,
                onFilesDropped = { shelf.stage(it, surface) },
                onRemovePath = shelf::remove,
                onSelect = shelf::select,
                dragOutPaths = shelf::dragOutPaths,
                onDraggedOut = shelf::afterDragOut,
                onDragOutMovesChange = shelf::changeDragOutMoves,
                onCancel = { if (shelf.cancel()) onDone() },
                onSend = { shelf.send(onChooseDevices = { onPickerOpenChange(true) }, onSent = onDone) },
                onClose = onClose
            )
        )
    }
}
