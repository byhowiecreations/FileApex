package com.fileapex.data.db.seal

import com.fileapex.cloud.seal.ClusterRecordKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Callers erase their copy of the key as soon as the sealer is made; the sealer must go on with the real key, never with zeros. */
class FieldSealerKeyOwnershipTest {
    private val zeros = FieldSealer(ByteArray(FieldSealer.KEY_BYTES))

    @Test
    fun erasingTheCallersKeyDoesNotChangeTheSealer() {
        val key = ByteArray(FieldSealer.KEY_BYTES) { (it + 1).toByte() }
        val sealer = FieldSealer(key)
        val before = sealer.seal("t", "c", "secret")
        key.fill(0)
        assertEquals("secret", sealer.open("t", "c", before))
        assertNull(zeros.open("t", "c", sealer.seal("t", "c", "secret")))
    }

    @Test
    fun theClusterRecordKeySealsWithItsOwnKey() {
        val sealed = ClusterRecordKey.generate().sealer().seal("t", "c", "Living room")
        assertNull(zeros.open("t", "c", sealed))
    }

    @Test
    fun twoClusterRecordKeysCannotReadEachOther() {
        val sealed = ClusterRecordKey.generate().sealer().seal("t", "c", "Living room")
        assertNull(ClusterRecordKey.generate().sealer().open("t", "c", sealed))
    }
}
