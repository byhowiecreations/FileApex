package com.fileapex.platform

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching

private lateinit var driveNotifierContext: Context

fun initAndroidDriveRelayNotifier(context: Context) {
    driveNotifierContext = context.applicationContext
    if (FileApexServices.settings.notifications.driveRelayEnabled.value) {
        AndroidNotificationChannels.ensureDriveRelayChannel(driveNotifierContext)
    }
}

actual object DriveRelayNotifier {
    actual fun onDriveEnabledAndGranted() {
        FileApexServices.settings.notifications.setDriveRelayEnabled(true)
        if (::driveNotifierContext.isInitialized) {
            AndroidNotificationChannels.ensureDriveRelayChannel(driveNotifierContext)
        }
    }

    actual fun notifyPosted(fileNames: List<String>, targetNames: List<String>) {
        if (fileNames.isEmpty()) return
        val targets = targetNames.filter { it.isNotBlank() }.joinToString(", ").ifBlank { com.fileapex.i18n.AppI18n.t("paired_devices_lower") }
        val title = if (fileNames.size == 1) {
            com.fileapex.i18n.AppI18n.t("sent_via_drive")
        } else {
            com.fileapex.i18n.AppI18n.t("n_files_sent_via_drive", fileNames.size)
        }
        val body = "${fileNames.joinToString(", ")} → $targets"
        post(title, body)
    }

    actual fun notifyFailed(fileName: String, queued: Boolean) {
        val title = com.fileapex.i18n.AppI18n.t("drive_relay_failed")
        val safeName = fileName.ifBlank { com.fileapex.i18n.AppI18n.t("file_generic") }
        val body = if (queued) {
            com.fileapex.i18n.AppI18n.t("file_queued_until_drive", safeName)
        } else {
            com.fileapex.i18n.AppI18n.t("file_could_not_post", safeName)
        }
        post(title, body)
    }

    actual fun notifyReceiveBlocked(fileName: String, reason: String) {
        val safeName = fileName.ifBlank { com.fileapex.i18n.AppI18n.t("file_generic") }
        post(com.fileapex.i18n.AppI18n.t("drive_receive_blocked", safeName), reason)
    }

    actual fun notifyRetrieved(fileNames: List<String>) {
        if (fileNames.isEmpty()) return
        val title = if (fileNames.size == 1) {
            com.fileapex.i18n.AppI18n.t("received_via_drive")
        } else {
            com.fileapex.i18n.AppI18n.t("n_files_received_via_drive", fileNames.size)
        }
        post(title, fileNames.joinToString(", "), DRIVE_RETRIEVE_TAG, NOTIFICATION_ID_RETRIEVED)
    }

    actual fun retractRetrieved(fileName: String) {
        if (!::driveNotifierContext.isInitialized) return
        val manager = NotificationManagerCompat.from(driveNotifierContext)
        cancellableCatching("DriveRelayNotifier retractRetrieved") { manager.cancel(DRIVE_RETRIEVE_TAG, NOTIFICATION_ID_RETRIEVED) }
        cancellableCatching("DriveRelayNotifier retractRetrieved 2") { manager.cancel(NOTIFICATION_ID_RETRIEVED) }
        cancellableCatching("DriveRelayNotifier retractRetrieved 3") {
            manager.cancel(NOTIFICATION_ID_BASE + ("Received via Google Drive Relay".hashCode() and 0xFFFF))
        }
        if (fileName.isNotBlank()) {
            cancellableCatching("DriveRelayNotifier retractRetrieved 4") { manager.cancel(NOTIFICATION_ID_BASE + (fileName.hashCode() and 0xFFFF)) }
        }
    }

    private fun post(
        title: String,
        body: String,
        tag: String? = null,
        id: Int = NOTIFICATION_ID_BASE + (title.hashCode() and 0xFFFF)
    ) {
        if (!FileApexServices.settings.notifications.driveRelayEnabled.value) return
        if (!::driveNotifierContext.isInitialized) return
        val manager = NotificationManagerCompat.from(driveNotifierContext)
        if (!manager.areNotificationsEnabled()) return
        AndroidNotificationChannels.ensureDriveRelayChannel(driveNotifierContext)
        val notification = NotificationCompat.Builder(
            driveNotifierContext,
            AndroidNotificationChannels.DRIVE_RELAY
        )
            .setSmallIcon(AndroidNotificationChannels.smallIcon)
            .setLargeIcon(
                BitmapFactory.decodeResource(
                    driveNotifierContext.resources,
                    AndroidNotificationChannels.largeIcon
                )
            )
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        cancellableCatching("DriveRelayNotifier post") {
            if (tag.isNullOrBlank()) {
                manager.notify(id, notification)
            } else {
                manager.notify(tag, id, notification)
            }
        }
    }
}

private const val NOTIFICATION_ID_BASE = 6200
private const val DRIVE_RETRIEVE_TAG = "fileapex.drive.retrieved"
private const val NOTIFICATION_ID_RETRIEVED = 6201
