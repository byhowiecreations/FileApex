@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.fileapex.domain.pairing

import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.MemberProfileEntity
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.di.ChainSeed
import com.fileapex.di.FileApexServices
import com.fileapex.di.newTestDatabase
import com.fileapex.domain.peer.PeerNodeState
import com.fileapex.membership.ChainBootstrap
import com.fileapex.membership.ChainRecord
import com.fileapex.membership.ChainReplicator
import com.fileapex.membership.ChainTick
import com.fileapex.membership.ChainTransport
import com.fileapex.membership.MembershipHub
import com.fileapex.security.tls.AppleSigningKeyStore
import com.fileapex.security.tls.AppleTlsIdentityStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A signed removal of this iOS device, acted on through the real roster, chain and Apple key stores, then a fresh join. */
class AppleKickedByPeerLifecycleTest {
    private lateinit var db: FileApexDatabase
    private lateinit var seed: ChainSeed
    private lateinit var repo: DeviceRepository
    private var handled = 0L

    private val original = listOf(
        KickedByPeer.signOut, KickedByPeer.googleLinked, KickedByPeer.handledVersion, KickedByPeer.markHandled,
        KickedByPeer.dropClusterKey, KickedByPeer.purgeData, KickedByPeer.renewTlsIdentity, KickedByPeer.announceForgot
    )

    @BeforeTest
    fun setUp() {
        db = newTestDatabase()
        seed = ChainSeed(db, selfId = "ios", rootId = "mac")
        repo = DeviceRepository(db.deviceDao(), { LocalDeviceRef("ios", emptySet()) }, pins = RoomTlsPinStore(db.tlsPinDao()))
        runBlocking {
            seed.start()
            seed.admit("ios"); seed.admit("fold")
            listOf("mac", "fold").forEach { db.membershipDao().putProfileIfAbsent(MemberProfileEntity.stub(it, "name-$it")) }
        }
        val transport = object : ChainTransport {
            override suspend fun push(peerId: String, records: List<ChainRecord>, profiles: List<PeerNodeState>) = null
            override suspend fun pull(peerId: String) = null
            override suspend fun join(peerId: String, key: String, tlsPin: String, profile: PeerNodeState?) = null
        }
        val replicator = ChainReplicator(seed.log, transport)
        val signer = seed.dev("ios").signer
        val bootstrap = ChainBootstrap(seed.log) { signer }
        FileApexServices.installMembershipForTest(
            repo, MembershipHub(seed.log, replicator, ChainTick("ios", seed.log, replicator, transport, bootstrap, { signer }), { setOf("ios") }) {}
        )
    }

    @AfterTest
    fun tearDown() {
        FileApexServices.installMembershipForTest(null, null)
        KickedByPeer.googleLinked = original[1] as () -> Boolean
        KickedByPeer.handledVersion = original[2] as () -> Long
        KickedByPeer.markHandled = original[3] as (Long) -> Unit
        KickedByPeer.dropClusterKey = original[4] as () -> Unit
        KickedByPeer.purgeData = original[5] as suspend () -> Unit
        KickedByPeer.renewTlsIdentity = original[6] as suspend () -> Unit
        KickedByPeer.announceForgot = original[7] as () -> Unit
        runCatching { db.close() }
    }

    @Test
    fun aSignedRemovalWipesTheRosterAndChainTakesNewKeysAndAFreshJoinAdmitsTheDeviceAgain() = runBlocking {
        val tlsBefore = AppleTlsIdentityStore.pin()
        val signingBefore = AppleSigningKeyStore.signer("ios").publicKey
        val done = CompletableDeferred<Unit>()
        var announced = 0
        KickedByPeer.googleLinked = { false }
        KickedByPeer.handledVersion = { handled }
        KickedByPeer.markHandled = { handled = it }
        KickedByPeer.dropClusterKey = {}
        KickedByPeer.purgeData = {}
        KickedByPeer.renewTlsIdentity = {
            AppleTlsIdentityStore.replaceForRejoin()
            AppleSigningKeyStore.replaceForRejoin()
        }
        KickedByPeer.announceForgot = { announced++; done.complete(Unit) }

        seed.remove("ios", by = "mac")
        KickedByPeer.onUserRemoved("mac", 7L)
        withTimeout(30_000) { done.await() }
        KickedByPeer.onUserRemoved("mac", 7L)

        assertEquals(1, announced)
        assertEquals(7L, handled)
        assertTrue(seed.log.view().canonical.isEmpty())
        assertEquals(emptyList(), repo.listDevices().filterNot { it.isRemoved }.map { it.deviceId })
        assertNotEquals(tlsBefore, AppleTlsIdentityStore.pin())
        assertNotEquals(signingBefore, AppleSigningKeyStore.signer("ios").publicKey)

        seed.start()
        seed.admit("ios", pin = AppleTlsIdentityStore.pin())
        assertEquals("ACTIVE", db.membershipDao().get("ios")!!.state)
        assertEquals(AppleTlsIdentityStore.pin(), db.tlsPinDao().member("ios")!!.tlsPin)
    }
}
