package com.fileapex.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.RoomChainStore
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.membership.ChainApplier
import com.fileapex.membership.ChainVerdict
import com.fileapex.membership.Ed25519EventSigner
import com.fileapex.membership.MembershipChainLog
import com.fileapex.membership.MembershipKeys
import com.fileapex.membership.MembershipReason
import com.fileapex.membership.RecordKind
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Key rotation on a real Room database with the production log, applier and roster projection. */
class KeyRotationLifecycleTest {
    private fun seedOf(n: Int) = ByteArray(32) { (n + it).toByte() }
    private fun edKeyPin(seed: ByteArray) = MembershipKeys.pin(Ed25519EventSigner("x", seed).publicKey)

    private lateinit var db: FileApexDatabase
    private lateinit var seed: ChainSeed
    private lateinit var effects: RoomChainEffects

    @Before
    fun setUp() {
        val file = File.createTempFile("rotation", ".db").also { it.deleteOnExit() }
        db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        effects = RoomChainEffects(RoomTlsPinStore(db.tlsPinDao()), db.membershipDao())
    }

    @After
    fun close() = runCatching { db.close() }.let { }

    private suspend fun cluster(): ChainSeed {
        seed = ChainSeed(db, selfId = "mac").start()
        seed.admit("phone", key = seed.dev("phone").key)
        effects.ensureProfile("phone")
        return seed
    }

    private suspend fun commit(signer: com.fileapex.membership.EventSigner, nextSeed: ByteArray) =
        seed.log.append(signer, RecordKind.KEY_COMMIT, signer.deviceId, "", "", MembershipReason.KEY_COMMIT, edKeyPin(nextSeed))

    private suspend fun rotate(signer: com.fileapex.membership.EventSigner, newSeed: ByteArray, afterSeed: ByteArray) =
        seed.log.append(
            signer, RecordKind.KEY_ROTATE, signer.deviceId, Ed25519EventSigner(signer.deviceId, newSeed).publicKey, "",
            MembershipReason.KEY_ROTATE, edKeyPin(afterSeed)
        )

    @Test
    fun aPhoneRotatesFromP256ToEd25519AndStaysAnActiveMemberWithItsPin() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        val pinBefore = db.deviceDao().getDevice("phone")!!.tlsPin
        val next = seedOf(1)
        assertTrue(commit(phone.signer, next) is ChainVerdict.Accepted)
        assertTrue(rotate(phone.signer, next, seedOf(2)) is ChainVerdict.Accepted)
        ChainApplier("mac", effects).apply(seed.log.view())
        seed.refresh()

        val member = seed.log.view().state.member("phone")!!
        assertEquals(Ed25519EventSigner("phone", next).publicKey, member.key)
        assertEquals(edKeyPin(seedOf(2)), member.nextKeyHash)
        assertTrue(member.active)
        assertFalse(db.deviceDao().getDevice("phone")!!.isRemoved)
        assertEquals(pinBefore, db.deviceDao().getDevice("phone")!!.tlsPin)
    }

    @Test
    fun theRotatedKeySignsLaterRecordsAndTheRetiredKeyIsRefused() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        val next = seedOf(3)
        commit(phone.signer, next)
        rotate(phone.signer, next, seedOf(4))
        val fresh = Ed25519EventSigner("phone", next)
        val pin = "ab".repeat(32)
        assertTrue(seed.log.append(fresh, RecordKind.TLS_PIN, "phone", "", pin, MembershipReason.TLS_PIN) is ChainVerdict.Accepted)
        assertTrue(seed.log.append(phone.signer, RecordKind.TLS_PIN, "phone", "", "cd".repeat(32), MembershipReason.TLS_PIN) is ChainVerdict.Rejected)
    }

    @Test
    fun theRotationSurvivesAColdStartReplayFromTheDatabase() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        val next = seedOf(5)
        commit(phone.signer, next)
        rotate(phone.signer, next, seedOf(6))
        val restarted = MembershipChainLog(RoomChainStore(db.chainDao())) { "mac" }.view().state.member("phone")!!
        assertEquals(Ed25519EventSigner("phone", next).publicKey, restarted.key)
        assertEquals(edKeyPin(seedOf(6)), restarted.nextKeyHash)
    }

    @Test
    fun aRemovedDeviceCannotRotateOrCommitAnything() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        seed.remove("phone")
        assertTrue(commit(phone.signer, seedOf(7)) is ChainVerdict.Rejected)
        assertTrue(rotate(phone.signer, seedOf(7), seedOf(8)) is ChainVerdict.Rejected)
        assertTrue(db.deviceDao().getDevice("phone")!!.isRemoved)
    }

    @Test
    fun aDeviceThatLeftCannotRotateEither() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        seed.leave("phone")
        assertTrue(rotate(phone.signer, seedOf(9), seedOf(10)) is ChainVerdict.Rejected)
    }

    @Test
    fun aRotationThatRevealsAKeyOtherThanTheCommittedOneIsRefused() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        commit(phone.signer, seedOf(11))
        assertTrue(rotate(phone.signer, seedOf(12), seedOf(13)) is ChainVerdict.Rejected)
        assertEquals(phone.key, seed.log.view().state.member("phone")!!.key)
    }

    @Test
    fun aRePairedDeviceStartsFreshAfterRemovalWithTheNewKeyAndNoOldCommitment() = runBlocking {
        cluster()
        val phone = seed.dev("phone")
        commit(phone.signer, seedOf(14))
        seed.remove("phone")
        val reborn = Ed25519EventSigner("phone", seedOf(15))
        val verdict = seed.log.append(seed.dev("mac").signer, RecordKind.ADMIT, "phone", reborn.publicKey, edKeyPin(seedOf(16)).let { "ef".repeat(32) }, MembershipReason.PAIRED)
        assertTrue(verdict is ChainVerdict.Accepted)
        val member = seed.log.view().state.member("phone")!!
        assertTrue(member.active)
        assertEquals("", member.nextKeyHash)
        assertEquals(reborn.publicKey, member.key)
    }
}
