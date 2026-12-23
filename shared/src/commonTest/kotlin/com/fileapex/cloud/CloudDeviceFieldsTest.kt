package com.fileapex.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What Google gets to hold about a device. Both backends write exactly this, so it covers Android and desktop. */
class CloudDeviceFieldsTest {
    private val plain = setOf("rootPath", "deviceName", "lastKnownIp")
    private val sealed = mapOf("sealedName" to "key.a", "sealedNet" to "key.b")

    private val presence = CloudDevicePresence(
        deviceId = "fx-1", lastKnownIp = "192.168.1.40", port = 23201, publicKeyHash = "hash",
        platform = "Mac", clientVersion = "0.24.3", clientVersionCode = 253, updatedAtEpochMs = 5L,
        hardwareFingerprint = mapOf("manufacturer" to "Apple"), sealed = sealed
    )

    private val record = CloudDeviceRecord(
        deviceId = "fx-1", deviceName = "Kitchen Mac", lastKnownIp = "192.168.1.40", port = 23201, publicKeyHash = "hash",
        platform = "Mac", clientVersion = "0.24.3", clientVersionCode = 253, updatedAtEpochMs = 5L,
        hardwareFingerprint = mapOf("manufacturer" to "Apple"), sealed = sealed
    )

    private val writes = mapOf(
        "record" to record.firestoreWrite(),
        "presence" to presence.firestoreWrite(),
        "rename" to renameWrite(5L, sealed)
    )

    @Test
    fun noWriteHoldsAPlainNameAddressPortOrFolder() = writes.forEach { (kind, write) ->
        val text = write.fields.toString()
        listOf("Kitchen", "192.168", "23201", "/").forEach { assertTrue(it !in text, "$kind publishes $it: $text") }
        assertEquals(emptySet(), write.fields.keys intersect plain, kind)
    }

    /** A merge keeps a field that is only left out, so what an older version stored has to be deleted by name. */
    @Test
    fun everyWriteDeletesThePlainFieldsAnOlderVersionStored() = writes.forEach { (kind, write) ->
        assertEquals(plain, write.removed, kind)
    }

    /** Versions up to 0.24.2 read a missing port as 8080 and could take that over a correct one. */
    @Test
    fun thePortStaysAsZeroForOlderVersions() {
        assertEquals(0, record.firestoreWrite().fields["port"])
        assertEquals(0, presence.firestoreWrite().fields["port"])
    }

    @Test
    fun theSealedCopiesAreWritten() = writes.forEach { (kind, write) ->
        sealed.forEach { (field, value) -> assertEquals(value, write.fields[field], kind) }
    }
}
