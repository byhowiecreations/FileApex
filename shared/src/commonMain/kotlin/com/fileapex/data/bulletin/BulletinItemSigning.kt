package com.fileapex.data.bulletin

import com.fileapex.util.toBigEndianBytes
import kotlinx.io.readByteArray
import kotlinx.io.Buffer
import com.fileapex.security.crypto.sha256
import com.fileapex.membership.EventSigner
import com.fileapex.membership.MembershipKeys
import kotlinx.serialization.json.Json

/**
 * Every bulletin item is signed by the device that authored it, and a receiver checks that signature against the keys
 * the chain shows for that author, whoever relayed the item. A row keeps the signature it arrived with so it can be
 * relayed on.
 */
internal class BulletinItemSigning(
    private val signer: () -> EventSigner?,
    private val signatures: BulletinSignatureDao,
    private val keysOf: suspend (String) -> Set<String>,
    private val versionCodeOf: suspend (String) -> Int?,
    private val json: Json
) {
    enum class Verdict { Accept, Refuse }

    /** Signs an item this device authored; an item of another author gets the signature it arrived with, if there is one. */
    suspend fun attach(item: BulletinSyncItem): BulletinSyncItem {
        val author = author(item, json) ?: return item
        val own = signer()
        if (own != null && own.deviceId == author) {
            val bytes = canonical(item, json) ?: return item
            return item.copy(signer = author, signerKey = own.publicKey, signature = own.sign(bytes))
        }
        val stored = signatures.get(item.payloadType, item.payloadId) ?: return item
        return item.copy(signer = author, signerKey = stored.signerKey, signature = stored.signature)
    }

    suspend fun check(item: BulletinSyncItem): Verdict = verdict(item).also {
        if (it == Verdict.Refuse) println("BulletinItemSigning: refused a type ${item.payloadType} item, signature missing or wrong")
    }

    private suspend fun verdict(item: BulletinSyncItem): Verdict {
        val author = author(item, json) ?: return Verdict.Refuse
        val bytes = canonical(item, json) ?: return Verdict.Refuse
        if (item.signature.isEmpty()) {
            val code = versionCodeOf(author)?.let(::plainCode)
            return if (code != null && code >= MIN_VERSION_CODE) Verdict.Refuse else Verdict.Accept
        }
        if (item.signer != author || item.signerKey.isEmpty()) return Verdict.Refuse
        if (item.signerKey !in keysOf(author)) return Verdict.Refuse
        return if (MembershipKeys.verify(item.signerKey, bytes, item.signature)) Verdict.Accept else Verdict.Refuse
    }

    /** Keeps the signature of an item that was taken in, so this device can relay it. */
    suspend fun remember(item: BulletinSyncItem) {
        if (item.signature.isEmpty()) return
        signatures.put(BulletinSignatureEntity(item.payloadType, item.payloadId, item.signerKey, item.signature))
    }

    companion object {
        /** The first build that signs its items; an author on an older build is accepted unsigned. */
        const val MIN_VERSION_CODE = 250

        private const val DOMAIN = "fileapex-bulletin-item-v1"

        /** GitHub builds put the year in front of the code (2026253 is 253). */
        internal fun plainCode(code: Int) = if (code >= 1_000_000) code % 1000 else code

        /** The device that wrote the item; its signature is the only one that counts. Null when the body is not a payload of its type. */
        fun author(item: BulletinSyncItem, json: Json): String? = fields(item, json)?.first

        /** Length-prefixed fields of the payload as sent, without the legacy pin flag older builds read. */
        fun canonical(item: BulletinSyncItem, json: Json): ByteArray? {
            val (_, values) = fields(item, json) ?: return null
            val out = Buffer()
            fun put(text: String) {
                val bytes = text.encodeToByteArray()
                out.write(bytes.size.toBigEndianBytes())
                out.write(bytes)
            }
            put(DOMAIN)
            put(item.payloadType.toString())
            put(item.payloadId)
            for (value in values) put(value)
            return sha256(out.readByteArray())
        }

        private fun fields(item: BulletinSyncItem, json: Json): Pair<String, List<String>>? = try {
            when (item.payloadType) {
                BulletinPayloadType.MESSAGE -> json.decodeFromString<BulletinMessagePayload>(item.body).let {
                    it.originDeviceId to listOf(it.id, it.originDeviceId, it.senderName, it.content, it.contentType.toString(), it.timestamp.toString())
                }
                BulletinPayloadType.TOMBSTONE -> json.decodeFromString<BulletinTombstonePayload>(item.body).let {
                    it.originDeviceId to listOf(it.id, it.deletedAt.toString(), it.originDeviceId, it.remotePurge.toString())
                }
                BulletinPayloadType.FLAG -> json.decodeFromString<BulletinFlagPayload>(item.body).let {
                    it.setBy to listOf(it.messageId, it.kind, it.enabled.toString(), it.stamp.toString(), it.setBy)
                }
                BulletinPayloadType.CHECKLIST_ITEM -> json.decodeFromString<BulletinChecklistItemPayload>(item.body).let {
                    it.setBy to listOf(it.itemId, it.messageId, it.text, it.done.toString(), it.deleted.toString(), it.position.toString(), it.stamp.toString(), it.setBy)
                }
                BulletinPayloadType.RETRACT_BY_KIND -> json.decodeFromString<BulletinRetractByKindPayload>(item.body).let {
                    it.originDeviceId to listOf(it.originDeviceId, it.contentType.toString(), it.deletedAt.toString())
                }
                else -> null
            }
        } catch (_: kotlinx.serialization.SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
