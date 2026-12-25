package com.fileapex.friends

import com.fileapex.di.FileApexServices
import com.fileapex.friends.ui.FriendsQueueUi
import com.fileapex.platform.DesktopNotificationSink
import com.fileapex.platform.DesktopNotifications
import com.fileapex.platform.revealInFolder
import javax.swing.SwingUtilities

@Volatile internal var desktopFriendNotifications: DesktopFriendNotifications? = null

internal fun installDesktopFriendsNotifications(sink: DesktopNotificationSink, inFront: () -> Boolean, showWindow: () -> Unit) {
    desktopFriendNotifications = DesktopFriendNotifications(
        sink, inFront,
        { FileApexServices.settings.notifications.fileTransferEnabled.value },
        { id -> FriendsHub.pendingOffers.value.any { it.id == id } },
        { SwingUtilities.invokeLater { FriendsQueueUi.expanded.value = true; showWindow() } },
        { path -> SwingUtilities.invokeLater { revealInFolder(path); showWindow() } }
    )
}

internal fun disposeDesktopFriendsNotifications() { desktopFriendNotifications = null }

actual object FriendsNotifier {
    actual val canRequestPermission: Boolean get() = DesktopNotifications.canRequestPermission
    actual fun requestPermission() = DesktopNotifications.requestPermission()
    actual fun offerPending(offer: PendingFriendOffer) { desktopFriendNotifications?.offerPending(offer) }
    actual fun offerResolved(offerId: String) { desktopFriendNotifications?.offerResolved(offerId) }
    actual fun fileReceived(file: FriendReceivedFile) { desktopFriendNotifications?.fileReceived(file) }
    actual fun transferChanged(transfer: com.fileapex.friends.transfer.FriendTransfer) = Unit
}
