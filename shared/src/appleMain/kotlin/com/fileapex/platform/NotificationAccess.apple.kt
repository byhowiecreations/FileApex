package com.fileapex.platform

import com.fileapex.domain.notifications.NotificationAppInfo
import com.fileapex.domain.notifications.NotificationPayload
import com.fileapex.push.ThisIphone

actual fun isNotificationAccessGranted(): Boolean = false

actual fun openNotificationAccessSettings() {}

actual fun showPhoneSettingsPrompt(page: String, requesterName: String) {}

actual fun listNotificationApps(): List<NotificationAppInfo> = emptyList()

actual fun dismissPhoneNotifications(keys: List<String>, allowedPackages: Set<String>) {}

actual fun snapshotPhoneNotifications(allowedPackages: Set<String>): List<NotificationPayload> = emptyList()

actual fun replyToPhoneNotification(key: String, text: String, allowedPackages: Set<String>): Boolean = false

actual fun supportsDevicePopups(): Boolean = false

actual fun showDevicePopup(title: String, text: String) {}

actual fun systemNotificationsBlocked(): Boolean = ThisIphone.address.value?.isEmpty == true

actual fun openSystemNotificationSettings() = ThisIphone.openSettings()
