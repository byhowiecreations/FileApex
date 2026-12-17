package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.settings.PinSettings
import com.fileapex.data.settings.SettingsKvStore
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The real server asks for the Browse PIN, and locks out a peer that keeps guessing only when the owner turned the lockout on. */
class ServerPinLockoutTest {
    private class MemoryKvStore : SettingsKvStore {
        private val data = mutableMapOf<String, Any>()
        override fun contains(key: String): Boolean = key in data
        override fun getBoolean(key: String, default: Boolean): Boolean = (data[key] as? Boolean) ?: default
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getString(key: String, default: String): String = (data[key] as? String) ?: default
        override fun putString(key: String, value: String) { data[key] = value }
        override fun getInt(key: String, default: Int): Int = (data[key] as? Int) ?: default
        override fun putInt(key: String, value: Int) { data[key] = value }
        override fun getLong(key: String, default: Long): Long = (data[key] as? Long) ?: default
        override fun putLong(key: String, value: Long) { data[key] = value }
        override fun keys(prefix: String): List<String> = data.keys.filter { it.startsWith(prefix) }
        override fun remove(key: String) { data.remove(key) }
        override fun clear() { data.clear() }
    }

    private lateinit var peer: PinnedPeerFixture
    private lateinit var home: File
    private val pin = PinSettings(MemoryKvStore())

    @Before
    fun start() {
        home = Files.createTempDirectory("fileapex-pin").toFile()
        pin.setRequiredEnabled(true)
        pin.setDevicePin("4821")
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" },
                pinSettings = { pin }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        peer.stop()
        home.deleteRecursively()
    }

    private fun list(pinValue: String): Int {
        val connection = peer.connection("/api/v1/files/list?path=" + java.net.URLEncoder.encode(home.absolutePath, "UTF-8"))
        connection.setRequestProperty(PeerPinHeader.NAME, pinValue)
        return try {
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun theRightPinIsAcceptedAndAWrongOneIsRefused() {
        assertEquals(200, list("4821"))
        assertEquals(403, list("0000"))
    }

    @Test
    fun withTheLockoutOnFiveWrongGuessesLockThePeerOutEvenWithTheRightPin() {
        pin.setLockoutEnabled(true)
        repeat(5) { assertEquals(403, list("0000")) }
        assertEquals(429, list("4821"))
    }

    @Test
    fun withTheLockoutOffAPeerCanKeepGuessingAndTheRightPinStillWorks() {
        pin.setLockoutEnabled(false)
        repeat(8) { assertEquals(403, list("0000")) }
        assertEquals(200, list("4821"))
    }

    @Test
    fun withNoPinRequiredEveryRequestPasses() {
        pin.setRequiredEnabled(false)
        assertEquals(200, list(""))
    }
}
