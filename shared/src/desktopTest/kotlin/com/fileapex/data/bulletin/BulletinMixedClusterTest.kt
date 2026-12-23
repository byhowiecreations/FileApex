package com.fileapex.data.bulletin

import com.fileapex.data.settings.BulletinSettings
import com.fileapex.membership.EcEventSigner
import com.fileapex.membership.EventSigner
import com.fileapex.notice.MapKvStore
import com.fileapex.security.crypto.JcaEcdsaP256Signer
import java.security.KeyPairGenerator
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cluster in which some devices run a build that read posts it could not open as empty text, signed the empty version of
 * its own posts and passed both on. Two genuine versions of a post then travel, and the one that arrives last wins.
 */
class BulletinMixedClusterTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private class Signatures : BulletinSignatureDao {
        val rows = HashMap<String, BulletinSignatureEntity>()
        override suspend fun get(payloadType: Int, payloadId: String) = rows[payloadId]
        override suspend fun put(row: BulletinSignatureEntity) { rows[row.payloadId] = row }
    }

    private inner class Device(val id: String, var guarded: Boolean, keys: Map<String, EventSigner>) {
        val rows = LinkedHashMap<String, MessageEntity>()
        val settings = BulletinSettings(MapKvStore())
        var writes = 0
        private val signatures = Signatures()
        private val signing = BulletinItemSigning(
            { keys[id] }, signatures, { author -> setOfNotNull(keys[author]?.publicKey) }, { author -> if (author in keys) 254 else null }, json
        )

        private fun wire(row: MessageEntity): BulletinSyncItem? =
            if (guarded && row.isBlankRow()) null
            else BulletinSyncItem(
                BulletinPayloadType.MESSAGE, row.id,
                json.encodeToString(BulletinMessagePayload.serializer(), BulletinMessagePayload(row.id, row.originDeviceId, row.senderName, row.content, row.contentType, row.timestamp))
            )

        private fun merge(existing: MessageEntity?, incoming: MessageEntity): MessageEntity? =
            if (guarded) BulletinChange.messageToStore(existing, incoming, ++clock)
            else if (existing?.copy(updatedAt = 0) == incoming.copy(updatedAt = 0)) null
            else incoming.copy(updatedAt = ++clock)

        suspend fun pull(from: Device) {
            val since = settings.deltaCursor(from.id)
            val latest = from.rows.values.maxOfOrNull { it.updatedAt } ?: 0L
            if (BulletinDelta.pullAction(latest, since, settings.hasBackfilled()) != BulletinDelta.PullAction.Pull) return
            for (row in from.rows.values.filter { it.updatedAt > since }.sortedBy { it.updatedAt }) {
                val item = from.signing.attach(from.wire(row) ?: continue)
                if (signing.check(item) == BulletinItemSigning.Verdict.Refuse) continue
                val payload = json.decodeFromString(BulletinMessagePayload.serializer(), item.body)
                val incoming = MessageEntity(payload.id, payload.originDeviceId, payload.senderName, payload.content, payload.contentType, payload.timestamp)
                merge(rows[row.id], incoming)?.let { rows[row.id] = it; writes++ }
                val current = rows[row.id]?.let(::wire) ?: continue
                if (BulletinItemSigning.canonical(current, json).contentEquals(BulletinItemSigning.canonical(item, json))) signing.remember(item)
            }
            settings.setDeltaCursor(from.id, latest)
        }

        /** The new build at its first start: a blank post makes it ask everyone again. */
        fun update() {
            guarded = true
            if (rows.values.any { it.isBlankRow() }) settings.restartDeltaCursorsAt(1L)
        }

        fun blankOut(postId: String) { rows[postId] = rows.getValue(postId).copy(senderName = "", content = "", updatedAt = ++clock) }

        fun good() = rows.values.count { it.content == "text ${it.id}" && it.senderName == "name" }
    }

    private var clock = 10L

    private fun signer(id: String): EventSigner {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        return EcEventSigner(id, JcaEcdsaP256Signer(pair.private, pair.public))
    }

    private suspend fun round(devices: List<Device>, random: Random) {
        val pairs = devices.flatMap { a -> devices.filter { it !== a }.map { a to it } }.shuffled(random)
        for ((to, from) in pairs) to.pull(from)
    }

    /** Five devices with one post each and one of a device that left, all in step; then each phone blanks some, its own included. */
    private suspend fun troubledCluster(random: Random, keys: Map<String, EventSigner>): List<Device> {
        val devices = NAMES.map { Device(it, guarded = false, keys) }
        for (d in devices) d.rows["post-${d.id}"] = MessageEntity("post-${d.id}", d.id, "name", "text post-${d.id}", BulletinContentType.TEXT, 1000L, updatedAt = ++clock)
        devices[0].rows["post-left"] = MessageEntity("post-left", "gone", "name", "text post-left", BulletinContentType.TEXT, 900L, updatedAt = ++clock)
        // Everyone meets one device first, so nobody adopts a version of a device it has not read.
        repeat(3) { for (a in devices) for (b in devices) if (a !== b) { if (a.settings.deltaCursor(b.id) == 0L) a.settings.setDeltaCursor(b.id, 1L); a.pull(b) } }
        devices.forEach { assertEquals(POSTS, it.good()) }
        devices[0].update()
        for (d in devices.drop(1)) {
            d.blankOut("post-${d.id}")
            for (postId in d.rows.keys.toList()) if (random.nextBoolean()) d.blankOut(postId)
        }
        return devices
    }

    @Test
    fun anUpdatedDeviceKeepsEveryPostWhateverTheOthersSend() = runBlocking {
        val keys = NAMES.associateWith(::signer)
        repeat(RUNS) { seed ->
            val random = Random(seed)
            val devices = troubledCluster(random, keys)
            repeat(6) {
                round(devices, random)
                assertEquals("run $seed", POSTS, devices[0].good())
            }
        }
    }

    @Test
    fun updatingTheOthersOneByOneBringsEveryPostBackAndThenNothingChangesAnyMore() = runBlocking {
        val keys = NAMES.associateWith(::signer)
        repeat(RUNS) { seed ->
            val random = Random(1000 + seed)
            val devices = troubledCluster(random, keys)
            for (d in devices.drop(1).shuffled(random)) {
                repeat(random.nextInt(3)) { round(devices, random) }
                d.update()
            }
            repeat(3) { round(devices, random) }
            devices.forEach { assertEquals("run $seed ${it.id}", POSTS, it.good()) }
            devices.forEach { it.writes = 0 }
            repeat(3) { round(devices, random) }
            assertEquals("run $seed", 0, devices.sumOf { it.writes })
        }
    }

    @Test
    fun withoutTheRuleTheSameClusterLosesPosts() = runBlocking {
        val keys = NAMES.associateWith(::signer)
        var lost = 0
        repeat(RUNS) { seed ->
            val random = Random(seed)
            val devices = troubledCluster(random, keys)
            devices[0].guarded = false
            repeat(6) { round(devices, random) }
            if (devices.any { it.good() < POSTS }) lost++
        }
        assertTrue("the setup no longer reproduces the loss", lost > RUNS / 2)
    }

    private companion object {
        val NAMES = listOf("mac", "signature", "razr", "fold", "iphone")
        const val POSTS = 6
        const val RUNS = 40
    }
}
