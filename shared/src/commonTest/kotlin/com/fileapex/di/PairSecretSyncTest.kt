package com.fileapex.di

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.membership.PairSecretSync
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FA-116: who is asked for a pair secret, and when. */
class PairSecretSyncTest : PlatformDatabaseTest() {
    private var clock = 1_800_000_000_000L
    private val db by lazy { newTestDatabase() }
    private val seed by lazy { ChainSeed(db, selfId = "mac") }
    private val asked = mutableListOf<String>()
    private val settled = mutableSetOf<String>()
    private var online = emptySet<String>()
    private var answer: (String) -> Boolean? = { settled += it; true }
    private var agreedRounds = 0
    private val devices = mutableListOf<PairedDeviceEntity>()

    private val sync by lazy {
        PairSecretSync(
            online = { online }, devices = { devices }, chain = { seed.log.view().state },
            settled = { it in settled }, agree = { asked += it.deviceId; answer(it.deviceId) },
            onAgreed = { agreedRounds++ }, now = { clock }
        )
    }

    @BeforeTest
    fun setUp() = runBlocking { seed.start(); Unit }

    @AfterTest
    fun tearDown() = db.close()

    private suspend fun join(id: String, platform: String = "Android", version: String = "0.24.3", key: String = "k") {
        devices += PairedDeviceEntity(
            deviceId = id, deviceName = id, lastKnownIp = "192.168.1.20", port = 8080, publicKeyHash = "h", publicKey = key,
            rootPath = "/", clusterVersion = 10L, platform = platform, clientVersion = version
        )
        seed.admit(id)
        online = online + id
    }

    @Test
    fun anOnlineMemberIsAskedOnceUntilItIsSettled() = runBlocking {
        join("phone")
        repeat(3) { sync.syncOnce() }
        assertEquals(listOf("phone"), asked)
        assertEquals(1, agreedRounds)
    }

    @Test
    fun aDockerNodeAnOfflineAKeylessAndARemovedDeviceAreLeftAlone() = runBlocking {
        join("docker", platform = "Docker", version = "docker")
        join("nokey", key = "")
        join("away"); online = online - "away"
        join("gone"); seed.remove("gone")
        sync.syncOnce()
        assertEquals(emptyList(), asked)
    }

    @Test
    fun aMemberThatDoesNotAnswerIsRetriedLessAndLessButAtOnceWhenItComesBack() = runBlocking {
        join("phone")
        answer = { false }
        repeat(30) { sync.syncOnce(); clock += 60_000L }
        assertEquals(5, asked.size)
        sync.cameOnline("phone")
        sync.syncOnce()
        assertEquals(6, asked.size)
    }

    @Test
    fun aMemberOnlyReachableOverARelayCostsNoBackoff() = runBlocking {
        join("phone")
        answer = { null }
        repeat(3) { sync.syncOnce() }
        assertEquals(3, asked.size)
        answer = { settled += it; true }
        sync.syncOnce()
        assertEquals(1, agreedRounds)
    }
}
