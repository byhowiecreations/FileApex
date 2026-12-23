package com.fileapex.data.db.seal

import java.security.SecureRandom
import org.junit.Assert.*
import org.junit.Test

class FieldSealerTest {
    private fun key() = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val sealer = FieldSealer(key())

    @Test fun roundTrips() {
        val stored = sealer.seal("messages", "content", "hello é中")
        assertTrue(stored.startsWith(FieldSealer.PREFIX))
        assertFalse(stored.contains("hello"))
        assertEquals("hello é中", sealer.open("messages", "content", stored))
    }

    @Test fun theStoredFormatIsTheOneOnDiskFromEarlierBuilds() {
        val key = ByteArray(32) { (it * 3).toByte() }
        val nonce = ByteArray(12) { (it + 40).toByte() }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, nonce))
        cipher.updateAAD("messages.content".encodeToByteArray())
        val stored = FieldSealer.PREFIX + java.util.Base64.getEncoder().encodeToString(nonce + cipher.doFinal("kept text".encodeToByteArray()))
        assertEquals("kept text", FieldSealer(key).open("messages", "content", stored))
        val fresh = FieldSealer(key).seal("messages", "content", "new text")
        val raw = java.util.Base64.getDecoder().decode(fresh.removePrefix(FieldSealer.PREFIX))
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        cipher.updateAAD("messages.content".encodeToByteArray())
        assertEquals("new text", cipher.doFinal(raw, 12, raw.size - 12).decodeToString())
    }

    @Test fun sameTextSealsDifferentlyEachTime() {
        assertNotEquals(sealer.seal("messages", "content", "same"), sealer.seal("messages", "content", "same"))
    }

    @Test fun emptyStaysEmptyAndPlainPassesThrough() {
        assertEquals("", sealer.seal("messages", "content", ""))
        assertEquals("", sealer.open("messages", "content", ""))
        assertEquals("legacy text", sealer.open("messages", "content", "legacy text"))
    }

    @Test fun aValueCannotMoveToAnotherColumn() {
        val stored = sealer.seal("messages", "content", "secret")
        assertNull(sealer.open("messages", "senderName", stored))
        assertNull(sealer.open("checklist_items", "text", stored))
    }

    @Test fun aWrongKeyOrATamperedValueIsNotOpened() {
        val stored = sealer.seal("messages", "content", "secret")
        assertNull(FieldSealer(key()).open("messages", "content", stored))
        val tampered = stored.dropLast(3) + if (stored.endsWith("AAA")) "BBB" else "AAA"
        assertNull(sealer.open("messages", "content", tampered))
        assertNull(sealer.open("messages", "content", FieldSealer.PREFIX + "not base64 !!"))
        assertNull(sealer.open("messages", "content", FieldSealer.PREFIX + "AAAA"))
    }

    @Test fun onlyA32ByteKeyIsAccepted() {
        assertThrows(IllegalArgumentException::class.java) { FieldSealer(ByteArray(16)) }
    }

    @Test fun isSealedRecognisesThePrefix() {
        assertTrue(sealer.isSealed(sealer.seal("a", "b", "x")))
        assertFalse(sealer.isSealed("x"))
        assertFalse(sealer.isSealed(""))
    }
}
