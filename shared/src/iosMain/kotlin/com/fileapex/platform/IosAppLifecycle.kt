package com.fileapex.platform

import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.presence.AppLifecyclePresence
import com.fileapex.domain.presence.BackgroundPresenceServices
import com.fileapex.domain.presence.PresenceForegroundRefresh
import com.fileapex.network.FileApexMdnsAdvertiser
import com.fileapex.network.ServerLifecycleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIBackgroundTaskInvalid

/** Tells the rest of the app when the iPhone app is in front, and gives paired devices a hello and a goodbye. */
object IosAppLifecycle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var installed = false

    private val presence = AppLifecyclePresence(
        rebuildServer = {
            withContext(Dispatchers.IO) {
                ServerLifecycleManager.stop()
                ServerLifecycleManager.ensureRunning()
            }
        },
        readvertise = {
            if (ServerLifecycleManager.isRunning) {
                val identity = loadLocalIdentity()
                BackgroundPresenceServices.onShareServerStarted(identity.sharePort, identity.deviceId)
            }
        },
        onForeground = {
            PresenceForegroundRefresh.onAppForegrounded()
        },
        stopAdvertising = { FileApexMdnsAdvertiser.stop() },
        onBackground = PresenceForegroundRefresh::onAppBackgrounded,
        sayGoodbye = {
            if (FileApexServices.isDatabaseReady()) FileApexServices.presenceMonitor.sayGoodbyeToOnlinePeers()
        }
    )

    fun install() {
        if (installed) return
        installed = true
        ServerLifecycleManager.reuseAddress = true
        LocalNetworkAccess.openSettings = ::openAppSettings
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { scope.launch { presence.becameActive() } }
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { enterBackground() }
        if (UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive) scope.launch { presence.becameActive() }
    }

    /** The goodbye needs the network after the app has left the screen, so it runs inside a background task. */
    private fun enterBackground() {
        val application = UIApplication.sharedApplication
        var task = UIBackgroundTaskInvalid
        task = application.beginBackgroundTaskWithExpirationHandler { application.endBackgroundTask(task) }
        scope.launch {
            try {
                presence.enteredBackground()
            } finally {
                application.endBackgroundTask(task)
            }
        }
    }
}
