package com.fileapex.cloud

import com.fileapex.platform.log.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.fileapex.cloud.diagnostics.DiagnosticsCloudRelay
import com.fileapex.cloud.drive.DriveRelayCoordinator
import com.fileapex.data.bulletin.BulletinCloudPush
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.domain.presence.PresenceBackgroundWake
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.platform.BatteryBulletinCoordinator
import com.fileapex.platform.FileApexAndroidBootstrap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Silent FCM data handler, wakes Doze'd instances for targeted peer health checks (Path A).
 * No notification channel; high-priority data-only payloads per [FcmWakeProtocol].
 */
class FileApexFcmMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(Dispatchers.Default)

    override fun onCreate() {
        FirebaseGate.ensure(applicationContext)
        super.onCreate()
        if (FileApexAndroidBootstrap.ensureInitialized(applicationContext)) {
            BatteryBulletinCoordinator.onProcessStartFromWake(applicationContext)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val type = data[FcmWakeProtocol.Keys.TYPE] ?: data[FcmWakeProtocol.KEY_TYPE]
        val lock = (data[FcmWakeProtocol.KEY_SEALED] ?: data[FcmWakeProtocol.Keys.CIPHERTEXT])?.let(ClipboardE2ee::formatOf).orEmpty()
        Log.i(TAG, "FCM received type=$type lock=$lock keys=${data.keys.joinToString()}")
        serviceScope.launch {
            if (!FileApexAndroidBootstrap.ensureInitialized(applicationContext)) {
                Log.e(TAG, "FCM dropped type=$type - process not initialized")
                return@launch
            }
            val opened = com.fileapex.cloud.NotePushCrypto.unseal(data)
            if (opened == null) {
                Log.e(TAG, "FCM dropped type=$type - sealed content could not be opened")
                return@launch
            }
            dispatch(opened, type)
        }
    }

    private suspend fun dispatch(data: Map<String, String>, type: String?) {
        val sourceDeviceId = data[FcmWakeProtocol.Keys.SOURCE_DEVICE_ID]
            ?: data[FcmWakeProtocol.KEY_SOURCE_DEVICE_ID]
        when {
            FcmWakeCoordinator.isPresenceWake(type) -> handlePresenceWake(data)
            FcmWakeCoordinator.isDiagnosticsWake(type) -> handleDiagnosticsWake(data)
            FcmWakeCoordinator.isDeviceRemoved(type) -> com.fileapex.cloud.device.DeviceIdentity.onKicked()
            FcmWakeCoordinator.isNoteInline(type) -> {
                Log.i(TAG, "Bulletin item received from $sourceDeviceId")
                FileApexServices.bulletinSyncEngineOrNull()?.let { BulletinCloudPush.receive(data, it) }
            }
            FcmWakeCoordinator.isDriveRelay(type) -> {
                Log.i(TAG, "Drive relay pointer from $sourceDeviceId")
                DriveRelayCoordinator.onFcmRelayPointer()
            }
            FcmWakeCoordinator.isClipboardShare(type) -> {
                Log.i(TAG, "Clipboard share from $sourceDeviceId")
                com.fileapex.domain.clipboard.ClipboardShareCoordinator.applyFcmInbound(
                    senderDeviceId = sourceDeviceId.orEmpty(),
                    senderDeviceName = data[FcmWakeProtocol.Keys.SENDER_DEVICE_NAME]
                        ?: data[FcmWakeProtocol.KEY_SENDER_DEVICE_NAME].orEmpty(),
                    senderPublicKey = data[FcmWakeProtocol.Keys.SENDER_PUBLIC_KEY]
                        ?: data[FcmWakeProtocol.KEY_SENDER_PUBLIC_KEY].orEmpty(),
                    ciphertext = data[FcmWakeProtocol.Keys.CIPHERTEXT]
                        ?: data[FcmWakeProtocol.KEY_CIPHERTEXT].orEmpty(),
                    capturedAtEpochMs = data[FcmWakeProtocol.Keys.CAPTURED_AT]
                        ?: data[FcmWakeProtocol.KEY_CAPTURED_AT]
                )
            }
            FcmWakeCoordinator.isClipboardAck(type) -> {
                val receiver = sourceDeviceId.orEmpty()
                val capturedAt = (data[FcmWakeProtocol.Keys.CAPTURED_AT] ?: data[FcmWakeProtocol.KEY_CAPTURED_AT])
                    ?.toLongOrNull() ?: 0L
                Log.i(TAG, "Clipboard ack from $receiver")
                com.fileapex.domain.clipboard.ClipboardAckTracker.onAck(receiver, capturedAt)
            }
            FcmWakeCoordinator.isClipboardOptInRequest(type) -> {
                val senderName = data[FcmWakeProtocol.Keys.SENDER_DEVICE_NAME]
                    ?: data[FcmWakeProtocol.KEY_SENDER_DEVICE_NAME]
                    ?: com.fileapex.i18n.AppI18n.t("paired_device")
                val senderDeviceId = data[FcmWakeProtocol.Keys.SOURCE_DEVICE_ID]
                    ?: data[FcmWakeProtocol.KEY_SOURCE_DEVICE_ID]
                    ?: ""
                val cipher = data[FcmWakeProtocol.Keys.CIPHERTEXT]
                val pubKey = data[FcmWakeProtocol.Keys.SENDER_PUBLIC_KEY]
                if (!cipher.isNullOrBlank() && !pubKey.isNullOrBlank()) {
                    val epoch = (data[FcmWakeProtocol.Keys.CAPTURED_AT] ?: "0").toLongOrNull() ?: 0L
                    com.fileapex.domain.clipboard.ClipboardPendingOptInStore.setPending(
                        com.fileapex.domain.clipboard.ClipboardSendRequest(
                            senderDeviceId = senderDeviceId,
                            senderDeviceName = senderName,
                            senderPublicKey = pubKey,
                            ciphertext = cipher,
                            capturedAtEpochMs = epoch
                        )
                    )
                }
                com.fileapex.platform.notifyClipboardOptInRequested(senderName)
            }
            else -> Log.w(TAG, "FCM ignored unknown type=$type")
        }
    }

    private fun handlePresenceWake(data: Map<String, String>) {
        Log.i(TAG, "Presence wake received from ${data[FcmWakeProtocol.KEY_SOURCE_DEVICE_ID]}")
        com.fileapex.platform.ShareServerRestartCoordinator.restoreFromExternalWake(
            applicationContext,
            "fcm_presence_wake"
        )
        ServerLifecycleManager.ensureRunning { logMessage, error ->
            if (error != null) {
                Log.e(TAG, logMessage, error)
            } else {
                Log.i(TAG, logMessage)
            }
        }
        PresenceBackgroundWake.onRemoteWakeSignal(data[FcmWakeProtocol.KEY_SOURCE_DEVICE_ID])
    }

    private fun handleDiagnosticsWake(data: Map<String, String>) {
        val sessionId = data[FcmWakeProtocol.KEY_SESSION_ID].orEmpty()
        Log.i(
            TAG,
            "Diagnostics wake session=$sessionId from ${data[FcmWakeProtocol.KEY_SOURCE_DEVICE_ID]}"
        )
        com.fileapex.platform.ShareServerRestartCoordinator.restoreFromExternalWake(
            applicationContext,
            "fcm_diagnostics_wake"
        )
        ServerLifecycleManager.ensureRunning { logMessage, error ->
            if (error != null) {
                Log.e(TAG, logMessage, error)
            } else {
                Log.i(TAG, logMessage)
            }
        }
        DiagnosticsCloudRelay.onDiagnosticsWake(sessionId)
    }

    override fun onNewToken(token: String) {
        FcmTokenRegistrar.onTokenRefreshed(token)
    }

    companion object {
        private const val TAG = "FileApexFcmMessaging"
    }
}
