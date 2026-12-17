package com.fileapex.platform

import android.app.DownloadManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.fileapex.di.FileApexServices
import com.fileapex.friends.withPackageInstall
import com.fileapex.i18n.AppI18n
import com.fileapex.util.cancellableCatching

private lateinit var notifierContext: Context
private val androidBatchLock = Any()
private val androidArrivalBatcher = com.fileapex.ui.arrival.ArrivalBatcher()
private val androidBatchScheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
    Thread(task, "fileapex-android-arrival-batch").apply { isDaemon = true }
}
private var pendingAndroidFlush: java.util.concurrent.ScheduledFuture<*>? = null

fun initAndroidTransferReceiveNotifier(context: Context) {
    notifierContext = context.applicationContext
    AndroidNotificationChannels.ensureTransferReceiveChannel(notifierContext)
}

internal fun packageToInstallFromNotification(
    fileNames: List<String>,
    localPaths: List<String>,
    managedByStore: Boolean
): String? {
    if (managedByStore || fileNames.size != 1 || localPaths.size != 1) return null
    return localPaths.single().takeIf { com.fileapex.update.BulletinApkUpdatePolicy.installsOnUserTap(fileNames.single()) }
}

actual fun notifyFilesReceived(fileNames: List<String>, localPaths: List<String>) {
    if (fileNames.isEmpty()) return
    synchronized(androidBatchLock) {
        val now = System.currentTimeMillis()
        androidArrivalBatcher.add(fileNames, localPaths, null, now)
        pendingAndroidFlush?.cancel(false)
        val delayMs = (androidArrivalBatcher.nextDueMs() - now).coerceAtLeast(0L)
        pendingAndroidFlush = androidBatchScheduler.schedule({
            val batch = synchronized(androidBatchLock) { androidArrivalBatcher.flushIfDue(System.currentTimeMillis()) }
                ?: return@schedule
            val label = if (batch.fileNames.size == 1) batch.fileNames.first() else "${batch.fileNames.size} files"
            com.fileapex.ui.dnd.FlickBus.postArrival(
                com.fileapex.ui.dnd.ForegroundArrival(label, batch.localPaths.firstOrNull(), batch.fileNames.size)
            )
        }, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
    if (!FileApexServices.settings.notifications.fileTransferEnabled.value) {
        println("TransferReceiveNotifier: skipped - notifications disabled in Settings")
        return
    }
    if (!::notifierContext.isInitialized) {
        println("TransferReceiveNotifier: skipped - notifier not initialized")
        return
    }

    val manager = NotificationManagerCompat.from(notifierContext)
    if (!manager.areNotificationsEnabled()) {
        println("TransferReceiveNotifier: skipped - system notifications disabled for FileApex")
        return
    }

    val title = AppI18n.plural("n_files_received", fileNames.size, fileNames.size.toString())
    val body = fileNames.joinToString(separator = ", ")
    val notificationId = NOTIFICATION_ID_BASE + (fileNames.hashCode() and 0xFFFF)
    val installPath = packageToInstallFromNotification(fileNames, localPaths, FileApexServices.managedByStore)
    val tapIntent = installPath?.let {
        notifierContext.packageManager.getLaunchIntentForPackage(notifierContext.packageName)
            ?.withPackageInstall(java.io.File(it))
    } ?: Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val openDownloads = PendingIntent.getActivity(
        notifierContext,
        notificationId,
        tapIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val notification = NotificationCompat.Builder(notifierContext, AndroidNotificationChannels.TRANSFER_RECEIVE)
        .setSmallIcon(AndroidNotificationChannels.smallIcon)
        .setLargeIcon(
            BitmapFactory.decodeResource(notifierContext.resources, AndroidNotificationChannels.largeIcon)
        )
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setContentIntent(openDownloads)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()

    cancellableCatching("TransferReceiveNotifier notifyFilesReceived") {
        manager.notify(notificationId, notification)
    }.onFailure { error ->
        println("TransferReceiveNotifier: notify failed :: ${error.message}")
    }
}
private const val NOTIFICATION_ID_BASE = 4200
