package com.fileapex.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.MemberProfileEntity
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.membership.ChainApplier
import com.fileapex.membership.ChainVerdict
import com.fileapex.membership.MembershipReason
import com.fileapex.membership.RecordKind
import java.io.File
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A peer's E2EE key is replaced only by one its own chain record published; the id and key hash it was known by stay. */
class RoomE2eeKeyAdoptionTest {
    private fun key(n: Int) = Base64.getEncoder().encodeToString(ByteArray(32) { (n + it).toByte() })

    private lateinit var db: FileApexDatabase
    private lateinit var effects: RoomChainEffects
    private lateinit var seed: ChainSeed

    @Before
    fun setUp() {
        runBlocking {
            val file = File.createTempFile("e2ee", ".db").also { it.deleteOnExit() }
            db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
            effects = RoomChainEffects(RoomTlsPinStore(db.tlsPinDao()), db.membershipDao())
            seed = ChainSeed(db, selfId = "mac").start()
            seed.admit("phone")
            effects.ensureProfile("phone")
            db.deviceDao().putProfile(MemberProfileEntity.stub("phone", "Phone").copy(publicKey = key(1), publicKeyHash = "0123456789abcdef"))
        }
    }

    @After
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
