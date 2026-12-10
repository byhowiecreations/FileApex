package com.fileapex.data.bulletin

import com.fileapex.data.db.FileApexDatabase
import com.fileapex.di.FileApexServices
import com.fileapex.membership.ChainKeyHistory
import com.fileapex.membership.ChainSigning
import kotlinx.serialization.json.Json

internal fun BulletinItemSigning.Companion.forApp(database: FileApexDatabase, json: Json) = BulletinItemSigning(
    signer = { ChainSigning.provider() },
    signatures = database.bulletinSignatureDao(),
    keysOf = { id -> ChainKeyHistory.keysOf(FileApexServices.membershipHub?.chainLog?.view()?.canonical.orEmpty(), id) },
    versionCodeOf = { id -> FileApexServices.deviceRepositoryOrNull()?.getDevice(id)?.clientVersionCode },
    json = json
)

/** Keeps an item's signature only while the row it describes is still that version, so a stale item never overwrites a newer proof. */
internal suspend fun BulletinItemSigning.rememberIfCurrent(item: BulletinSyncItem, database: FileApexDatabase, items: BulletinSyncItems) {
    val current = when (item.payloadType) {
        BulletinPayloadType.MESSAGE -> database.messageDao().getById(item.payloadId)?.let(items::message)
        BulletinPayloadType.TOMBSTONE -> database.tombstoneDao().getById(item.payloadId)?.let(items::tombstone)
        BulletinPayloadType.FLAG -> database.messageFlagDao().get(item.payloadId)?.let(items::flag)
        BulletinPayloadType.CHECKLIST_ITEM -> database.checklistItemDao().get(item.payloadId)?.let(items::checklistItem)
        else -> null
    } ?: return
    val now = BulletinItemSigning.canonical(current, jsonForCompare) ?: return
    if (now.contentEquals(BulletinItemSigning.canonical(item, jsonForCompare))) remember(item)
}

private val jsonForCompare = Json { ignoreUnknownKeys = true; encodeDefaults = true }
