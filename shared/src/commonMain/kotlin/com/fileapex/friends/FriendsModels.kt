package com.fileapex.friends

import com.fileapex.friends.data.FriendLinkEntity

data class ActiveInvite(val uri: String, val pin: String, val expiresAtMs: Long, val group: String)
/** A friend as the system share sheet lists them. */
data class FriendShareTarget(val key: String, val label: String, val group: String)

internal fun friendShareTargets(friends: List<FriendLinkEntity>, pinned: Set<String>, max: Int): List<FriendShareTarget> = friends
    .sortedWith(compareByDescending<FriendLinkEntity> { it.friendKey in pinned }.thenBy { it.label.lowercase() })
    .take(max).map { FriendShareTarget(it.friendKey, it.label, it.groupName) }

/** A file a friend sent that is now complete in the friend's folder. */
data class FriendReceivedFile(val friendLabel: String, val fileName: String, val path: String)

data class PendingFriendOffer(val id: String, val friendLabel: String, val fileName: String, val sizeBytes: Long, val offeredAtMs: Long = 0L, val friendKey: String = "", val fileCount: Int = 1)
