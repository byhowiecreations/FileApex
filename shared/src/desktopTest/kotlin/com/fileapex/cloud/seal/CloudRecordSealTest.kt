package com.fileapex.cloud.seal

import com.fileapex.cloud.CloudDevicePresence
import com.fileapex.cloud.CloudDeviceRecord
import com.fileapex.cloud.CloudDeviceRecordParsing
import com.fileapex.cloud.CloudDeviceWrite
import com.fileapex.cloud.firestoreWrite
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CloudRecordSealTest {
    private var stored = ""

    private fun record(code: Int = 253) = CloudDeviceRecord(
        deviceId = "dev-1", deviceName = "Kitchen Tablet", lastKnownIp = "192.168.1.40", port = 8080, publicKeyHash = "h",
        platform = "android", clientVersion = "0.19.8b", clientVersionCode = code, updatedAtEpochMs = 5L
    )

    private fun presence() = CloudDevicePresence(
        deviceId = "dev-1", lastKnownIp = "192.168.1.40", port = 8080, publicKeyHash = "h",
        platform = "android", clientVersion = "0.19.8b", clientVersionCode = 253, updatedAtEpochMs = 5L
    )

    private fun asFirestore(r: CloudDeviceRecord): Map<String, Any?> = r.firestoreWrite().fields

    @Before
    fun setUp() {
        stored = ""
        ClusterRecordKeys.read = { stored }
        ClusterRecordKeys.write = { stored = it }
        ClusterRecordKeys.forgetForTests()
        ClusterRecordKeys.onChanged = {}
    }

    @After
    fun tearDown() = ClusterRecordKeys.forgetForTests()

    private fun assertNothingPlain(write: CloudDeviceWrite) {
        assertTrue(write.fields.keys.none { it in setOf("deviceName", "lastKnownIp", "rootPath") })
        assertEquals(0, write.fields["port"])
        assertFalse(write.fields.values.any { "Kitchen" in it.toString() || "192.168" in it.toString() })
    }

    @Test
    fun anOlderDeviceInTheListDoesNotBringThePlainFieldsBack() {
        CloudDeviceRecordParsing.fromFirestoreMap(mapOf("deviceId" to "old", "clientVersionCode" to 220), "old")
        assertNothingPlain(CloudRecordSeal.outgoing(record()).firestoreWrite())
    }

    @Test
    fun aListEntryWithoutAVersionDoesNotBringThePlainFieldsBack() {
        CloudDeviceRecordParsing.fromFirestoreMap(mapOf("fcmToken" to "t"), "stub")
        assertNothingPlain(CloudRecordSeal.outgoing(presence()).firestoreWrite())
    }

    @Test
    fun theFirstRegistrationBeforeTheListIsReadHoldsNothingPlain() {
        val write = CloudRecordSeal.outgoing(record()).firestoreWrite()
        assertNothingPlain(write)
        assertTrue(write.fields.keys.containsAll(listOf(CloudRecordSeal.FIELD_NAME, CloudRecordSeal.FIELD_NET)))
    }

    /** The vault can be closed, so there is no key; the plain fields are no way out. */
    @Test
    fun aWriteWithoutSealedFieldsHoldsNothingPlainEither() {
        assertNothingPlain(record().firestoreWrite())
        assertNothingPlain(presence().firestoreWrite())
    }

    @Test
    fun aMissingPortIsReadAsUnknown() =
        assertEquals(0, CloudDeviceRecordParsing.fromFirestoreMap(mapOf("deviceId" to "fx-1"), "fx-1").port)

    @Test
    fun aDeviceWithTheKeyReadsNameAddressAndPortBack() {
        val read = CloudDeviceRecordParsing.fromFirestoreMap(asFirestore(CloudRecordSeal.outgoing(record())), "dev-1")
        assertEquals("Kitchen Tablet", read.deviceName)
        assertEquals("192.168.1.40", read.lastKnownIp)
        assertEquals(8080, read.port)
    }

    @Test
    fun aDeviceWithoutTheKeySeesNothingPersonal() {
        val data = asFirestore(CloudRecordSeal.outgoing(record()))
        stored = ""
        ClusterRecordKeys.forgetForTests()
        val read = CloudDeviceRecordParsing.fromFirestoreMap(data, "dev-1")
        assertEquals("", read.deviceName)
        assertEquals("", read.lastKnownIp)
    }

    @Test
    fun aSealedValueDoesNotOpenOnAnotherDevicesRecord() {
        val data = asFirestore(CloudRecordSeal.outgoing(record())).toMutableMap()
        data["deviceId"] = "dev-2"
        val read = CloudDeviceRecordParsing.fromFirestoreMap(data, "dev-2")
        assertEquals("", read.deviceName)
    }

    @Test
    fun theRenamePatchSealsTheNewName() {
        val sealed = CloudRecordSeal.forRename("dev-1", "Den Laptop")
        assertFalse(sealed.getValue(CloudRecordSeal.FIELD_NAME).contains("Den"))
    }

    @Test
    fun theHigherEpochWinsAndEqualEpochsSettleOnTheLowerId() {
        val low = ClusterRecordKey.generate(1)
        val high = ClusterRecordKey.generate(2)
        assertTrue(high.beats(low))
        assertFalse(low.beats(high))
        val a = ClusterRecordKey(1, "aaaa", low.toJson().let { ClusterRecordKey.fromJson(it)!!.let { k -> java.util.Base64.getEncoder().encodeToString(k.bytes()) } })
        val b = ClusterRecordKey(1, "bbbb", java.util.Base64.getEncoder().encodeToString(low.bytes()))
        assertTrue(a.beats(b))
        assertFalse(b.beats(a))
        assertTrue(low.beats(null))
    }

    @Test
    fun adoptingAPeersKeyReplacesOnlyAWeakerOne() {
        val own = ClusterRecordKeys.ensure()!!
        var changes = 0
        ClusterRecordKeys.onChanged = { changes++ }
        assertFalse(ClusterRecordKeys.adopt(own))
        val better = ClusterRecordKey.generate(own.epoch + 1)
        assertTrue(ClusterRecordKeys.adopt(better))
        assertEquals(better.id, ClusterRecordKeys.current()!!.id)
        assertEquals(1, changes)
        assertFalse(ClusterRecordKeys.adopt(own))
    }

    @Test
    fun rotatingRaisesTheEpochAndOnlyWhenAKeyExists() {
        ClusterRecordKeys.rotate(4L)
        assertNull(ClusterRecordKeys.current())
        val first = ClusterRecordKeys.ensure()!!
        ClusterRecordKeys.rotate(4L)
        assertEquals(first.epoch + 1, ClusterRecordKeys.current()!!.epoch)
        assertNotEquals(first.id, ClusterRecordKeys.current()!!.id)
        assertEquals(4L, ClusterRecordKeys.current()!!.chainSeq)
    }

    @Test
    fun aMalformedKeyIsNotAdopted() {
        assertNull(ClusterRecordKey.fromJson("""{"epoch":1,"id":"x","keyBase64":"AAAA"}"""))
        assertNull(ClusterRecordKey.fromJson("not json"))
    }

    /** A device without a key yet stores a blank value; that is not a damaged key. */
    @Test
    fun noKeyYetIsNotReportedAsAFailure() {
        val step = "ClusterRecordKey: json.decodeFromString"
        com.fileapex.util.lastFailures.remove(step)
        assertNull(ClusterRecordKey.fromJson(""))
        assertFalse(com.fileapex.util.lastFailures.containsKey(step))
        assertNull(ClusterRecordKey.fromJson("damaged"))
        assertTrue(com.fileapex.util.lastFailures.containsKey(step))
        com.fileapex.util.lastFailures.remove(step)
    }
}
