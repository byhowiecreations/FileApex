package com.fileapex.data.bulletin

import com.fileapex.cloud.FcmWakeCoordinator
import com.fileapex.cloud.FcmWakeProtocol
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.serialization.json.Json

/**
 * Sends a signed board item through Google to a phone without a direct route. The phone still pulls the board when it is
 * back, so a push that is lost or too large only means the item arrives later.
 */
class BulletinCloudPush(
    private val send: suspend (deviceId: String, item: BulletinSyncItem) -> Boolean = FcmWakeCoordinator::sendBulletinItem,
    private val wake: (deviceId: String) -> Unit = FcmWakeCoordinator::dispatchPresenceWakeToDevice
) {
    /** Sends what this device wrote itself just now; older rows and those of others are left to the pull. */
    suspend fun push(devices: List<PairedDeviceEntity>, items: List<BulletinSyncItem>) {
        val phones = devices.filter(::reads)
        if (phones.isEmpty()) return
        val selfId = loadLocalIdentity().deviceId
        val news = items.filter { BulletinItemSigning.author(it, json) == selfId && isNews(it) }
        for (phone in phones) {
            // One wake brings the phone to everything that did not go through, however many files were posted together.
            val missed = news.count { item -> cancellableCatching("BulletinCloudPush to ${phone.deviceId}") { send(phone.deviceId, item) }.getOrDefault(true).not() }
            if (missed > 0) cancellableCatching("BulletinCloudPush wake ${phone.deviceId}") { wake(phone.deviceId) }
        }
    }

    private fun isNews(item: BulletinSyncItem): Boolean = item.payloadType != BulletinPayloadType.MESSAGE ||
        json.decodeFromString<BulletinMessagePayload>(item.body).timestamp >= TimeUtils.now() - NEWS_MS

    companion object {
        /** The first build that takes a signed board item out of a push. */
        const val MIN_VERSION_CODE = 253

        /** A post written longer ago than this is not news, as when a whole board is sent to a device that was just paired. */
        const val NEWS_MS = 10 * 60_000L

        private val json = Json { ignoreUnknownKeys = true }

        /** Only the Android app receives Google pushes. */
        fun reads(device: PairedDeviceEntity): Boolean = BulletinBoardPolicy.takesPartInBulletin(device) &&
            PeerPlatform.isAndroid(device.os, device.platform) && BulletinItemSigning.plainCode(device.clientVersionCode) >= MIN_VERSION_CODE

        /** Takes in an opened push the way a direct copy is taken in: signature, deletes and duplicates are checked there. */
        suspend fun receive(data: Map<String, String>, engine: BulletinBoardSyncEngine) {
            val sender = data[FcmWakeProtocol.KEY_SOURCE_DEVICE_ID].orEmpty()
            val item = data[FcmWakeProtocol.KEY_BULLETIN_ITEM] ?: return
            cancellableCatching("BulletinCloudPush from $sender") {
                engine.processIncomingBatch(
                    BulletinSyncBatch(
                        packetId = "push-" + TimeUtils.now() + "-" + (1000..9999).random(),
                        originDeviceId = sender,
                        items = listOf(json.decodeFromString<BulletinSyncItem>(item))
                    )
                )
            }
        }
    }
}
