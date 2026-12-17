package com.fileapex.platform

import com.fileapex.data.settings.DropFilesDragMode
import com.fileapex.di.FileApexServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Opens the Mac Drop Files box under the pointer during a file drag in another app, by the person's Drop Files
 * choice. The native drag watch runs only while that choice is not Off.
 */
internal object DesktopMacDragSummon {
    private const val PHASE_STARTED = 0
    private const val PHASE_ENDED = 2

    private data class Choice(val mode: DropFilesDragMode, val showDelayMs: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings get() = FileApexServices.settings
    private var started = false

    @Volatile
    private var choice = Choice(DropFilesDragMode.Off, 0)

    // Drag callbacks arrive on the AppKit main thread, the wait timer on [scope]; the session itself is synchronized.
    @Volatile
    private var session: DesktopDragSummonSession? = null
    @Volatile
    private var lastPoint = java.awt.Point()

    // A strong reference: JNA drops callback proxies nobody holds, and the native side would call a dead one.
    private val callback = FileDragCallback { phase, x, y, shiftHeld -> onFileDrag(phase, x, y, shiftHeld != 0) }

    fun start() {
        if (started) return
        val native = DesktopMacTrayBridge.native ?: return
        started = true
        native.fileapex_tray_set_file_drag_callback(callback)
        scope.launch {
            combine(settings.dropFiles.dragMode, settings.dropFiles.showDelayMs, ::Choice).distinctUntilChanged().collect { latest ->
                choice = latest
                native.fileapex_tray_set_file_drag_watch((latest.mode != DropFilesDragMode.Off).toNativeFlag())
            }
        }
    }

    // Stamped on arrival so drag events and the wait timer share one clock.
    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    private fun onFileDrag(phase: Int, x: Double, y: Double, shiftHeld: Boolean) {
        val timeMs = nowMs()
        lastPoint = screenPoint(x, y)
        if (phase == PHASE_ENDED) {
            session = null
            DesktopDropFilesBox.fileDragEnded(screenPoint(x, y))
            return
        }
        val open = if (phase == PHASE_STARTED) {
            val current = choice
            val started = DesktopDragSummonSession(current.mode, current.showDelayMs).also { session = it }
            started.onStart(x, y, timeMs, shiftHeld).also { startWaitTimer(started) }
        } else {
            session?.onMove(x, y, timeMs, shiftHeld) ?: false
        }
        if (open) DesktopDropFilesBox.summonAt(lastPoint)
    }

    /**
     * With a wait, the box opens once the pointer has rested that long, and a pointer at rest sends no events, so a
     * timer checks. Each move starts the rest over, so the timer sleeps again until the new rest could be long enough.
     */
    private fun startWaitTimer(started: DesktopDragSummonSession) {
        if (started.msUntilOpen(nowMs()) == null) return
        scope.launch {
            while (session === started) {
                val waitMs = started.msUntilOpen(nowMs()) ?: return@launch
                if (waitMs > 0) {
                    delay(waitMs)
                } else {
                    if (started.onWaitElapsed(nowMs())) DesktopDropFilesBox.summonAt(lastPoint)
                    return@launch
                }
            }
        }
    }

    private fun screenPoint(x: Double, y: Double) = DesktopDropBoxBoundsStore.awtPointFromCocoa(
        x,
        y,
        java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds.height
    )
}
