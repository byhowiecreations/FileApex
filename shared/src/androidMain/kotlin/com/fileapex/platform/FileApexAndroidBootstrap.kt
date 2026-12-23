package com.fileapex.platform

import android.content.Context
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.platform.log.Log
import com.fileapex.cloud.GoogleLinkCoordinator
import com.fileapex.data.db.createFileApexDatabase
import com.fileapex.data.identity.initAndroidLocalIdentity
import com.fileapex.data.settings.initAndroidAppSettings
import com.fileapex.di.FileApexServices
import com.fileapex.update.AppUpdateCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Android process bootstrap after credential storage is unlocked.
 *
 * [android.app.Application.onCreate] can return early during Direct Boot (storage locked). That
 * leaves a half-alive process that later receives [android.content.Intent.ACTION_USER_UNLOCKED],
 * boot auto-launch, or a UI start without re-running Application.onCreate, so identity /
 * Room / settings stay uninitialized and [FileShareServerService] crashes with
 * `Call initAndroidLocalIdentity(context) before loadLocalIdentity()`.
 *
 * Call [ensureInitialized] from Application, boot watchdog, MainActivity, and the share-server
 * service before any code that touches those dependencies. Safe to call repeatedly.
 */
object FileApexAndroidBootstrap {
    private const val TAG = "FileApexBootstrap"

    @Volatile
    private var fullyInitialized = false

    private val lock = Any()

    /** Launch-tier work that nothing in the synchronous init contract depends on. */
    private val deferredScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** @return true when credential storage is unlocked and process init has completed. */
    fun ensureInitialized(context: Context): Boolean {
        if (fullyInitialized && FileApexServices.isDatabaseReady()) return true
        val appContext = context.applicationContext
        if (!isUserStorageUnlocked(appContext)) {
            Log.i(TAG, "skip - user storage still locked")
            return false
        }
        synchronized(lock) {
            if (fullyInitialized && FileApexServices.isDatabaseReady()) return true
            Log.i(TAG, "Running deferred Android process init")
            initAndroidAppSettings(appContext)
            com.fileapex.i18n.applyStoredAppLanguage()
            AndroidNotificationChannels.migrateLegacyShareServerChannels(appContext)
            AndroidNotificationChannels.ensureShareServerChannel(appContext)
            initAndroidLocalIdentity(appContext)
            ServerLifecycleManager.beforeBind = AndroidSharePort::settle
            ServerLifecycleManager.afterBindFailure = AndroidSharePort::relocateNow
            com.fileapex.security.tls.TlsFrontFactory.install { com.fileapex.security.tls.AndroidTlsIdentity.store() }
            initAndroidLanConnectivity(appContext)
            initAndroidTransferReceiveNotifier(appContext)
            initAndroidDocumentThumbnails(appContext)
            initAndroidNoteReceiveNotifier(appContext)
            initAndroidClipboardOptInNotifier(appContext)
            initAndroidDriveRelayNotifier(appContext)
            com.fileapex.friends.initAndroidFriendsNotifier(appContext)
            initAndroidBriefToast(appContext)
            initAndroidStorageVolumes(appContext)
            initAndroidLocalTrash(appContext)
            initAndroidUpdateAvailableNotifier(appContext)
            if (!FileApexServices.isDatabaseReady()) {
                FileApexServices.init(createFileApexDatabase(appContext))
            }
            FileApexServices.initBulletinBoard(appContext.getDatabasePath("bulletin_board.db").absolutePath)
            initAndroidDirectShareShortcuts(appContext)
            ServiceWatchdogScheduler.syncWatchdogEnabledFromSettings(appContext)
            BootLaunchPreference.syncFromSettings()
            if (FileApexServices.settings.background.serviceWatchdog.value) {
                ShareServerKeepAliveCoordinator.registerFreezeGuardIfNeeded(appContext)
            }
            ShareServerKeepAliveCoordinator.scheduleJobIfNeeded(appContext)
            fullyInitialized = true
            launchDeferredStartup()
            ClipboardAccessibilityHealth.start()
            if (!FileApexServices.isPlayStoreBuild) {
                ClipboardShizukuAccess.start()
            }
            BatteryBulletinCoordinator.onProcessStart(appContext)
            com.fileapex.widget.WidgetEventSync.start(appContext)
            TransferProgressNotifier.start(appContext, deferredScope)
            Log.i(TAG, "Android process init complete")
            return true
        }
    }

    private fun launchDeferredStartup() {
        deferredScope.launch {
            runStartupStep("firebase gate") {
                val context = com.fileapex.data.settings.androidAppContextOrNull() ?: return@runStartupStep
                deferredScope.launch {
                    FileApexServices.settings.googleAccount.linked.collect { com.fileapex.cloud.FirebaseGate.onLinkChanged(context, it) }
                }
            }
            runStartupStep("update") { AppUpdateCoordinator.onAppLaunch() }
            runStartupStep("notices") { com.fileapex.notice.NoticeCoordinator.onAppLaunch() }
            runStartupStep("google link") { GoogleLinkCoordinator.onAppLaunch() }
            runStartupStep("fcm") { com.fileapex.cloud.FcmTokenRegistrar.start() }
            runStartupStep("drive relay") { com.fileapex.cloud.drive.DriveRelayCoordinator.onAppLaunch() }
        }
    }

    private inline fun runStartupStep(name: String, step: () -> Unit) {
        try {
            step()
        } catch (error: Exception) {
            Log.w(TAG, "deferred startup step '$name' failed: ${error.message}")
        }
    }
}
