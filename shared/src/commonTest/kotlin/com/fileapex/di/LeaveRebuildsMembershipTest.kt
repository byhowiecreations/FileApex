package com.fileapex.di

import com.fileapex.cloud.seal.ClusterRecordKeys
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.data.db.clearClusterData
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.membership.ChainSigning
import com.fileapex.membership.ChainStateInbox
import com.fileapex.membership.EventSigner
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull

/**
 * Leave Cluster on a platform that keeps running (iOS, desktop): the membership layer built for the old identity must not
 * outlive the wipe. Its cached chain would otherwise bring every old member back as a pinned "Paired Device", and its
 * signer would still be the old identity.
 */
class LeaveRebuildsMembershipTest : PlatformDatabaseTest() {
    private lateinit var db: FileApexDatabase
    private lateinit var seed: ChainSeed
    private lateinit var repo: DeviceRepository
    private var signer: EventSigner? = null
    private val savedRead = ClusterRecordKeys.read
    private val savedWrite = ClusterRecordKeys.write

    @BeforeTest
    fun setUp() = runBlocking {
        db = newTestDatabase()
        repo = DeviceRepository(db.deviceDao(), { LocalDeviceRef("iphone", emptySet()) }, pins = RoomTlsPinStore(db.tlsPinDao()))
        seed = ChainSeed(db, selfId = "iphone", rootId = "honor").start()
        seed.admit("iphone"); seed.admit("fedora"); seed.admit("vm")
        ClusterRecordKeys.read = { "" }
        ClusterRecordKeys.write = {}
        signer = seed.dev("iphone").signer
        ChainSigning.provider = { signer }
        FileApexServices.installMembershipForTest(repo, null, db)
    }

    @AfterTest
    fun tearDown() {
        FileApexServices.installMembershipForTest(null, null, null)
        ChainSigning.provider = { null }
        ChainStateInbox.watch = null
        ClusterRecordKeys.read = savedRead
        ClusterRecordKeys.write = savedWrite
        db.close()
    }

    @Test
    fun afterLeaveTheNextChainApplyBringsBackNoOldMember() = runBlocking {
        val before = assertNotNull(FileApexServices.membershipHub)
        assertEquals(setOf("honor", "iphone", "fedora", "vm"), before.chainLog.view().state.activeIds().toSet())
        seed.leave("iphone")

        FileApexServices.pauseMembership()
        clearClusterData(db)
        db.clearAllTables()
        signer = seed.dev("iphone-new").signer
        FileApexServices.resumeMembership()

        val after = assertNotNull(FileApexServices.membershipHub)
        after.applyChain()
        assertEquals(emptyList(), db.membershipDao().allEffective().map { it.deviceId })
        assertEquals(emptyList(), repo.listDevices().map { it.deviceId })
        assertEquals(emptyList(), db.tlsPinDao().pinned().map { it.deviceId })
        assertNotSame(before, after)
    }

    @Test
    fun noHubIsBuiltWhileTheWipeRuns() = runBlocking<Unit> {
        assertNotNull(FileApexServices.membershipHub)
        FileApexServices.pauseMembership()
        // A request served during the wipe would otherwise build a hub from the old signer and read the old chain.
        assertNull(FileApexServices.membershipHub)
        FileApexServices.resumeMembership()
        assertNotNull(FileApexServices.membershipHub)
    }
}
