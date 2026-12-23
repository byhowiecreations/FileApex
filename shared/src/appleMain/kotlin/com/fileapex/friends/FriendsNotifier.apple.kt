package com.fileapex.friends

actual object FriendsNotifier {
    actual val canRequestPermission: Boolean get() = false

    actual fun requestPermission() {}

    actual fun offerPending(offer: PendingFriendOffer) {}

    actual fun offerResolved(offerId: String) {}

    actual fun fileReceived(file: FriendReceivedFile) {}

    actual fun transferChanged(transfer: com.fileapex.friends.transfer.FriendTransfer) {}
}
