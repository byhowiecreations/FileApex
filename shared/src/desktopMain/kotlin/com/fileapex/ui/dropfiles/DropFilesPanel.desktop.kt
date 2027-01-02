package com.fileapex.ui.dropfiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fileapex.i18n.stringRes
import com.fileapex.platform.DesktopDropBoxBoundsStore
import com.fileapex.platform.DesktopDropShelfStore
import com.fileapex.platform.DropFilesShelf
import com.fileapex.platform.DropShelfSurface
import com.fileapex.ui.dnd.deviceFileDropTarget
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.motion.MotionKind

private val PanelGap = 8.dp
private const val GROWS_FROM_SCALE = 0.15f
internal val DropFilesPanelSize = DpSize(340.dp, DesktopDropBoxBoundsStore.DEFAULT_HEIGHT_PX.dp)

@Composable
actual fun DropFilesPanelHost(content: @Composable () -> Unit) {
    val panel = remember { DropFilesPanelState() }
    val shelf = DesktopDropShelfStore.app
    val state by shelf.state.collectAsState()
    var pickerOpen by remember { mutableStateOf(false) }
    var dragOver by remember { mutableStateOf(false) }
    LaunchedEffect(panel.isOpen) {
        if (panel.isOpen) shelf.appPanelOpened() else pickerOpen = false
    }
    val height = DesktopDropBoxBoundsStore.heightFor(state.entries.size, state.devices.size.takeIf { pickerOpen }, titleBarPx = 0)
    CompositionLocalProvider(LocalDropFilesPanel provides panel) {
        DropFilesPanelLayout(
            panel = panel,
            size = DpSize(DropFilesPanelSize.width, height.dp),
            shelf = {
                DropFilesShelf(
                    shelf = shelf,
                    surface = DropShelfSurface.AppWindow,
                    isPickerOpen = pickerOpen,
                    onPickerOpenChange = { pickerOpen = it },
                    isDragOver = dragOver,
                    onDragOverChange = { dragOver = it },
                    onDone = panel::close,
                    onClose = panel::close
                )
            },
            content = content
        )
    }
}

/**
 * [content] with the panel over it, beside the button it grows out of. The app behind stays usable, so files can be
 * dragged from a folder list into the open panel and back.
 */
@Composable
internal fun DropFilesPanelLayout(
    panel: DropFilesPanelState,
    shelf: @Composable () -> Unit,
    size: DpSize = DropFilesPanelSize,
    content: @Composable () -> Unit
) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    var windowSize by remember { mutableStateOf(IntSize.Zero) }
    var windowOrigin by remember { mutableStateOf(Offset.Zero) }
    val focus = remember { FocusRequester() }
    val title = stringRes("drop_files")
    Box(
        Modifier.fillMaxSize().onGloballyPositioned {
            windowSize = it.size
            windowOrigin = it.positionInWindow()
        }
    ) {
        val anchor = panel.anchor?.translate(-windowOrigin) ?: Rect.Zero
        val fitted = with(density) {
            IntSize(size.width.roundToPx().coerceAtMost(windowSize.width), size.height.roundToPx().coerceAtMost(windowSize.height))
        }
        val origin = dropFilesPanelOrigin(anchor, fitted, windowSize, with(density) { PanelGap.roundToPx() })
        val growsFrom = TransformOrigin(
            (anchor.center.x - origin.x) / fitted.width.coerceAtLeast(1),
            (anchor.center.y - origin.y) / fitted.height.coerceAtLeast(1)
        )
        // Compose gives a drop to the first composed target under the pointer, whatever is drawn on top, so the panel
        // comes before the content and is raised above it.
        AnimatedVisibility(
            visible = panel.isOpen,
            modifier = Modifier.zIndex(1f).offset { origin },
            enter = scaleIn(FileApexMotion.enter(MotionKind.Scale, reduced), GROWS_FROM_SCALE, growsFrom) + FileApexMotion.fadeInSpec(reduced),
            exit = scaleOut(FileApexMotion.exit(MotionKind.Scale, reduced), GROWS_FROM_SCALE, growsFrom) + FileApexMotion.fadeOutSpec(reduced)
        ) {
            Surface(
                modifier = Modifier
                    .size(with(density) { DpSize(fitted.width.toDp(), fitted.height.toDp()) })
                    .semantics { paneTitle = title }
                    .onKeyEvent { event ->
                        val closes = event.type == KeyEventType.KeyDown && event.key == Key.Escape
                        if (closes) panel.close()
                        closes
                    }
                    .focusRequester(focus)
                    .focusable(),
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 16.dp,
                content = shelf
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
        content()
    }
}

/** Beside [anchor], on the side with the room, level with it and whole inside [window] where it fits. */
internal fun dropFilesPanelOrigin(anchor: Rect, panel: IntSize, window: IntSize, gap: Int): IntOffset {
    val onLeftRail = anchor.center.x <= window.width / 2f
    val x = if (onLeftRail) anchor.right.toInt() + gap else anchor.left.toInt() - gap - panel.width
    val y = anchor.center.y.toInt() - panel.height / 2
    fun inside(at: Int, length: Int, space: Int): Int {
        val most = (space - length - gap).coerceAtLeast(0)
        return at.coerceIn(gap.coerceAtMost(most), most)
    }
    return IntOffset(inside(x, panel.width, window.width), inside(y, panel.height, window.height))
}

@Composable
actual fun DropFilesRailItem(labelMaxWidth: Dp?) {
    val panel = LocalDropFilesPanel.current ?: return
    val shelf = DesktopDropShelfStore.app
    val state by shelf.state.collectAsState()
    var dragInWindow by remember { mutableStateOf(false) }
    var dragOver by remember { mutableStateOf(false) }
    DropFilesTile(
        label = stringRes("drop_files"),
        tooltip = stringRes("drop_files_rail_tip"),
        count = state.entries.size,
        look = dropTileLook(state.entries.size, dragInWindow, dragOver),
        isOpen = panel.isOpen,
        onClick = panel::toggle,
        labelMaxWidth = labelMaxWidth,
        modifier = Modifier
            .onGloballyPositioned { panel.anchor = it.boundsInWindow() }
            .deviceFileDropTarget(
                onHoverChange = { dragOver = it },
                onFilesDropped = { shelf.stage(it, DropShelfSurface.AppWindow) },
                onDragInWindow = { dragInWindow = it }
            )
    )
}
