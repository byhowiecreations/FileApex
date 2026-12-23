package com.fileapex.di

import com.fileapex.util.Base64Std
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.MemberProfileEntity
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.membership.ChainApplier
import com.fileapex.membership.ChainVerdict
import com.fileapex.membership.MembershipReason
import com.fileapex.membership.RecordKind
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.BeforeTest
import kotlin.test.Test

/** A peer's E2EE key is replaced only by one its own chain record published; the id and key hash it was known by stay. */
class RoomE2eeKeyAdoptionTest : PlatformDatabaseTest() {
    private fun key(n: Int) = Base64Std.encode(ByteArray(32) { (n + it).toByte() })

    private lateinit var db: FileApexDatabase
    private lateinit var effects: RoomChainEffects
    private lateinit var seed: ChainSeed

    @BeforeTest
    fun setUp() {
        runBlocking {
            db = newTestDatabase()
            effects = RoomChainEffects(RoomTlsPinStore(db.tlsPinDao()), db.membershipDao())
            seed = ChainSeed(db, selfId = "mac").start()
            seed.admit("phone")
            effects.ensureProfile("phone")
            db.deviceDao().putProfile(MemberProfileEntity.stub("phone", "Phone").copy(publicKey = key(1), publicKeyHash = "0123456789abcdef"))
        }
    }

    @AfterTest
    fun close() = runCatching { db.close() }.let { }

    private suspend fun publish(id: String, newKey: String) =
        seed.log.append(seed.dev(id).signer, RecordKind.E2EE_KEY, id, newKey, "", MembershipReason.E2EE_KEY)

    private suspend fun apply() = ChainApplier("mac", effects).apply(seed.log.view())

    private suspend fun stored() = db.deviceDao().getDevice("phone")!!

    @Test
    fun aPublishedKeyReplacesTheStoredOneAndTheKeyHashStays() = runBlocking {
        assertTrue(publish("phone", key(2)) is ChainVerdict.Accepted)
        apply()
        assertEquals(key(2), stored().publicKey)
        assertEquals("0123456789abcdef", stored().publicKeyHash)
    }

    @Test
    fun applyingTheSameChainAgainChangesNothing() = runBlocking {
        publish("phone", key(2))
        apply()
        apply()
        assertEquals(key(2), stored().publicKey)
    }

    @Test
    fun withoutAChainRecordTheStoredKeyIsLeftAlone() = runBlocking {
        apply()
        assertEquals(key(1), stored().publicKey)
    }

    @Test
    fun aRemovedMembersKeyIsNotAdopted() = runBlocking {
        publish("phone", key(3))
        seed.remove("phone")
        apply()
        assertEquals(key(1), stored().publicKey)
    }

    @Test
    fun aLaterRecordWinsOverAnEarlierOne() = runBlocking {
        publish("phone", key(4))
        apply()
        publish("phone", key(5))
        apply()
        assertEquals(key(5), stored().publicKey)
    }
}
