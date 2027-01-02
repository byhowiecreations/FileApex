package com.fileapex.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposePanel
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JFrame
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.WindowConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing

/**
 * The one Drop Files box on macOS, Windows and Linux. Opened from the menu bar or tray, or on the Mac under the
 * pointer by a file drag ([summonAt]). Only the window is kept here, on the Swing thread; its files are
 * [DesktopDropShelfStore]'s.
 */
object DesktopDropFilesBox {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    private val shelf get() = DesktopDropShelfStore.app
    private var frame: JFrame? = null
    private var shown = false
    private var persistTimer: Timer? = null
    private var fitJob: Job? = null
    private var isDragOverUi by mutableStateOf(false)
    private var pickerOpenUi by mutableStateOf(false)

    /** From the menu bar or tray: takes focus, like any window the person asked for. No [deviceIds]: the last choice. */
    fun open(deviceIds: List<String>) {
        SwingUtilities.invokeLater {
            if (shown) shelf.keepTrayBoxOpen() else openShelf(deviceIds, byDrag = false)
            val window = ensureFrame()
            if (!shown) placeAtSavedPosition(window)
            present(window, activate = true)
        }
    }

    /** During a file drag on the Mac: centred under [awtPoint] without taking focus from the app being dragged from. */
    fun summonAt(awtPoint: Point) {
        SwingUtilities.invokeLater {
            val window = ensureFrame()
            if (!shown) {
                openShelf(emptyList(), byDrag = true)
                window.setSize(DesktopDropBoxBoundsStore.DEFAULT_WIDTH_PX, DesktopDropBoxBoundsStore.heightForFiles(shelf.state.value.entries.size))
            }
            val origin = DesktopDropBoxBoundsStore.originCenteredOn(awtPoint.x, awtPoint.y, window.width, window.height, usableArea(awtPoint))
            window.setLocation(origin)
            present(window, activate = false)
        }
    }

    /** The file drag that may have opened the box was released at [awtPoint]. */
    fun fileDragEnded(awtPoint: Point) {
        SwingUtilities.invokeLater {
            val window = frame ?: return@invokeLater
            val closes = shelf.fileDragEnded(window.bounds.contains(awtPoint), FileApexServices.settings.dropFiles.closeWhenDragEndsElsewhere.value)
            if (shown && closes) close()
        }
    }

    fun close() {
        SwingUtilities.invokeLater {
            val window = frame ?: return@invokeLater
            if (!shown) return@invokeLater
            persistFrameNow()
            pickerOpenUi = false
            if (DesktopPlatformPaths.isMacOs() && window.isVisible) {
                DesktopMacTrayBridge.orderDropFilesWindow(window, front = false, activate = false)
            } else {
                window.isVisible = false
            }
            shown = false
            shelf.trayBoxClosed()
        }
    }

    fun dispose() {
        SwingUtilities.invokeLater {
            persistFrameNow()
            persistTimer?.stop()
            fitJob?.cancel()
            frame?.dispose()
            frame = null
            if (shown) shelf.trayBoxClosed()
            shown = false
        }
    }

    private fun openShelf(deviceIds: List<String>, byDrag: Boolean) {
        shelf.openTrayBox(deviceIds, byDrag)
        setPickerOpen(false)
    }

    private fun present(window: JFrame, activate: Boolean) {
        if (DesktopPlatformPaths.isMacOs()) {
            if (!window.isVisible) {
                window.isAutoRequestFocus = activate
                window.isVisible = true
                DesktopMacTrayBridge.floatDropFilesWindow(window)
                DesktopMacTrayBridge.attachDropPromises(
                    window,
                    shelf.holdingRoot,
                    onDragOver = { over -> SwingUtilities.invokeLater { isDragOverUi = over } },
                    onFile = { path -> SwingUtilities.invokeLater { stagePromisedFile(path) } },
                    onFailed = { SwingUtilities.invokeLater { shelf.showMessage(TrayActionMessage(AppI18n.t("drop_files_promise_failed"), true)) } }
                )
            }
            DesktopMacTrayBridge.orderDropFilesWindow(window, front = true, activate = activate)
        } else {
            window.isAutoRequestFocus = activate
            window.isVisible = true
            window.toFront()
            if (activate) window.requestFocus()
        }
        shown = true
        shelf.refresh()
    }

    private fun ensureFrame(): JFrame {
        frame?.let { return it }
        val composePanel = ComposePanel().apply {
            background = java.awt.Color(DesktopTrayStyle.BACKGROUND_RGB)
            setContent {
                DropFilesShelf(
                    shelf = shelf,
                    surface = DropShelfSurface.TrayBox,
                    isPickerOpen = pickerOpenUi,
                    onPickerOpenChange = ::setPickerOpen,
                    isDragOver = isDragOverUi,
                    onDragOverChange = { isDragOverUi = it },
                    onDone = ::close
                )
            }
        }
        fitJob = scope.launch {
            var files = shelf.state.value.entries.size
            var devices = shelf.state.value.devices.size
            shelf.state.collect { now ->
                val fits = files != now.entries.size || (pickerOpenUi && devices != now.devices.size)
                files = now.entries.size
                devices = now.devices.size
                if (fits) fitHeight()
            }
        }
        return JFrame(AppI18n.t("drop_files")).apply {
            defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            isAlwaysOnTop = true
            isResizable = true
            minimumSize = Dimension(DesktopDropBoxBoundsStore.MIN_WIDTH_PX, DesktopDropBoxBoundsStore.MIN_HEIGHT_PX)
            contentPane = composePanel
            addWindowListener(object : WindowAdapter() {
                override fun windowActivated(e: WindowEvent?) = shelf.refresh()

                override fun windowClosing(e: WindowEvent?) {
                    shelf.unpin()
                    close()
                }
            })
            addComponentListener(object : ComponentAdapter() {
                override fun componentMoved(e: ComponentEvent?) = schedulePersist()
                override fun componentResized(e: ComponentEvent?) = schedulePersist()
            })
        }.also { frame = it }
    }

    /** A promised file landed in the holding folder; one arriving after the box closed is not kept. */
    private fun stagePromisedFile(path: String) {
        if (shown) shelf.stage(listOf(path), DropShelfSurface.TrayBox) else shelf.releaseCopies(listOf(path))
    }

    private fun usableArea(point: Point): Rectangle {
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
            .map { it.defaultConfiguration }
            .firstOrNull { it.bounds.contains(point) }
            ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        val b = config.bounds
        return Rectangle(b.x + insets.left, b.y + insets.top, b.width - insets.left - insets.right, b.height - insets.top - insets.bottom)
    }

    private fun placeAtSavedPosition(window: JFrame) {
        window.setSize(DesktopDropBoxBoundsStore.DEFAULT_WIDTH_PX, DesktopDropBoxBoundsStore.heightForFiles(shelf.state.value.entries.size))
        val saved = DesktopDropBoxBoundsStore.loadPosition()
        if (saved != null && GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.defaultConfiguration.bounds.contains(saved) }) {
            window.location = saved
        } else {
            window.setLocationRelativeTo(null)
        }
    }

    private fun setPickerOpen(open: Boolean) {
        if (pickerOpenUi == open) return
        pickerOpenUi = open
        fitHeight()
    }

    /**
     * Grows or shrinks the box to show its files, or every device while the device list is open, keeping its top
     * where it is unless the bottom would leave the screen. Runs only when those counts change, so a size the person
     * dragged stays until then.
     */
    private fun fitHeight() {
        val window = frame ?: return
        val area = usableArea(window.location)
        val titleBar = window.insets.top + window.insets.bottom
        val height = DesktopDropBoxBoundsStore.heightFor(shelf.state.value.entries.size, shelf.state.value.devices.size.takeIf { pickerOpenUi }, titleBar)
            .coerceAtMost(area.height)
        if (window.height == height) return
        val y = window.y.coerceAtMost(maxOf(area.y, area.y + area.height - height))
        window.setBounds(window.x, y, window.width, height)
    }

    private fun schedulePersist() {
        persistTimer?.stop()
        persistTimer = Timer(300) { persistFrameNow() }.apply { isRepeats = false; start() }
    }

    private fun persistFrameNow() {
        val window = frame ?: return
        if (!shown) return
        DesktopDropBoxBoundsStore.persistPosition(window.x, window.y)
    }
}
