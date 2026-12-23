package com.fileapex.domain.clipboard

import com.fileapex.security.E2eePrimitives
import com.fileapex.util.Base64Std
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppleE2eeInteropTest {
    private fun hex(value: String) = ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun ByteArray.toHex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private val keyA = ByteArray(32) { (it + 1).toByte() }
    private val keyB = ByteArray(32) { (it + 101).toByte() }

    @Test fun x25519MatchesRfc7748() {
        val shared = E2eePrimitives.x25519SharedSecret(
            hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
            hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        )
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552", shared.toHex())
    }

    @Test fun hkdfMatchesRfc5869CaseA1() {
        val okm = E2eePrimitives.hkdfSha256(ByteArray(22) { 0x0b }, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", okm.toHex())
    }

    @Test fun publicKeysMatchTheJvmDerivation() {
        assertEquals("B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=", Base64Std.encode(ClipboardCrypto.publicKeyFromPrivate(keyA)))
        assertEquals("VxR2nRFr92Q2rnS8eT0sMK0ZA8WaxSc4BcfiaYtBDDY=", Base64Std.encode(ClipboardCrypto.publicKeyFromPrivate(keyB)))
    }

    @Test fun aMessageSealedOnTheJvmOpensHereAndTheWakeTagMatches() {
        val pubA = Base64Std.decode("B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=")
        val salt = ClipboardCrypto.pairSalt("fx-bbb", "fx-aaa")
        assertEquals("fx-aaa|fx-bbb", salt)
        val plain = ClipboardCrypto.decrypt("rOWXLanpBY3kOf6IcrGhBNaZYDDTRPgAjD37Z90OC3UHaZ9PSSV4+D8=", keyB, pubA, salt, "ctx".encodeToByteArray())
        assertEquals("hello interop", plain.decodeToString())
        val pubB = ClipboardCrypto.publicKeyFromPrivate(keyB)
        assertEquals("Dl+klWgyTbUFFhYnjpKHNQLcHgqRH1VVsQNST0gz6VY=", Base64Std.encode(ClipboardCrypto.authenticate("wake".encodeToByteArray(), keyA, pubB, salt)))
    }

    @Test fun aRoundTripWorksAndTheWrongContextIsRefused() {
        val pubB = ClipboardCrypto.publicKeyFromPrivate(keyB)
        val pubA = ClipboardCrypto.publicKeyFromPrivate(keyA)
        val salt = ClipboardCrypto.pairSalt("x", "y")
        val sealed = ClipboardCrypto.encrypt("data".encodeToByteArray(), keyA, pubB, salt, "one".encodeToByteArray())
        assertContentEquals("data".encodeToByteArray(), ClipboardCrypto.decrypt(sealed, keyB, pubA, salt, "one".encodeToByteArray()))
        assertFailsWith<Exception> { ClipboardCrypto.decrypt(sealed, keyB, pubA, salt, "two".encodeToByteArray()) }
    }

    @Test fun generatedKeyPairsAreConsistentAndDifferent() {
        val first = ClipboardCrypto.generateKeyPair()
        val second = ClipboardCrypto.generateKeyPair()
        assertContentEquals(first.publicKey, ClipboardCrypto.publicKeyFromPrivate(first.privateKey))
        assertEquals(false, first.publicKey.contentEquals(second.publicKey))
    }
}
