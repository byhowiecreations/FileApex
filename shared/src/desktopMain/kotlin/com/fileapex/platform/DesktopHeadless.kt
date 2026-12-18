package com.fileapex.platform

import com.fileapex.cli.ipc.CliIpcDaemon
import com.fileapex.di.FileApexServices
import com.fileapex.domain.presence.PresenceForegroundRefresh
import com.fileapex.network.DesktopShareServerController
import com.fileapex.util.cancellableCatching
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking

/**
 * The service run loop: waits for the services, starts the share server, presence and the CLI, then parks until it is
 * stopped. It never touches a window toolkit, the tray or the clipboard watcher; the window is opened on request by the
 * launcher that owns the Compose code. Whatever happens, [shutdown] runs once before [run] returns or throws.
 */
class DesktopHeadless(
    private val awaitServices: suspend () -> Unit = { FileApexServices.awaitBootstrap() },
    private val startShareServer: () -> Unit = DesktopShareServerController::start,
    private val startPresence: suspend () -> Unit = {
        FileApexServices.presenceMonitor.markUiInteractive()
        PresenceForegroundRefresh.onServiceStarted()
    },
    private val startCliIpc: () -> Unit = { CliIpcDaemon.start() },
    private val startLaunchWork: () -> Unit = {
        Thread(DesktopLaunchCoordinators.shared::runOnce, "FileApex-LaunchWork").apply { isDaemon = true }.start()
    },
    private val announceReady: () -> Unit = { SystemdNotify.ready() },
    private val shutdown: () -> Unit = ::stopServices
) {
    private val stopRequested = CountDownLatch(1)
    private val shutDown = AtomicBoolean(false)
    private val finished = CountDownLatch(1)

    fun run() {
        try {
            if (stopRequested.count > 0L) {
                runBlocking {
                    awaitServices()
                    startShareServer()
                    startPresence()
                }
                startCliIpc()
                startLaunchWork()
                announceReady()
                stopRequested.await()
            }
        } finally {
            stopOnce()
        }
    }

    fun requestStop() = stopRequested.countDown()

    /** For a signal handler: true once the shutdown has completed, false if it is still running after [timeoutMs]. */
    fun stopAndWait(timeoutMs: Long): Boolean {
        requestStop()
        return finished.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun stopOnce() {
        if (shutDown.compareAndSet(false, true)) {
            try { shutdown() } finally { finished.countDown() }
        } else {
            finished.await()
        }
    }

    companion object {
        /** The service this process runs, or null when the process owns a window app. */
        @Volatile var active: DesktopHeadless? = null

        /** Peers are told goodbye while the database is still open, then the listeners close. */
        fun stopServices() {
            cancellableCatching("DesktopHeadless: goodbye to peers") {
                if (FileApexServices.isDatabaseReady()) runBlocking { FileApexServices.presenceMonitor.sayGoodbyeToOnlinePeers() }
            }.onFailure { println("DesktopHeadless: goodbye not sent - ${it::class.simpleName}") }
            DesktopShareServerController.shutdownBlocking(fast = true)
            DesktopSingleInstance.stopLiveForwarding()
            CliIpcDaemon.stop()
            AppImageMounts.detachOwnAtExit()
        }
    }
}
