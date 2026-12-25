package com.fileapex

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Desktop
import com.fileapex.data.db.createFileApexDatabase
import com.fileapex.data.settings.DesktopLayoutMode
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.data.settings.createAppSettings
import com.fileapex.di.FileApexServices
import com.fileapex.network.DesktopShareServerController
import com.fileapex.domain.presence.PresenceForegroundRefresh
import com.fileapex.platform.DesktopAppIcon
import com.fileapex.platform.DesktopCrashHandler
import com.fileapex.platform.DesktopJvmStartup
import com.fileapex.platform.DesktopLifecycleLog
import com.fileapex.platform.DesktopMacTrayBridge
import com.fileapex.platform.DesktopMacWindowChrome
import com.fileapex.platform.DesktopMacWindowClosePolicy
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.platform.MacLaunchSplash
import com.fileapex.platform.DesktopScreenGeometry
import com.fileapex.platform.DesktopTraySupport
import androidx.compose.ui.graphics.toArgb
import com.fileapex.ui.theme.windowBackdrop
import com.fileapex.data.settings.AppTheme
import com.fileapex.platform.DesktopWindowBoundsStore
import com.fileapex.platform.MacActivationPolicy
import com.fileapex.platform.MacOsExtensionRegistrar
import com.fileapex.platform.DesktopWindowsBackdrop
import com.fileapex.ui.devices.DeviceCardSlotHeight
import com.fileapex.ui.devices.DeviceListToAddGap
import com.fileapex.ui.ThemeDeviceIconPreloader
import com.fileapex.update.FileApexAppVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.withContext

import com.fileapex.domain.share.IncomingSharePayload
import com.fileapex.domain.launch.DesktopLaunchInbox
import com.fileapex.domain.launch.DesktopLaunchRequest
import com.fileapex.cli.ipc.CliIpcDaemon
import com.fileapex.platform.DesktopBootstrap
import com.fileapex.platform.DesktopHeadless
import com.fileapex.platform.DesktopServiceMode
import com.fileapex.platform.DesktopSingleInstance
import com.fileapex.platform.DesktopUriHandler
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/** The window size is remembered per theme; Carousel's key is versioned so a new default takes effect once. */
private fun sizeKey(theme: AppTheme): String = if (theme == AppTheme.CAROUSEL) "CAROUSEL_2" else theme.name

private val DesktopWindowCompactWidth = 560.dp

/** Below this the rail and the cards fight over a few letters per line; the window cannot be made narrower than it. */
private val DesktopWindowMinWidth = 520.dp
private val DesktopWindowExpandedWidth = 1200.dp
private val DesktopWindowMinHeight = 560.dp
private val DesktopWindowMaxHeight = 900.dp

fun main(codePageArgs: Array<String>) {
    if (!isCliInvocation(codePageArgs)) com.fileapex.util.LogRedaction.install()
    if (com.fileapex.platform.GraphicsWatcher.runIfRequested(codePageArgs)) return
    DesktopCrashHandler.install()
    val args = com.fileapex.platform.DesktopLaunchArguments.forThisProcess(codePageArgs)
    // Must be set before any AWT/AppKit initialization so macOS adopts dark chrome on first paint.
    DesktopMacWindowChrome.applySystemAppearanceEarly()
    com.fileapex.platform.ThreadTuning.apply()
    try {
        if (isCliInvocation(args)) {
            if (com.fileapex.platform.DesktopPlatformPaths.isWindows()) {
                com.fileapex.platform.DesktopWindowsConsole.attachConsole()
            }
            com.fileapex.cli.CliRunner.run(if (args.isEmpty()) arrayOf("help") else args)
            return
        }
        if (DesktopServiceMode.isRequested(args)) {
            runService(DesktopLaunchRequest(args = args.toList(), cwd = System.getProperty("user.dir"), activate = false))
            return
        }
        val atSignIn = com.fileapex.platform.DesktopAutostart.isAutostartLaunch(args)
        val launch = DesktopLaunchRequest(
            args = args.filterNot { it.equals(com.fileapex.platform.DesktopAutostart.FLAG, ignoreCase = true) },
            cwd = System.getProperty("user.dir"), activate = !atSignIn,
            display = com.fileapex.platform.DesktopDisplayEnv.capture(System::getenv)
        )
        val serviceEnabled = DesktopServiceMode.supportedOn(DesktopPlatformPaths.desktopOs) &&
            com.fileapex.platform.BackgroundServiceInstaller.forThisUser().isEnabled()
        if (DesktopServiceMode.launchAsService(args, DesktopPlatformPaths.desktopOs, serviceEnabled)) {
            runService(launch)
            return
        }
        try {
            if (DesktopSingleInstance.start(DesktopPlatformPaths.applicationSupportDirectory(), launch, DesktopServiceMode.windowOwnerReceive(DesktopLaunchInbox.live::offer)) == null) return
        } catch (e: IOException) {
            System.err.println("FileApex: ${e.message}")
            exitProcess(1)
        }
        DesktopBootstrap.begin { DesktopJvmStartup.onMainEntry(atSignIn, args.toList()) }

        // A start at sign-in opens the window minimized (it stays in the taskbar), not in front of the user's work.
        com.fileapex.platform.DesktopAutostart.launchedAtSignIn = atSignIn
        Thread {
            runCatching { com.fileapex.platform.BootLaunchPreference.syncFromSettings() }
        }.apply { isDaemon = true; name = "autostart-sync" }.start()
        startDesktopApplication()
    } catch (t: Throwable) {
        DesktopCrashHandler.handleCrash(Thread.currentThread(), t)
        throw t
    }
}

/**
 * The background service: owns everything with no window, and opens the window when a normal launch asks for it. A launch
 * that found no service running becomes it and hands itself to the same receiver, so its window opens inside the service.
 */
private fun runService(launch: DesktopLaunchRequest) {
    if (!DesktopServiceMode.supportedOn(DesktopPlatformPaths.desktopOs)) {
        System.err.println("FileApex: --headless is available on Linux and macOS only.")
        exitProcess(2)
    }
    DesktopCrashHandler.windowless = true
    if (DesktopPlatformPaths.isMacOs() && !MacActivationPolicy.forThisProcess().hideDockIcon()) DesktopLifecycleLog.log("service: the Dock icon could not be hidden")
    val service = DesktopHeadless()
    DesktopHeadless.active = service
    val receive = DesktopServiceMode.headlessOwnerReceive(DesktopLaunchInbox.live::offer, ServiceWindow::open) { DesktopTraySupport.showMainWindow() }
    val owner = try {
        DesktopSingleInstance.start(DesktopPlatformPaths.applicationSupportDirectory(), launch) { request ->
            // The first request is this process becoming the owner; its window is opened once the service is up, so a start with no display still serves.
            request === launch || receive(request)
        }
    } catch (e: IOException) {
        System.err.println("FileApex: the service could not start: ${e.message}")
        exitProcess(3)
    } ?: return
    DesktopBootstrap.begin(DesktopJvmStartup::onHeadlessEntry)
    Runtime.getRuntime().addShutdownHook(Thread({ service.stopAndWait(SERVICE_STOP_WAIT_MS) }, "FileApex-ServiceStop"))
    if (!receive(launch)) System.err.println("FileApex: the window could not be opened, the service keeps running without it.")
    try {
        service.run()
    } finally {
        owner.close()
    }
    exitProcess(0)
}

private const val SERVICE_STOP_WAIT_MS = 8_000L

/** Opens the window inside the service process on request; closing it returns to the service with the window gone. */
private object ServiceWindow {
    private val open = AtomicBoolean(false)

    fun open(request: DesktopLaunchRequest): Boolean {
        if (open.get()) return true
        com.fileapex.platform.DesktopDisplayEnv.apply(request.display, System::getenv, com.fileapex.platform.DesktopDisplayEnv::setProcessEnv)
        if (!com.fileapex.platform.DesktopDisplayEnv.sessionHasDisplay({ request.display[it] ?: System.getenv(it) })) return false
        com.fileapex.platform.DesktopDisplayEnv.markDisplayReady()
        if (!open.compareAndSet(false, true)) return true
        Thread({
            try {
                DesktopJvmStartup.prepareWindow()
                if (DesktopPlatformPaths.isMacOs() && !MacActivationPolicy.forThisProcess().showDockIcon()) DesktopLifecycleLog.log("service: the Dock icon could not be shown")
                startDesktopApplication(serviceOwned = true)
            } catch (t: Throwable) {
                // Thread boundary: a window that cannot start must not take the service down or look like a service crash.
                DesktopLifecycleLog.logFailure("window could not start inside the service", t)
            } finally {
                open.set(false)
                if (DesktopPlatformPaths.isMacOs()) MacActivationPolicy.forThisProcess().hideDockIcon()
            }
        }, "FileApex-Window").start()
        return true
    }
}

private fun isCliInvocation(args: Array<String>): Boolean {
    val appPath = System.getProperty("jpackage.app-path").orEmpty().lowercase()
    if (appPath.endsWith("fileapexcli.exe") || appPath.endsWith("fileapex.cmd")) {
        return true
    }
    val command = ProcessHandle.current().info().command().orElse("").lowercase()
    if (command.endsWith("fileapexcli.exe")) {
        return true
    }
    val first = args.firstOrNull()?.lowercase() ?: return false
    return first in setOf(
        "help", "-h", "--help", "dash", "dashboard",
        "devices", "alias", "send", "clip", "queue", "service", "pair", "pending", "accept", "decline", "--version", "-v"
    )
}

private fun startDesktopApplication(serviceOwned: Boolean = false) {
    MacLaunchSplash.show()
    // Decode Freestyle/Flux PNGs off the UI thread while the window comes up.
    ThemeDeviceIconPreloader.startFor(createAppSettings().appearance.iconStyle.value)

    // Mac: never System.exit when Compose scope ends, native tray + share server keep running.
    application(exitProcessOnExit = !DesktopPlatformPaths.isMacOs() && !serviceOwned) {
        var servicesReady by remember { mutableStateOf(FileApexServices.isBootstrapComplete) }
        var mainWindowVisible by remember { mutableStateOf(true) }
        var desktopIncomingShare by remember { mutableStateOf<IncomingSharePayload?>(null) }
        val launchRequests by DesktopLaunchInbox.live.pending.collectAsState()

        LaunchedEffect(Unit) {
            val t0 = System.nanoTime()
            if (!servicesReady) {
                FileApexServices.awaitBootstrap()
            }
            servicesReady = true
            DesktopLifecycleLog.log(
                "Main: servicesReady after ${(System.nanoTime() - t0) / 1_000_000L}ms await"
            )
        }

        LaunchedEffect(servicesReady) {
            if (!servicesReady) return@LaunchedEffect
            withContext(Dispatchers.IO) { CliIpcDaemon.start() }
            launch(Dispatchers.Default) {
                com.fileapex.platform.DesktopLaunchCoordinators.shared.runOnce()
            }
        }

        LaunchedEffect(mainWindowVisible) {
            if (!mainWindowVisible || !DesktopPlatformPaths.isWindows()) return@LaunchedEffect
            runCatching {
                val desktop = Desktop.getDesktop()
                if (desktop.isSupported(Desktop.Action.APP_REQUEST_FOREGROUND)) {
                    desktop.requestForeground(true)
                }
            }
        }

        val savedBounds = remember { DesktopWindowBoundsStore.loadValidated() }
        val deviceCountFlow = remember(servicesReady) {
            if (servicesReady) {
                FileApexServices.deviceRepository.observeDevices()
                    .map { it.size }
                    .distinctUntilChanged()
            } else {
                flowOf(0)
            }
        }
        val deviceCount by deviceCountFlow.collectAsState(initial = 0)
        val layoutModeFlow = remember(servicesReady) {
            if (servicesReady) {
                FileApexServices.settings.desktop.layoutMode
            } else {
                flowOf(DesktopLayoutMode.Compact)
            }
        }
        val desktopLayoutMode by layoutModeFlow.collectAsState(initial = DesktopLayoutMode.Compact)
        val uiStyleFlow = remember(servicesReady) {
            if (servicesReady) {
                FileApexServices.settings.desktop.uiStyle
            } else {
                flowOf(DesktopUiStyle.Standard)
            }
        }
        val desktopUiStyle by uiStyleFlow.collectAsState(initial = DesktopUiStyle.Standard)
        val defaultBootstrapSize = DpSize(
            width = DesktopWindowCompactWidth,
            height = DesktopWindowMinHeight
        )
        val initialSize = savedBounds?.toDpSize()?.let { it.copy(width = it.width.coerceAtLeast(DesktopWindowMinWidth)) } ?: defaultBootstrapSize
        val initialPosition = savedBounds?.toWindowPosition()
            ?: if (DesktopPlatformPaths.isWindows()) {
                WindowPosition(Alignment.Center)
            } else {
                DesktopScreenGeometry.primaryTopLeftPosition()
            }

        val windowState = rememberWindowState(
            width = initialSize.width,
            height = initialSize.height,
            position = initialPosition,
            isMinimized = com.fileapex.platform.DesktopAutostart.launchedAtSignIn
        )

        val themeFlow = remember(servicesReady) {
            if (servicesReady) FileApexServices.settings.appearance.theme else flowOf(null)
        }
        val appTheme by themeFlow.collectAsState(initial = null)
        var sizedTheme by remember { mutableStateOf<AppTheme?>(null) }
        val fileManagerWindow = rememberFileManagerWindow(windowState, appTheme, windowState.isMinimized)
        // Each theme keeps its own window size; switching themes restores the size last used with that theme.
        LaunchedEffect(appTheme) {
            val theme = appTheme ?: return@LaunchedEffect
            if (fileManagerWindow.persistable) sizedTheme?.let { DesktopWindowBoundsStore.persistSize(sizeKey(it), windowState.size) }
            val remembered = DesktopWindowBoundsStore.loadSize(sizeKey(theme))
            if (remembered != null) {
                windowState.size = remembered.copy(width = remembered.width.coerceAtLeast(DesktopWindowMinWidth))
            } else if (theme == AppTheme.CAROUSEL) {
                // Wide 16:9 the first time (the saved key is versioned so a changed default applies once); the size left behind is already saved under the previous theme.
                windowState.size = DpSize(1024.dp, 576.dp)
            }
            sizedTheme = theme
        }

        LaunchedEffect(servicesReady, deviceCount, desktopLayoutMode) {
            if (!servicesReady) return@LaunchedEffect
            if (!DesktopWindowBoundsStore.hasValidSaved()) {
                windowState.size = preferredWindowSize(
                    deviceCount = deviceCount,
                    layoutMode = desktopLayoutMode
                )
            }
        }

        LaunchedEffect(windowState) {
            @OptIn(FlowPreview::class)
            snapshotFlow {
                Triple(windowState.size, windowState.position, windowState.isMinimized)
            }
                .distinctUntilChanged()
                .debounce(400)
                .collect { (size, position, minimized) ->
                    if (!minimized && fileManagerWindow.persistable) {
                        DesktopWindowBoundsStore.persist(size, position)
                        sizedTheme?.let { DesktopWindowBoundsStore.persistSize(sizeKey(it), size) }
                    }
                }
        }

        fun persistWindowBounds() {
            if (!windowState.isMinimized) {
                val (size, position) = fileManagerWindow.boundsToPersist()
                DesktopWindowBoundsStore.persist(size, position)
                sizedTheme?.let { DesktopWindowBoundsStore.persistSize(sizeKey(it), size) }
            }
        }

        fun shutdownDesktop() {
            DesktopLifecycleLog.log("shutdownDesktop")
            val started = System.nanoTime()
            fun step(name: String) = DesktopLifecycleLog.log("shutdown: $name done after ${(System.nanoTime() - started) / 1_000_000}ms")
            persistWindowBounds()
            step("window bounds")
            com.fileapex.cloud.DesktopAuthCoordinator.cancelPending()
            if (com.fileapex.di.FileApexServices.isDatabaseReady()) {
                kotlinx.coroutines.runBlocking { com.fileapex.di.FileApexServices.presenceMonitor.sayGoodbyeToOnlinePeers() }
            }
            step("goodbye to peers")
            DesktopShareServerController.shutdownForQuit()
            step("share server")
            DesktopTraySupport.dispose()
            DesktopUriHandler.stop()
            DesktopSingleInstance.stopLiveForwarding()
            CliIpcDaemon.stop()
            step("tray, uri, forwarding, cli")
        }

        /** In the service the window is only a view: closing it leaves the share server, presence and the CLI running. */
        fun closeToService() {
            DesktopLifecycleLog.log("window closed, the service keeps running")
            persistWindowBounds()
            DesktopTraySupport.dispose()
            exitApplication()
        }

        fun quitDesktop() {
            if (serviceOwned) {
                closeToService()
                DesktopHeadless.active?.requestStop()
                return
            }
            com.fileapex.platform.GraphicsFallback.live.markCleanExit()
            shutdownDesktop()
            if (DesktopPlatformPaths.isMacOs()) {
                DesktopMacTrayBridge.requestAppTerminate()
            } else {
                exitApplication()
            }
        }

        DisposableEffect(Unit) {
            com.fileapex.platform.DesktopAppQuit.handler = ::quitDesktop
            onDispose { com.fileapex.platform.DesktopAppQuit.handler = null }
        }

        Window(
            onCloseRequest = {
                DesktopLifecycleLog.log("onCloseRequest")
                if (DesktopTraySupport.handleCloseRequest()) return@Window
                if (serviceOwned) closeToService() else quitDesktop()
            },
            title = "FileApex",
            state = windowState,
            // Mac: never bind Compose visible to hide, sole Window hidden => application{} exits (#1897).
            // Windows: visible=false is the supported hide-to-tray path (CMP #2928).
            visible = if (DesktopPlatformPaths.isMacOs()) true else mainWindowVisible,
        ) {
            // Configure seamless macOS full-window content before first frame so no white titlebar flashes.
            remember(window) {
                DesktopMacWindowChrome.apply(window)
                window.minimumSize = java.awt.Dimension(DesktopWindowMinWidth.value.toInt(), DesktopWindowMinHeight.value.toInt())
                true
            }
            LaunchedEffect(window) {
                DesktopMacWindowChrome.apply(window)
                fileManagerWindow.window = window
            }
            LaunchedEffect(window, appTheme) {
                val backdrop = java.awt.Color((appTheme ?: AppTheme.DEFAULT).windowBackdrop().toArgb())
                window.background = backdrop
                window.contentPane.background = backdrop
            }
            // Light shell first so splash hide + tray attach are not stuck behind Kinetic/PNG
            // first composition (that path was ~6 to 10s of Dock bounce / frozen splash).
            var mountApp by remember { mutableStateOf(false) }
            var launchRoutingReady by remember { mutableStateOf(false) }

            LaunchedEffect(window, mountApp) {
                // The tray and window-policy setup blocks the UI thread, so it runs after the app's first frame.
                if (!mountApp) return@LaunchedEffect
                withFrameNanos { }
                DesktopAppIcon.loadTrayImage()?.let { window.iconImage = it }
                if (DesktopPlatformPaths.isMacOs()) {
                    DesktopMacWindowClosePolicy.install(window)
                }
                DesktopTraySupport.attachMainWindow(
                    window = window,
                    onShowWindow = {
                        if (!DesktopPlatformPaths.isMacOs()) mainWindowVisible = true
                    },
                    onHideWindow = {
                        if (!DesktopPlatformPaths.isMacOs()) mainWindowVisible = false
                    },
                ) {
                    quitDesktop()
                }
                if (DesktopPlatformPaths.isMacOs()) {
                    DesktopMacTrayBridge.installAppLifecycle()
                }
                launchRoutingReady = true
            }

            val nextLaunch = launchRequests.firstOrNull()
            LaunchedEffect(servicesReady, launchRoutingReady, nextLaunch?.id, desktopIncomingShare?.sessionId) {
                val input = nextLaunch ?: return@LaunchedEffect
                if (!servicesReady || !launchRoutingReady || (input.share != null && desktopIncomingShare != null)) return@LaunchedEffect
                if (input.activate) {
                    mainWindowVisible = true
                    windowState.isMinimized = false
                    DesktopTraySupport.showMainWindow()
                    window.toFront()
                    window.requestFocus()
                }
                input.share?.let { desktopIncomingShare = it }
                input.uris.forEach { text ->
                    val uri = java.net.URI(text)
                    if (uri.scheme.equals("fileapex", true) && uri.host == "friend")
                        com.fileapex.friends.ui.FriendsUi.openWithInvite(text)
                    else if (!DesktopUriHandler.handleOAuthCallback(uri))
                        println("Desktop launch: unsupported app URI")
                }
                DesktopLaunchInbox.live.consume(input.id)
            }

            LaunchedEffect(window) {
                withFrameNanos { }
                DesktopLifecycleLog.log("Main: first light frame")
                repeat(2) { withFrameNanos { } }
                delay(500)
                com.fileapex.platform.GraphicsFallback.live.markHealthy()
                // The splash stays up until the app's first frame; this only guards against a stuck start.
                delay(15_000)
                MacLaunchSplash.hide()
            }

            LaunchedEffect(window, servicesReady) {
                if (!servicesReady) return@LaunchedEffect
                val t0 = System.nanoTime()
                val iconsReady = withContext(Dispatchers.Default) {
                    ThemeDeviceIconPreloader.awaitReady()
                }
                DesktopLifecycleLog.log(
                    "Main: theme icons ready=${iconsReady} " +
                        "after ${(System.nanoTime() - t0) / 1_000_000L}ms"
                )
                mountApp = true
            }

            LaunchedEffect(mountApp, mainWindowVisible) {
                if (!mountApp || !mainWindowVisible) return@LaunchedEffect
                withFrameNanos { }
                DesktopLifecycleLog.log("Main: first App frame")
                MacLaunchSplash.hide()
                DesktopShareServerController.start()
                // Let the window take input before LAN/clipboard/cloud storm.
                repeat(2) { withFrameNanos { } }
                delay(350)
                DesktopLifecycleLog.log("Main: ui interactive")
                com.fileapex.platform.DesktopCrashHandler.startupComplete = true
                FileApexServices.presenceMonitor.markUiInteractive()
                withContext(Dispatchers.Default) {
                    PresenceForegroundRefresh.onAppForegrounded()
                }
                MacOsExtensionRegistrar.registerOnLaunchDeferred()
                withContext(Dispatchers.IO) { com.fileapex.platform.LinuxDesktopIntegration.ensureInstalled() }
                withContext(Dispatchers.IO) { com.fileapex.platform.NativeHostRegistration.registerOnLaunch() }
            }

            LaunchedEffect(window, desktopUiStyle) {
                if (!DesktopPlatformPaths.isWindows()) return@LaunchedEffect
                val fluent = desktopUiStyle == DesktopUiStyle.WindowsFluent
                DesktopWindowsBackdrop.applyMica(window, fluent)
            }

            Box(modifier = Modifier.fillMaxSize()) {
                if (!servicesReady || !mountApp) {
                    // Same colour as the launch splash so the hand-off to the app is not visible.
                    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF122A2A)))
                } else {
                    val desktopClipboardOptInSender by com.fileapex.platform.DesktopClipboardOptInState.pendingSender.collectAsState()
                    val desktopOpenNoteId by com.fileapex.platform.DesktopOpenNoteRequest.pendingNoteId.collectAsState()
                    val desktopOpenDeviceId by com.fileapex.platform.DesktopOpenDeviceRequest.pendingDeviceId.collectAsState()

                    App(
                        hasStoragePermission = true,
                        hasUnrestrictedBattery = true,
                        onRequestStoragePermission = {},
                        onOpenStorageSettings = {},
                        onRequestBatteryUnrestricted = {},
                        onStartShareServer = DesktopShareServerController::start,
                        onStopShareServer = DesktopShareServerController::stop,
                        onExitApp = { quitDesktop() },
                        appVersionName = FileApexAppVersion.NAME,
                        incomingShare = desktopIncomingShare,
                        onIncomingShareConsumed = { desktopIncomingShare = null },
                        pendingClipboardOptInSender = desktopClipboardOptInSender,
                        onClipboardOptInConsumed = { com.fileapex.platform.DesktopClipboardOptInState.consume() },
                        pendingOpenNoteId = desktopOpenNoteId,
                        onOpenNoteRequestConsumed = { com.fileapex.platform.DesktopOpenNoteRequest.consume() },
                        pendingOpenDeviceId = desktopOpenDeviceId,
                        onOpenDeviceRequestConsumed = { com.fileapex.platform.DesktopOpenDeviceRequest.consume() },
                        desktopTopInset = DesktopMacWindowChrome.topContentInsetDp().dp
                    )
                }
                if (DesktopPlatformPaths.isMacOs()) {
                    WindowDraggableArea(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(DesktopMacWindowChrome.topContentInsetDp().dp)
                            .align(Alignment.TopStart)
                    ) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }

    }
}

private fun preferredWindowSize(deviceCount: Int, layoutMode: DesktopLayoutMode): DpSize {
    val chromeHeight = 286.dp
    val cardSlots = deviceCount + 1
    val height = (
        chromeHeight +
            DeviceCardSlotHeight * cardSlots +
            DeviceListToAddGap
        ).coerceIn(DesktopWindowMinHeight, DesktopWindowMaxHeight)
    val width = when (layoutMode) {
        DesktopLayoutMode.Compact -> DesktopWindowCompactWidth
        DesktopLayoutMode.Expanded -> DesktopWindowExpandedWidth
    }
    return DpSize(width = width, height = height)
}
