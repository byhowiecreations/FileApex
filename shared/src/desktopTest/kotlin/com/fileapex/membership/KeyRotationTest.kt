package com.fileapex.membership

import com.fileapex.security.tls.SigningKeyStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeyRotationTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val day = 24L * 60 * 60 * 1000
    private var clock = 1_000_000L
    private var gate = true
    private var lastRotation: Long? = null
    private var announced = 0
    private lateinit var keys: SigningKeyStore
    private lateinit var log: MembershipChainLog

    private fun store() = SigningKeyStore(File(temp.root, "keys"), emptyList())

    private fun rotation(selfId: String = "mac") = KeyRotation(
        selfId = selfId, log = log, keys = keys, gateOpen = { gate }, lastRotationAt = { lastRotation },
        noteRotation = { lastRotation = it }, announce = { announced++ }, now = { clock }
    )

    private fun start() = runBlocking {
        keys = store()
        log = MembershipChainLog(InMemoryChainStore())
        val signer = keys.signer("mac")
        log.append(signer, RecordKind.GENESIS, "mac", signer.publicKey, MembershipKeys.pin(signer.publicKey), MembershipReason.PAIRED)
    }

    private fun me() = runBlocking { log.view().state.member("mac")!! }

    private fun kinds() = runBlocking { log.view().canonical.map { it.kind } }

    @Test
    fun nothingIsWrittenWhileAnOlderBuildIsStillInTheCluster() = runBlocking {
        start()
        gate = false
        assertEquals(KeyRotation.Outcome.WAITING, rotation().tick())
        assertEquals(listOf(RecordKind.GENESIS), kinds())
    }

    @Test
    fun theFirstStepCommitsTheNextKeyAndTheSecondMovesToEd25519() = runBlocking {
        start()
        val first = me().key
        assertEquals(KeyRotation.Outcome.COMMITTED, rotation().tick())
        assertEquals(keys.nextKeyHash(), me().nextKeyHash)
        assertEquals(first, me().key)
        assertEquals(KeyRotation.Outcome.ROTATED, rotation().tick())
        assertEquals(KeyAlgorithm.ED25519, MembershipKeys.algorithmOf(me().key))
        assertEquals("the device signs with the key the chain holds", keys.signer("mac").publicKey, me().key)
        assertEquals(keys.nextKeyHash(), me().nextKeyHash)
        assertEquals(2, announced)
        assertEquals(listOf(RecordKind.GENESIS, RecordKind.KEY_COMMIT, RecordKind.KEY_ROTATE), kinds())
    }

    @Test
    fun onceOnEd25519NothingHappensUntilNinetyDaysHavePassed() = runBlocking {
        start()
        rotation().tick()
        rotation().tick()
        assertEquals(KeyRotation.Outcome.NOT_DUE, rotation().tick())
        clock += 89 * day
        assertEquals(KeyRotation.Outcome.NOT_DUE, rotation().tick())
        val before = me().key
        clock += 2 * day
        assertEquals(KeyRotation.Outcome.ROTATED, rotation().tick())
        assertTrue(me().key != before)
        assertEquals(keys.signer("mac").publicKey, me().key)
        assertEquals(KeyRotation.Outcome.NOT_DUE, rotation().tick())
    }

    @Test
    fun aRotationThatStoppedBeforeTheChainWasWrittenIsRetriedWithTheSameStagedKeys() = runBlocking {
        start()
        rotation().tick()
        val staged = keys.stageRotation()
        assertEquals(KeyRotation.Outcome.ROTATED, KeyRotation("mac", log, store(), { true }, { lastRotation }, { lastRotation = it }, {}, { clock }).tick())
        assertEquals(staged.newPublicKey, me().key)
        assertEquals(staged.afterHash, me().nextKeyHash)
    }

    @Test
    fun aRotationWrittenToTheChainButNotCompletedOnTheDeviceIsFinishedOnTheNextTick() = runBlocking {
        start()
        rotation().tick()
        val staged = keys.stageRotation()
        log.append(keys.signer("mac"), RecordKind.KEY_ROTATE, "mac", staged.newPublicKey, "", MembershipReason.KEY_ROTATE, nextKeyHash = staged.afterHash)
        val restarted = store()
        val outcome = KeyRotation("mac", log, restarted, { true }, { lastRotation }, { lastRotation = it }, {}, { clock }).tick()
        assertEquals(KeyRotation.Outcome.NOT_DUE, outcome)
        assertEquals(me().key, restarted.signer("mac").publicKey)
    }

    @Test
    fun aDeviceThatIsNotAnActiveMemberDoesNothing() = runBlocking {
        start()
        val other = KeyRotation("ghost", log, keys, { true }, { null }, {}, {}, { clock })
        assertEquals(KeyRotation.Outcome.NOT_A_MEMBER, other.tick())
        assertEquals(listOf(RecordKind.GENESIS), kinds())
    }

    @Test
    fun theWholeHistoryReplaysOnAnotherDevice() = runBlocking {
        start()
        rotation().tick()
        rotation().tick()
        clock += 91 * day
        rotation().tick()
        val other = MembershipChainLog(InMemoryChainStore())
        other.ingest(log.view().canonical.shuffled())
        assertEquals(me().key, other.view().state.member("mac")!!.key)
        assertEquals(me().nextKeyHash, other.view().state.member("mac")!!.nextKeyHash)
    }
}
