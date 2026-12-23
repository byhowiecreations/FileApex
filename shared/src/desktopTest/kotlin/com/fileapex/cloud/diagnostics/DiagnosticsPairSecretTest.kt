package com.fileapex.cloud.diagnostics

import com.fileapex.di.PairSide
import com.fileapex.di.agree
import com.fileapex.security.PairLock
import java.io.File
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FA-116: Device Details over cellular adds the pair secret to its own keys once the pair has one. */
class DiagnosticsPairSecretTest {
    private val honor = PairSide("honor", "mac") { System.currentTimeMillis() }
    private val mac = PairSide("mac", "honor") { System.currentTimeMillis() }
    private val honorKeys = DiagnosticsCrypto.generateKeyPair()
    private val macKeys = DiagnosticsCrypto.generateKeyPair()

    @Before
    fun setUp() = runBlocking {
        honor.start(); mac.start()
        honor.peerKey = mac.keys.publicKeyBase64()
        mac.peerKey = honor.keys.publicKeyBase64()
    }

    @After
    fun tearDown() { honor.db.close(); mac.db.close() }

    private fun macSide() = DiagnosticsLock(mac.book, macKeys.privateKey, honorKeys.publicKey, "uid", selfId = "mac", peerId = "honor", sessionId = "s1")
    private fun honorSide(session: String = "s1") = DiagnosticsLock(honor.book, honorKeys.privateKey, macKeys.publicKey, "uid", selfId = "honor", peerId = "mac", sessionId = session)
    private val text = "{}".encodeToByteArray()

    private suspend fun fails(block: suspend () -> Unit): Boolean = try {
        block(); false
    } catch (_: Exception) {
        true
    }

    @Test
    fun theFormatMatchesAnIndependentImplementation() {
        fun bytes(from: Int, count: Int = 32) = ByteArray(count) { (from + it).toByte() }
        val root = "9c72e1024c26809c23ab1afb367433b399c8cbc50f5d3d8f364c8714d8fb962f".hexToByteArray()
        val publicA = com.fileapex.domain.clipboard.ClipboardCrypto.publicKeyFromPrivate(bytes(1))
        val opened = DiagnosticsCrypto.openWithSecret(
            "v3.00112233aabbccdd.AQIDBAUGBwgJCgsMQO/IeDxk+HBMob1uWHSqBrxjIueQj00=",
            bytes(101), publicA, "uid", root, from = "fx-aaa", to = "fx-bbb", sessionId = "s1", response = false
        )
        assertEquals("details", opened.decodeToString())
    }

    @Test
    fun withoutASecretTheOlderFormatsStillWork() = runBlocking {
        val request = macSide().seal(text, response = false, bound = true)
        assertTrue(DiagnosticsCrypto.isBound(request))
        assertEquals("{}", honorSide().open(request, response = false).decodeToString())
        val old = macSide().seal(text, response = false, bound = false)
        assertNull(PairLock.secretIdOf(old))
        assertEquals("{}", honorSide().open(old, response = false).decodeToString())
    }

    @Test
    fun withASecretRequestAndReplyUseIt() = runBlocking {
        agree(honor, mac)
        val request = macSide().seal(text, response = false, bound = true)
        assertEquals(mac.current().secretId, PairLock.secretIdOf(request))
        assertEquals("{}", honorSide().open(request, response = false).decodeToString())
        val reply = honorSide().seal(text, response = true, bound = false)
        assertEquals(mac.current().secretId, PairLock.secretIdOf(reply))
        assertEquals("{}", macSide().open(reply, response = true).decodeToString())
    }

    @Test
    fun aMessageOpensOnlyInItsOwnSessionAndDirection() = runBlocking {
        agree(honor, mac)
        val request = macSide().seal(text, response = false, bound = true)
        assertTrue(fails { honorSide("s2").open(request, response = false) })
        assertTrue(fails { honorSide().open(request, response = true) })
        assertTrue(fails { macSide().open(request, response = false) })
    }

    @Test
    fun anOlderMessageIsRefusedOnceThePairAgreed() = runBlocking {
        val request = macSide().seal(text, response = false, bound = true)
        agree(honor, mac)
        assertTrue(fails { honorSide().open(request, response = false) })
    }

    @Test
    fun aMessageOfThePairLockIsNotADetailsMessage() = runBlocking {
        agree(honor, mac)
        assertTrue(fails { honorSide().open(mac.seal("{}")!!, response = false) })
    }

    @Test
    fun theRelaySealsAndOpensOnlyThroughTheLock() {
        val relay = File("src/jvmCommon/kotlin/com/fileapex/cloud/diagnostics/DiagnosticsCloudRelayJvm.kt").readText()
        assertTrue(relay.contains("DiagnosticsLock("))
        listOf("DiagnosticsCrypto.encrypt", "DiagnosticsCrypto.decrypt").forEach { assertFalse(it, relay.contains(it)) }
    }
}
