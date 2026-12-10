package com.fileapex.data.device

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.security.IdentityBinding
import com.fileapex.util.TimeUtils
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedKeyForLegacyIdTest {
    private val dao = InMemoryDeviceDao()
    private val repo = DeviceRepository(
        deviceDao = dao,
        localDeviceProvider = { LocalDeviceRef("me", setOf("192.168.1.2:8080")) }
    )

    private fun keyOf(seed: Int) = Base64.getEncoder().encodeToString(ByteArray(32) { (it + seed).toByte() })
    private val legacyId = "f83f39fb-d715-41aa-9c3e-0123456789ab"
    private val pin = "ab".repeat(32)

    private fun row(id: String = legacyId, tlsPin: String = pin, publicKey: String = "", removed: Boolean = false) = PairedDeviceEntity(
        deviceId = id, deviceName = "Peer", lastKnownIp = "192.168.1.50", port = 8080,
        publicKeyHash = "", publicKey = publicKey, rootPath = "/",
        clusterVersion = TimeUtils.now(), tlsPin = tlsPin, tlsPort = if (tlsPin.isEmpty()) 0 else 8081, isRemoved = removed
    )

    private suspend fun adopt(device: PairedDeviceEntity) {
        repo.adoptFromPairing(device.copy(tlsPin = "", tlsPort = 0))
        if (device.tlsPin.isNotBlank()) repo.recordTlsPin(device.deviceId, device.tlsPin, device.tlsPort, rejoin = true)
    }

    @Test
    fun legacyIdTakesItsKeyFromAPinnedTlsChannel() = runBlocking {
        adopt(row())
        assertTrue(repo.recordPinnedPublicKey(legacyId, keyOf(1), viaPinnedTls = true))
        assertEquals(keyOf(1), repo.getDevice(legacyId)?.publicKey)
    }

    @Test
    fun aKeyFromAPlainProbeIsNeverStoredForALegacyId() = runBlocking {
        adopt(row())
        assertFalse(repo.recordPinnedPublicKey(legacyId, keyOf(1), viaPinnedTls = false))
        assertEquals("", repo.getDevice(legacyId)?.publicKey)
    }

    @Test
    fun aLegacyIdWithoutAStoredPinTakesNoKey() = runBlocking {
        adopt(row(tlsPin = ""))
        assertFalse(repo.recordPinnedPublicKey(legacyId, keyOf(1), viaPinnedTls = true))
        assertEquals("", repo.getDevice(legacyId)?.publicKey)
    }

    @Test
    fun aStoredKeyIsNeverReplaced() = runBlocking {
        adopt(row(publicKey = keyOf(1)))
        assertFalse(repo.recordPinnedPublicKey(legacyId, keyOf(2), viaPinnedTls = true))
        assertEquals(keyOf(1), repo.getDevice(legacyId)?.publicKey)
    }

    @Test
    fun aRemovedDeviceTakesNoKey() = runBlocking {
        adopt(row())
        repo.getDevice(legacyId)?.let { dao.upsertDevice(it.copy(isRemoved = true)) }
        assertFalse(repo.recordPinnedPublicKey(legacyId, keyOf(1), viaPinnedTls = true))
    }

    @Test
    fun aDerivedIdStillNeedsItsOwnKeyEvenOverPinnedTls() = runBlocking {
        val id = IdentityBinding.deriveDeviceId(keyOf(1))
        adopt(row(id = id))
        assertFalse(repo.recordPinnedPublicKey(id, keyOf(2), viaPinnedTls = true))
        assertTrue(repo.recordPinnedPublicKey(id, keyOf(1), viaPinnedTls = true))
        assertEquals(IdentityBinding.keyHash(keyOf(1)), repo.getDevice(id)?.publicKeyHash)
    }

    @Test
    fun aMalformedKeyIsRejected() = runBlocking {
        adopt(row())
        assertFalse(repo.recordPinnedPublicKey(legacyId, "", viaPinnedTls = true))
        assertFalse(repo.recordPinnedPublicKey(legacyId, "not base64!!", viaPinnedTls = true))
        assertFalse(repo.recordPinnedPublicKey(legacyId, Base64.getEncoder().encodeToString(ByteArray(7)), viaPinnedTls = true))
    }
}
