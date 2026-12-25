@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionNone
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNPushNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

internal fun noteNotificationIdentifier(noteId: String) = "note:$noteId"

internal fun alertNotificationIdentifier(sourceDeviceName: String, content: String) = "alert:${(sourceDeviceName + content).hashCode()}"

internal fun notificationContentOrNull(title: String, body: String, noteId: String?): UNMutableNotificationContent? {
    if (body.isBlank()) return null
    return UNMutableNotificationContent().apply {
        setTitle(title)
        setBody(body)
        setSound(UNNotificationSound.defaultSound)
        if (noteId != null) setUserInfo(mapOf("noteId" to noteId))
    }
}

internal fun notificationContent(title: String, body: String, noteId: String?): UNMutableNotificationContent =
    requireNotNull(notificationContentOrNull(title, body, noteId))

/** Shows banners while the app is in front, which iOS otherwise suppresses. */
private class ForegroundBanners : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit
    ) = withCompletionHandler(
        // What came through Apple says a file waits for the app to open, and it is open.
        if (willPresentNotification.request.trigger is UNPushNotificationTrigger) UNNotificationPresentationOptionNone
        else UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList
    )
}

internal object IosNotifications {
    private var banners: ForegroundBanners? = null

    private fun center(): UNUserNotificationCenter {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        if (banners == null) banners = ForegroundBanners().also { center.delegate = it }
        return center
    }

    /** Posts [content] once the user has allowed notifications, asking the first time; a refusal drops it. */
    fun post(identifier: String, content: UNMutableNotificationContent) {
        val center = center()
        center.getNotificationSettingsWithCompletionHandler { settings ->
            when (settings?.authorizationStatus) {
                UNAuthorizationStatusDenied -> println("IosNotifications: skipped - notifications are off for FileApex in Settings")
                UNAuthorizationStatusNotDetermined -> center.requestAuthorizationWithOptions(
                    UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge
                ) { granted, _ -> if (granted) add(center, identifier, content) }
                else -> add(center, identifier, content)
            }
        }
    }

    /** Asks the first time; afterwards iOS answers from what the owner chose. */
    fun requestPermission(answered: (granted: Boolean) -> Unit) {
        center().requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { granted, _ -> answered(granted) }
    }

    private fun add(center: UNUserNotificationCenter, identifier: String, content: UNMutableNotificationContent) {
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(identifier, content, null)) { error ->
            if (error != null) println("IosNotifications: could not post - ${error.localizedDescription}")
        }
    }

    fun retract(identifiers: List<String>) {
        if (identifiers.isEmpty()) return
        center().apply {
            removeDeliveredNotificationsWithIdentifiers(identifiers)
            removePendingNotificationRequestsWithIdentifiers(identifiers)
        }
    }
}
