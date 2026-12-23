package com.fileapex.data.bulletin

import com.fileapex.data.db.PairedDeviceEntity

/**
 * What a device that was just paired is sent: the posts it should hold and their flags and checklist lines. It joined
 * with an empty board, so it is told nothing about posts that were deleted before.
 */
object BulletinPairingResend {
    fun entries(
        peer: PairedDeviceEntity,
        messageIds: List<String>,
        flags: List<MessageFlagEntity>,
        lines: List<ChecklistItemEntity>,
        now: Long
    ): List<OutboxEntity> {
        val sent = messageIds.toSet()
        val owed = messageIds.map { BulletinPayloadType.MESSAGE to it } +
            if (BulletinFlags.supportedBy(peer.clientVersionCode)) {
                flags.filter { it.messageId in sent }.map { BulletinPayloadType.FLAG to it.flagId } +
                    lines.filter { it.messageId in sent }.map { BulletinPayloadType.CHECKLIST_ITEM to it.itemId }
            } else {
                emptyList()
            }
        return owed.map { (type, id) -> OutboxEntity(targetDeviceId = peer.deviceId, payloadType = type, payloadId = id, createdAt = now) }
    }
}
