package com.fileapex.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.fileapex.di.FileApexServices
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.i18n.AppI18n
import com.fileapex.util.cancellableCatching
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

/**
 * The one Drop Files box on macOS, Windows and Linux. Opened from the menu bar or tray, or on the Mac under the
 * pointer by a file drag ([summonAt]). All state is touched on the Swing thread; the disk is read on [Dispatchers.IO].
 */
object DesktopDropFilesBox {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    private val staging = DesktopDropBoxStagingState()
    private var frame: JFrame? = null
    private var shown = false
    private var persistTimer: Timer? = null
    private var expiryJob: Job? = null
    private var locateJob: Job? = null
    private var notify: (TrayActionMessage) -> Unit = {}
    private var keepAwake: suspend (suspend () -> Unit) -> Unit = { it() }

    private var entriesUi by mutableStateOf<List<DesktopStagedEntry>>(emptyList())
    private var selectedUi by mutableStateOf<Set<String>>(emptySet())
    private var targetsUi by mutableStateOf<List<String>>(emptyList())
    private var devicesUi by mutableStateOf<List<DesktopTrayDeviceSnapshot>>(emptyList())
    private var isSendingUi by mutableStateOf(false)
    private var isPinnedUi by mutableStateOf(false)
    private var isDragOverUi by mutableStateOf(false)
    private var pickerOpenUi by mutableStateOf(false)

    /** [onMessage] shows a send result (Mac toast, tray balloon); [aroundSend] keeps the Mac awake while sending. */
    fun install(onMessage: (TrayActionMessage) -> Unit, aroundSend: suspend (suspend () -> Unit) -> Unit = { it() }) {
        notify = onMessage
        keepAwake = aroundSend
        scope.launch(Dispatchers.IO) { cancellableCatching("DesktopDropFilesBox clear holding") { DesktopDropHolding.app.clearAll() } }
    }

    fun updateDevices(devices: List<DesktopTrayDeviceSnapshot>) {
        SwingUtilities.invokeLater {
            val countChanged = devicesUi.size != devices.size
            devicesUi = devices
            if (pickerOpenUi && countChanged) fitHeight()
            val known = devices.mapTo(HashSet()) { it.id }
            val kept = staging.targetDeviceIds.filter { it in known }
            if (kept != staging.targetDeviceIds) {
                staging.setTargets(kept)
                sync()
            }
        }
    }

    /** From the menu bar or tray: takes focus, like any window the person asked for. No [deviceIds]: the last choice. */
    fun open(deviceIds: List<String>) {
        SwingUtilities.invokeLater {
            staging.openedByDrag = false
            if (!shown) {
                prepareFresh(staging.targetsForOpen(deviceIds, devicesUi))
                staging.rememberTargets()
            }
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
                prepareFresh(staging.targetsForSummon(devicesUi))
                staging.openedByDrag = true
                window.setSize(DesktopDropBoxBoundsStore.DEFAULT_WIDTH_PX, DesktopDropBoxBoundsStore.heightForFiles(0))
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
            val inside = shown && window.bounds.contains(awtPoint)
            val closes = shown && staging.closesWhenDragEnds(inside, FileApexServices.settings.dropFiles.closeWhenDragEndsElsewhere.value)
            staging.openedByDrag = false
            if (closes) close()
        }
    }

    fun close() {
        SwingUtilities.invokeLater {
            val window = frame ?: return@invokeLater
            persistFrameNow()
            pickerOpenUi = false
            if (DesktopPlatformPaths.isMacOs() && window.isVisible) {
                DesktopMacTrayBridge.orderDropFilesWindow(window, front = false, activate = false)
            } else {
                window.isVisible = false
            }
            shown = false
            staging.openedByDrag = false
            clearItems()
            sync()
        }
    }

    fun dispose() {
        SwingUtilities.invokeLater {
            persistFrameNow()
            persistTimer?.stop()
            expiryJob?.cancel()
            frame?.dispose()
            frame = null
            shown = false
            clearItems()
        }
    }

    /** Empties the box; holding copies of its items are deleted. */
    private fun clearItems() {
        forget(staging.stagedEntries)
        staging.clear()
    }

    /** Items that left the box: their holding copies go. Files anywhere else are never touched. */
    private fun forget(entries: List<DesktopStagedEntry>) = releaseCopies(entries.map { it.path })

    private fun releaseCopies(paths: List<String>) {
        val holding = DesktopDropHolding.app
        val copies = paths.filter(holding::owns)
        if (copies.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            copies.forEach { path -> cancellableCatching("DesktopDropFilesBox release holding copy") { holding.release(path) } }
        }
    }

    private fun prepareFresh(deviceIds: List<String>) {
        clearItems()
        staging.setTargets(deviceIds)
        setPickerOpen(false)
        sync()
    }

    private fun present(window: JFrame, activate: Boolean) {
        if (DesktopPlatformPaths.isMacOs()) {
            if (!window.isVisible) {
                window.isAutoRequestFocus = activate
                window.isVisible = true
                DesktopMacTrayBridge.floatDropFilesWindow(window)
                DesktopMacTrayBridge.attachDropPromises(
                    window,
                    DesktopDropHolding.app.root,
                    onDragOver = { over -> SwingUtilities.invokeLater { isDragOverUi = over } },
                    onFile = { path -> SwingUtilities.invokeLater { stagePromisedFile(path) } },
                    onFailed = { SwingUtilities.invokeLater { notify(TrayActionMessage(AppI18n.t("drop_files_promise_failed"), true)) } }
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
        refreshItems()
    }

    private fun sync() {
        if (entriesUi.size != staging.stagedEntries.size) fitHeight()
        entriesUi = staging.stagedEntries
        selectedUi = staging.selectedPaths
        targetsUi = staging.targetDeviceIds
        isSendingUi = staging.isSending
        isPinnedUi = staging.isPinned
        scheduleExpiry()
    }

    /**
     * Wakes when the oldest item's hour is up. A sleeping computer pauses this wait, so [refreshItems] also drops
     * expired items whenever the box is shown, activated or the pointer comes in.
     */
    private fun scheduleExpiry() {
        expiryJob?.cancel()
        val due = staging.nextExpiryMs() ?: return
        expiryJob = scope.launch {
            delay((due - System.currentTimeMillis()).coerceAtLeast(0L))
            dropExpiredItems()
        }
    }

    private fun dropExpiredItems() {
        val expired = staging.dropExpired(System.currentTimeMillis())
        if (expired.isEmpty()) return
        forget(expired)
        sync()
    }

    /** Drops expired items and follows renamed or moved files; the pointer coming in runs it before any drag out. */
    private fun refreshItems() {
        dropExpiredItems()
        if (locateJob?.isActive == true || staging.stagedEntries.none { it.identity != null }) return
        locateJob = scope.launch { followFiles() }
    }

    private suspend fun followFiles() {
        val entries = staging.stagedEntries
        val found = withContext(Dispatchers.IO) { DesktopDropBoxStagingState.locate(entries) }
        val before = staging.stagedEntries
        forget(staging.applyWhereabouts(found))
        if (staging.stagedEntries != before) sync()
    }

    private fun ensureFrame(): JFrame {
        frame?.let { return it }
        val composePanel = ComposePanel().apply {
            background = java.awt.Color(DesktopTrayStyle.BACKGROUND_RGB)
            setContent {
                val dragOutMoves by FileApexServices.settings.dropFiles.dragOutMoves.collectAsState()
                Box(Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Enter) refreshItems()
                        }
                    }
                }) {
                    DropFilesBoxContent(
                        ui = DropFilesBoxUi(
                            entries = entriesUi,
                            selectedPaths = selectedUi,
                            destinationText = DesktopDropBoxStagingState.destinationLabel(targetsUi, devicesUi, AppI18n.t("choose_devices")) { count ->
                                AppI18n.plural("n_destinations", count, count.toString())
                            },
                            hasTargets = targetsUi.isNotEmpty(),
                            devices = devicesUi,
                            targetIds = targetsUi,
                            isPickerOpen = pickerOpenUi,
                            isSending = isSendingUi,
                            isPinned = isPinnedUi,
                            isDragOver = isDragOverUi,
                            dragOutMoves = dragOutMoves
                        ),
                        actions = DropFilesBoxActions(
                            onTogglePin = {
                                staging.isPinned = !staging.isPinned
                                sync()
                            },
                            onPickerOpenChange = ::setPickerOpen,
                            onToggleTarget = { id ->
                                staging.toggleTarget(id)
                                sync()
                            },
                            onDragOverChange = { isDragOverUi = it },
                            onFilesDropped = ::stageDroppedPaths,
                            onRemovePath = { path ->
                                forget(staging.stagedEntries.filter { it.path == path })
                                staging.removePath(path)
                                sync()
                            },
                            onSelect = { path, toggle, range ->
                                staging.select(path, toggle, range)
                                sync()
                            },
                            dragOutPaths = { path -> staging.dragOutPaths(path) },
                            onDraggedOut = ::afterDragOut,
                            onDragOutMovesChange = { FileApexServices.settings.dropFiles.setDragOutMoves(it) },
                            onCancel = ::cancel,
                            onSend = ::send
                        )
                    )
                }
            }
        }
        return JFrame(AppI18n.t("drop_files")).apply {
            defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            isAlwaysOnTop = true
            isResizable = true
            minimumSize = Dimension(DesktopDropBoxBoundsStore.MIN_WIDTH_PX, DesktopDropBoxBoundsStore.MIN_HEIGHT_PX)
            contentPane = composePanel
            addWindowListener(object : WindowAdapter() {
                override fun windowActivated(e: WindowEvent?) = refreshItems()

                override fun windowClosing(e: WindowEvent?) {
                    staging.isPinned = false
                    sync()
                    close()
                }
            })
            addComponentListener(object : ComponentAdapter() {
                override fun componentMoved(e: ComponentEvent?) = schedulePersist()
                override fun componentResized(e: ComponentEvent?) = schedulePersist()
            })
        }.also { frame = it }
    }

    private fun cancel() {
        when {
            staging.isSending -> TransferActivityGuard.cancelActiveTransfers()
            staging.isPinned -> {
                clearItems()
                sync()
            }
            else -> close()
        }
    }

    private fun send() {
        val ids = staging.targetDeviceIds
        val paths = staging.stagedPaths
        if (staging.isSending || paths.isEmpty()) return
        if (ids.isEmpty()) {
            setPickerOpen(true)
            return
        }
        staging.rememberTargets()
        staging.isSending = true
        sync()
        scope.launch {
            locateJob?.join()
            followFiles()
            val current = staging.stagedPaths
            if (current.isEmpty()) {
                staging.isSending = false
                sync()
                return@launch
            }
            var message: TrayActionMessage? = null
            keepAwake { message = withContext(Dispatchers.Default) { sendTrayDropFiles(ids, current) } }
            message?.let(notify)
            staging.isSending = false
            if (staging.isPinned) {
                clearItems()
                sync()
            } else {
                close()
            }
        }
    }

    /** A promised file landed in the holding folder; one arriving after the box closed is not kept. */
    private fun stagePromisedFile(path: String) {
        if (!shown) {
            releaseCopies(listOf(path))
            return
        }
        stageDroppedPaths(listOf(path))
    }

    private fun stageDroppedPaths(paths: List<String>) {
        scope.launch {
            val entries = withContext(Dispatchers.IO) { DesktopDropBoxStagingState.inspect(paths, System.currentTimeMillis()) }
            staging.append(entries)
            sync()
        }
    }

    /**
     * A file dragged out in Move mode is gone from its place once the file manager moved it; it leaves the box then.
     * A lookup started during the drag may already have followed it to where it was moved, so it is matched by
     * identity as well as by path.
     */
    private fun afterDragOut(paths: List<String>) {
        val dragged = staging.stagedEntries.filter { it.path in paths }
        scope.launch {
            locateJob?.join()
            val gone = withContext(Dispatchers.IO) { DesktopDropBoxStagingState.missing(dragged.map { it.path }) }.toSet()
            val goneKeys = dragged.filter { it.path in gone }.mapNotNullTo(HashSet()) { it.identity?.key }
            val leaving = staging.stagedEntries.filter { entry -> entry.path in gone || entry.identity?.key?.let(goneKeys::contains) == true }
            if (leaving.isEmpty()) return@launch
            forget(leaving)
            staging.removePaths(leaving.map { it.path })
            sync()
        }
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
        window.setSize(DesktopDropBoxBoundsStore.DEFAULT_WIDTH_PX, DesktopDropBoxBoundsStore.heightForFiles(0))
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
        val height = DesktopDropBoxBoundsStore.heightFor(staging.stagedEntries.size, devicesUi.size.takeIf { pickerOpenUi }, titleBar)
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
