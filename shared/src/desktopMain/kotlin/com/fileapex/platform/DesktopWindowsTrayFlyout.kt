package com.fileapex.platform

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import java.awt.Dimension
import kotlin.math.ceil
import java.awt.Color
import java.awt.Point
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import com.fileapex.di.FileApexServices
import javax.swing.JDialog
import javax.swing.SwingUtilities
import javax.swing.Timer

private const val SCREEN_MARGIN_DP = 16

/**
 * Reports the menu's own drawn size, measured without the window's height limit, so the window can both shrink to
 * the Simple menu and grow for the device list. The window's preferred size is not used: it is measured before the
 * menu redraws, so a menu switched from Full to Simple while hidden kept Full's height.
 */
internal fun Modifier.reportsTrayContentSize(onSize: (IntSize) -> Unit): Modifier =
    wrapContentSize(Alignment.TopStart, unbounded = true).onSizeChanged(onSize)

/** The window size in screen units for a menu drawn at [sizePx] with [density] pixels per unit, rounded up so nothing is cut. */
internal fun trayWindowSize(sizePx: IntSize, density: Float): Dimension =
    Dimension(ceil(sizePx.width / density).toInt(), ceil(sizePx.height / density).toInt())

/** Undecorated floating JDialog hosting [DesktopWindowsTrayMenu] on Windows. */
internal class DesktopWindowsTrayFlyout(
    private val onLaunchApp: () -> Unit,
    private val onQuitApp: () -> Unit,
    private val onOpenDropBox: (deviceIds: List<String>) -> Unit,
    private val onRefreshDevices: () -> Unit,
    private val onSendClipboard: (deviceId: String) -> Unit,
    private val onBrowse: (deviceId: String) -> Unit,
    private val onPostNote: (text: String) -> Unit,
    private val onCheckBatteries: () -> Unit
) {
    private var devicesState by mutableStateOf<List<DesktopTrayDeviceSnapshot>>(emptyList())
    private var selectedIdsState by mutableStateOf<Set<String>>(emptySet())
    private var columnsState by mutableStateOf(1)
    private var checkingBatteriesState by mutableStateOf(false)
    private var pickState by mutableStateOf<TrayPick?>(null)
    private var availableHeightDp = 0
    private var lastAnchor: Point? = null
    private var contentSize: Dimension? = null

    private var hasGainedFocus = false
    private var isSettling = false
    private var lastDismissEpochMs = 0L

    private val composePanel = ComposePanel().apply {
        background = Color(DesktopTrayStyle.BACKGROUND_RGB)
        setContent {
            val style by FileApexServices.settings.dropFiles.trayMenuStyle.collectAsState()
            val density = LocalDensity.current.density
            DesktopWindowsTrayMenu(
                modifier = Modifier.reportsTrayContentSize { size -> SwingUtilities.invokeLater { fitTo(trayWindowSize(size, density)) } },
                devices = devicesState,
                selectedDeviceIds = selectedIdsState,
                columns = columnsState,
                checkingBatteries = checkingBatteriesState,
                style = style,
                pick = pickState,
                onPick = { pickState = it },
                onOpenDropFiles = {
                    dismissFlyout()
                    onOpenDropBox(emptyList())
                },
                onDeviceClick = { device ->
                    dismissFlyout()
                    onOpenDropBox(listOf(device.id))
                },
                onDeviceCtrlClick = { device ->
                    val current = selectedIdsState.toMutableSet()
                    if (device.id in current) {
                        current.remove(device.id)
                    } else {
                        current.add(device.id)
                    }
                    selectedIdsState = current
                },
                onSendClipboard = { device ->
                    dismissFlyout()
                    onSendClipboard(device.id)
                },
                onBrowse = { device ->
                    dismissFlyout()
                    onBrowse(device.id)
                },
                onPostNote = { text ->
                    dismissFlyout()
                    onPostNote(text)
                },
                onCheckBatteries = {
                    checkingBatteriesState = true
                    onCheckBatteries()
                },
                onSendMulti = {
                    val ids = selectedIdsState.toList()
                    if (ids.isNotEmpty()) {
                        dismissFlyout()
                        onOpenDropBox(ids)
                    }
                },
                onLaunchApp = {
                    dismissFlyout()
                    onLaunchApp()
                },
                onQuitApp = {
                    dismissFlyout()
                    onQuitApp()
                }
            )
        }
    }

    private val dialog = JDialog(null as java.awt.Frame?).apply {
        isUndecorated = true
        isAlwaysOnTop = true
        type = java.awt.Window.Type.POPUP
        focusableWindowState = true
        background = Color(DesktopTrayStyle.BACKGROUND_RGB)
        contentPane = composePanel

        addWindowFocusListener(object : WindowAdapter() {
            override fun windowGainedFocus(e: WindowEvent?) {
                hasGainedFocus = true
            }

            override fun windowLostFocus(e: WindowEvent?) {
                if (DesktopTrayFocusGuard.shouldDismissOnLostFocus(hasGainedFocus, isSettling)) {
                    lastDismissEpochMs = System.currentTimeMillis()
                    dismissFlyout()
                }
            }
        })
    }

    val isShowing: Boolean
        get() = dialog.isVisible

    fun toggleOrShow(anchor: Point, devices: List<DesktopTrayDeviceSnapshot>) {
        val now = System.currentTimeMillis()
        if (DesktopTrayFocusGuard.shouldIgnoreTrayClick(lastDismissEpochMs, now)) {
            return
        }
        if (dialog.isVisible) {
            dismissFlyout()
            return
        }
        show(anchor, devices)
    }

    fun show(anchor: Point, devices: List<DesktopTrayDeviceSnapshot>) {
        onRefreshDevices()
        val workArea = DesktopTrayPositioning.resolveWorkArea(anchor)
        availableHeightDp = workArea.height - SCREEN_MARGIN_DP
        devicesState = devices
        selectedIdsState = emptySet()
        checkingBatteriesState = false
        pickState = null
        columnsState = columnsFor(devices)
        hasGainedFocus = false
        isSettling = true
        lastAnchor = anchor

        val size = contentSize ?: dialog.run {
            pack()
            preferredSize
        }
        dialog.bounds = DesktopTrayPositioning.calculateBounds(anchor, size, workArea)
        dialog.isVisible = true
        dialog.toFront()
        dialog.requestFocus()

        // Windows reports a focus loss while the dialog is still activating; ignore it for this long.
        val settleTimer = Timer(180) {
            isSettling = false
        }
        settleTimer.isRepeats = false
        settleTimer.start()
    }

    /** Fits the flyout to the menu as last drawn, still anchored at the tray icon. */
    private fun fitTo(size: Dimension) {
        if (size == contentSize) return
        contentSize = size
        val anchor = lastAnchor ?: return
        if (!dialog.isVisible) return
        dialog.bounds = DesktopTrayPositioning.calculateBounds(anchor, size, DesktopTrayPositioning.resolveWorkArea(anchor))
    }

    fun dismissFlyout() {
        if (!dialog.isVisible) return
        dialog.isVisible = false
        pickState = null
        selectedIdsState = emptySet()
        hasGainedFocus = false
        isSettling = false
    }

    fun updateDevices(devices: List<DesktopTrayDeviceSnapshot>) {
        devicesState = devices
        selectedIdsState = selectedIdsState.filter { id -> devices.any { it.id == id } }.toSet()
        columnsState = columnsFor(devices)
        if (devices.any { it.batteryText.isNotEmpty() }) {
            checkingBatteriesState = false
        }
    }

    /** Called when a battery check ended with no reading at all, so the button works again. */
    fun batteryCheckFinished() {
        checkingBatteriesState = false
    }

    private fun columnsFor(devices: List<DesktopTrayDeviceSnapshot>): Int =
        trayColumnCount(devices.size, availableHeightDp, TRAY_ROW_HEIGHT_DP, TRAY_CHROME_HEIGHT_DP)

    fun dispose() {
        dismissFlyout()
        dialog.dispose()
    }
}
