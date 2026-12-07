package com.fileapex.platform

import com.fileapex.di.FileApexServices
import com.fileapex.domain.presence.PresenceForegroundRefresh
import com.fileapex.util.cancellableCatching
import java.awt.Window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * macOS menu-bar tray: device roster sync, send handoff, passive presence badges, battery hints.
 */
object DesktopMacTrayCoordinator {
    private val json = Json { encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var mainWindow: Window? = null
    private var observeJob: Job? = null
    private var bindJob: Job? = null
    private var installed = false
    private var nativeMainWindowBound = false
    private var onShowWindow: (() -> Unit)? = null
    private var onHideWindow: (() -> Unit)? = null
    private var lastSnapshots: List<DesktopTrayDeviceSnapshot> = emptyList()

    fun isInstalled(): Boolean = installed

    fun attachMainWindow(
        window: Window,
        onShowWindow: () -> Unit,
        onHideWindow: () -> Unit,
        onQuit: () -> Unit,
    ) {
        if (!DesktopPlatformPaths.isMacOs() || installed) return
        mainWindow = window
        this.onShowWindow = onShowWindow
        this.onHideWindow = onHideWindow

        // Must run on the AWT/AppKit thread. Background IO + DispatchQueue.main.sync
        // (inside the dylib) waits on Compose first-frame work and adds multi-second stalls.
        scope.launch(Dispatchers.Swing) {
            val t0 = System.nanoTime()
            fun ms(): Long = (System.nanoTime() - t0) / 1_000_000L
            val loaded = withContext(Dispatchers.IO) {
                DesktopMacTrayBridge.load()
            }
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: dylib load done ${ms()}ms ok=$loaded")
            if (!loaded) {
                DesktopLifecycleLog.log("DesktopMacTrayCoordinator: tray dylib load failed")
                return@launch
            }

            DesktopMacTrayBridge.installAppLifecycle()
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: lifecycle ${ms()}ms")
            DesktopMacTrayBridge.startLocalNetworkProbe()
            DesktopMacTrayBridge.registerCallbacks(
                onSend = { deviceIdsJson, filePathsJson -> handleSend(deviceIdsJson, filePathsJson) },
                onPopoverVisible = { visible ->
                    if (visible) {
                        refreshDeviceSnapshotFromTray()
                    }
                },
                onDropBoxVisible = { visible ->
                    if (visible) {
                        refreshDeviceSnapshotFromTray()
                    }
                },
                onRefreshDevices = { refreshDeviceSnapshotFromTray() },
                onPrepareDropBox = { DesktopMacTrayBridge.resyncDropBoxFrame() },
                onSendClipboard = { deviceId -> sendClipboardFromTray(deviceId) },
                onBrowseDevice = { deviceId -> browseFromTray(deviceId) },
                onPostNote = { text -> postNoteFromTray(text) },
                onCheckBatteries = { checkBatteriesFromTray() },
                onQuit = { dispatchToSwing(onQuit) },
                onShowMainWindow = { syncMainWindowOnSwing() }
            )
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: callbacks ${ms()}ms")
            DesktopMacTrayBridge.setup()
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: setup ${ms()}ms")
            com.fileapex.i18n.DesktopI18nRuntime.sync()
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: i18n sync ${ms()}ms")
            installed = true
            scheduleMainWindowBinding(window)
            startDeviceSync()
            DesktopDockTileSync.start(window)
            refreshDeviceSnapshotFromTray()
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: native tray installed ${ms()}ms")
            println("DesktopMacTrayCoordinator: native tray installed")
        }
    }

    /** Returns true when the close request was consumed (hide-to-tray). */
    fun handleCloseRequest(): Boolean {
        if (!DesktopPlatformPaths.isMacOs() || !installed) return false
        hideMainWindow()
        return true
    }

    fun hideMainWindow() {
        if (!DesktopPlatformPaths.isMacOs()) return
        DesktopLifecycleLog.log("DesktopMacTrayCoordinator: hideMainWindow (native orderOut)")
        // Never toggle AWT isVisible on Mac, Compose disposes the window panel and restore crashes.
        DesktopMacTrayBridge.hideMainWindow()
        DesktopMacTrayBridge.installAppLifecycle()
    }

    fun showMainWindow() {
        showMainWindowFromTray()
    }

    private fun dispatchToSwing(block: () -> Unit) {
        scope.launch(Dispatchers.Swing) {
            block()
        }
    }

    private fun showMainWindowFromTray() {
        DesktopMacTrayBridge.showMainWindow()
        syncMainWindowOnSwing()
    }

    private fun syncMainWindowOnSwing() {
        scope.launch(Dispatchers.Swing) {
            val window = mainWindow ?: return@launch
            if (window.isVisible) {
                window.toFront()
                window.requestFocus()
            }
        }
        // This runs inside the native tray callback on the AppKit main thread: anything that can wait stays off it (a stack sample showed it parked in a monitor for seconds, a beach ball).
        scope.launch {
            refreshDeviceSnapshotFromTray()
            PresenceForegroundRefresh.onAppForegrounded()
        }
    }

    private fun refreshDeviceSnapshotFromTray() {
        scope.launch {
            FileApexServices.presenceMonitor.refreshOnlineSnapshot()
            pushDeviceSnapshot()
        }
    }

    private fun scheduleMainWindowBinding(window: Window) {
        if (!DesktopPlatformPaths.isMacOs()) return
        bindJob?.cancel()
        bindJob = scope.launch(Dispatchers.Swing) {
            repeat(30) {
                val ptr = DesktopMacNativeWindow.nsWindowPointer(window)
                if (ptr != null) {
                    DesktopMacTrayBridge.bindMainWindow(ptr)
                    nativeMainWindowBound = true
                    DesktopMacTrayBridge.installAppLifecycle()
                    DesktopLifecycleLog.log("DesktopMacTrayCoordinator: bound NSWindow delegate")
                    println("DesktopMacTrayCoordinator: bound NSWindow delegate")
                    return@launch
                }
                delay(100)
            }
            DesktopLifecycleLog.log("DesktopMacTrayCoordinator: NSWindow bind skipped - using Compose hide-on-close")
            println("DesktopMacTrayCoordinator: NSWindow bind skipped - using Compose hide-on-close")
        }
    }

    private fun startDeviceSync() {
        if (!DesktopPlatformPaths.isMacOs()) return
        observeJob?.cancel()
        observeJob = scope.launch {
            combine(
                combine(
                    FileApexServices.deviceRepository.observeDevices(),
                    FileApexServices.presenceMonitor.reachabilityEpochMs,
                    FileApexServices.presenceMonitor.onlineDeviceIds,
                    FileApexServices.presenceMonitor.onlineSnapshotEpochMs,
                    com.fileapex.friends.FriendsHub.friends
                ) { devices, _, _, _, _ -> devices },
                DesktopTrayBatteries.readings
            ) { devices, readings -> snapshotsOf(devices, readings) }.collect { snapshots ->
                publishLocalApi()
                lastSnapshots = snapshots
                DesktopMacTrayBridge.updateDevices(json.encodeToString(snapshots))
            }
        }
    }

    private fun snapshotsOf(
        devices: List<com.fileapex.data.db.PairedDeviceEntity>,
        readings: Map<String, TrayBatteryReading>
    ): List<DesktopTrayDeviceSnapshot> = withTrayBatteries(
        orderTrayDevices(
            devices.map { device -> trayDeviceSnapshot(device, FileApexServices.presenceMonitor.isDeviceOnline(device)) } +
                friendTraySnapshots()
        ),
        readings
    )

    private suspend fun pushDeviceSnapshot() {
        val devices = FileApexServices.deviceRepository.listDevices()
        val snapshots = snapshotsOf(devices, DesktopTrayBatteries.readings.value)
        lastSnapshots = snapshots
        DesktopMacTrayBridge.updateDevices(json.encodeToString(snapshots))
    }

    private fun sendClipboardFromTray(deviceId: String) {
        scope.launch {
            DesktopMacTrayBridge.showToast(sendTrayClipboard(listOf(deviceId)).text)
        }
    }

    private fun browseFromTray(deviceId: String) {
        DesktopOpenDeviceRequest.request(deviceId)
        showMainWindowFromTray()
    }

    private fun postNoteFromTray(text: String) {
        scope.launch {
            DesktopMacTrayBridge.showToast(postTrayNote(text).text)
        }
    }

    private fun checkBatteriesFromTray() {
        scope.launch {
            DesktopMacTrayBridge.setCheckingBatteries(true)
            try {
                DesktopTrayBatteries.check(lastSnapshots)
            } finally {
                DesktopMacTrayBridge.setCheckingBatteries(false)
            }
        }
    }

    private fun publishLocalApi() {
        cancellableCatching("DesktopMacTrayCoordinator publishLocalApi") { LocalApiFile.publish(LocalApiInfo.payload(com.fileapex.data.identity.LocalIdentity.DEFAULT_SHARE_PORT)) }
    }

    private fun handleSend(deviceIdsJson: String, filePathsJson: String) {
        if (!DesktopPlatformPaths.isMacOs()) return
        scope.launch {
            val allIds = cancellableCatching("DesktopMacTrayCoordinator handleSend") {
                json.decodeFromString<List<String>>(deviceIdsJson)
            }.getOrDefault(emptyList())
            val filePaths = cancellableCatching("DesktopMacTrayCoordinator handleSend 2") {
                json.decodeFromString<List<String>>(filePathsJson)
            }.getOrDefault(emptyList())
            if (allIds.isEmpty() || filePaths.isEmpty()) return@launch
            val deviceIds = sendTrayFriends(allIds, filePaths)
            if (deviceIds.isEmpty()) {
                DesktopMacTrayBridge.showToast(com.fileapex.i18n.AppI18n.plural("n_files_sent_short", filePaths.size, filePaths.size.toString()))
                DesktopMacTrayBridge.closeDropBox()
                return@launch
            }

            DesktopMacTrayBridge.beginBackgroundActivity()
            try {
                val outcome = FileApexServices.transferQueue.sendLocalPathsOrQueue(
                    absolutePaths = filePaths,
                    deviceIds = deviceIds
                )
                val batch = outcome.batch
                val toastMessage = when {
                    outcome.hadQueue && (batch == null || batch.allFailed) -> outcome.message
                    batch?.allFailed == true -> outcome.message
                    outcome.hadQueue -> outcome.message
                    else -> com.fileapex.i18n.AppI18n.plural(
                        "n_files_sent_short",
                        filePaths.size,
                        filePaths.size.toString()
                    )
                }
                DesktopMacTrayBridge.showToast(toastMessage)
            } catch (error: kotlin.coroutines.cancellation.CancellationException) {
                throw error
            } catch (error: Exception) {
                com.fileapex.util.logFailureOnce("DesktopMacTrayCoordinator send", error)
                DesktopMacTrayBridge.showToast(error.message ?: com.fileapex.i18n.AppI18n.t("send_failed"))
            } finally {
                DesktopMacTrayBridge.endBackgroundActivity()
                DesktopMacTrayBridge.closeDropBox()
            }
        }
    }
}
