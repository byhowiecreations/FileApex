package com.fileapex.network

import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.platform.DesktopLifecycleLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Desktop/Mac process-owned share server lifecycle around [ServerLifecycleManager].
 * Includes a bound UDP wake listener so Android peers can trigger foreground refresh.
 */
object DesktopShareServerController {
    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ensureRunningJob: Job? = null
    private var wakeReceiver: UdpWakeReceiver? = null

    fun start() {
        if (ServerLifecycleManager.isRunning) {
            ensureWakeListener()
            return
        }
        if (ensureRunningJob?.isActive == true) return
        ensureRunningJob = lifecycleScope.launch {
            ServerLifecycleManager.ensureRunning(desktopLog)
            DesktopLifecycleLog.log("share server: " + if (ServerLifecycleManager.isRunning) "running on port ${loadLocalIdentity().sharePort}" else "not running")
            ensureWakeListener()
        }
    }

    fun stop() {
        ensureRunningJob?.cancel()
        ensureRunningJob = null
        wakeReceiver?.stop()
        wakeReceiver = null
        shutdownBlocking(fast = false)
    }

    /** Non-blocking quit path, do not wait on the UI thread for Ktor/mDNS teardown. */
    fun shutdownForQuit() {
        ensureRunningJob?.cancel()
        ensureRunningJob = null
        wakeReceiver?.stop()
        wakeReceiver = null
        Thread(
            {
                ServerLifecycleManager.stop(desktopLog, fast = true)
                println("DesktopShareServer: shutdown complete")
            },
            "FileApex-Shutdown"
        ).apply {
            isDaemon = true
            start()
        }
    }

    fun shutdownBlocking(fast: Boolean = false) {
        ensureRunningJob?.cancel()
        ensureRunningJob = null
        wakeReceiver?.stop()
        wakeReceiver = null
        ServerLifecycleManager.stop(desktopLog, fast = fast)
        println("DesktopShareServer: shutdown complete")
    }

    private fun ensureWakeListener() {
        if (wakeReceiver != null) return
        wakeReceiver = UdpWakeReceiver(
            onSignedWake = { bytes, host -> WakeHelloReceiver.handle(bytes, host) },
            onLog = { message -> println("DesktopShareServer: $message") }
        ).also { it.start() }
    }

    private val desktopLog: (String, Throwable?) -> Unit = { message, error ->
        if (error != null) {
            DesktopLifecycleLog.logFailure("share server: $message", error)
            println("DesktopShareServer: $message :: ${error.message}")
            error.printStackTrace()
        } else {
            println("DesktopShareServer: $message")
        }
    }
}
