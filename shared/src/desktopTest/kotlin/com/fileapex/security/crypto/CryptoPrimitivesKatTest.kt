package com.fileapex.security.crypto

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Known-answer tests for the crypto owner. The vectors come from standards (FIPS 180-4, RFC 4231, the NIST GCM
 * specification) and from OpenSSL (the ECDSA signature), never from the code under test, so they pin the behaviour
 * on every platform the owner has an actual for.
 */
class CryptoPrimitivesKatTest {
    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun sha256MatchesTheFipsVectorsOneShotAndStreamed() {
        val abc = "abc".encodeToByteArray()
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256(abc).toHex())
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha256(ByteArray(0)).toHex())
        val streamed = Sha256Digest()
        streamed.update(abc, 0, 1)
        streamed.update(abc, 1, 2)
        assertEquals(sha256(abc).toHex(), streamed.digest().toHex())
    }

    @Test
    fun sha256DigestIsReusableAfterDigest() {
        val digest = Sha256Digest()
        digest.update("abc".encodeToByteArray(), 0, 3)
        val first = digest.digest()
        digest.update("abc".encodeToByteArray(), 0, 3)
        assertArrayEquals(first, digest.digest())
    }

    @Test
    fun hmacSha256MatchesRfc4231TestCase2() {
        val tag = hmacSha256("Jefe".encodeToByteArray(), "what do ya want for nothing?".encodeToByteArray())
        assertEquals("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843", tag.toHex())
    }

    @Test
    fun aesGcmMatchesNistTestCases13And14() {
        val key = ByteArray(32)
        val nonce = ByteArray(12)
        assertEquals("530f8afbc74536b9a963b4f1c4cb738b", AesGcm.seal(key, nonce, ByteArray(0), ByteArray(0)).toHex())
        val sealed = AesGcm.seal(key, nonce, ByteArray(0), ByteArray(16))
        assertEquals("cea7403d4d606b6e074ec5d3baf39d18" + "d0d1c8a799996bf0265b98b5d48ab919", sealed.toHex())
        assertArrayEquals(ByteArray(16), AesGcm.open(key, nonce, ByteArray(0), sealed))
    }

    @Test
    fun aesGcmBindsTheAssociatedDataAndHonoursOffsetAndLength() {
        val key = ByteArray(32) { it.toByte() }
        val nonce = ByteArray(12) { (it + 1).toByte() }
        val aad = "table.column".encodeToByteArray()
        val padded = byteArrayOf(9, 9) + "secret".encodeToByteArray() + byteArrayOf(9)
        val sealed = AesGcm.seal(key, nonce, aad, padded, 2, 6)
        assertEquals(6 + AesGcm.TAG_BYTES, sealed.size)
        assertArrayEquals("secret".encodeToByteArray(), AesGcm.open(key, nonce, aad, sealed))
        val inLarger = byteArrayOf(1) + sealed + byteArrayOf(2)
        assertArrayEquals("secret".encodeToByteArray(), AesGcm.open(key, nonce, aad, inLarger, 1, sealed.size))
        assertThrows(CryptoException::class.java) { AesGcm.open(key, nonce, "other.column".encodeToByteArray(), sealed) }
    }

    @Test
    fun aesGcmRejectsATamperedWrongKeyOrWrongNonce() {
        val key = ByteArray(32) { 7 }
        val nonce = ByteArray(12) { 3 }
        val sealed = AesGcm.seal(key, nonce, ByteArray(0), "hello".encodeToByteArray())
        for (index in sealed.indices) {
            val bad = sealed.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertThrows("byte $index", CryptoException::class.java) { AesGcm.open(key, nonce, ByteArray(0), bad) }
        }
        assertThrows(CryptoException::class.java) { AesGcm.open(ByteArray(32) { 8 }, nonce, ByteArray(0), sealed) }
        assertThrows(CryptoException::class.java) { AesGcm.open(key, ByteArray(12) { 4 }, ByteArray(0), sealed) }
        assertThrows(CryptoException::class.java) { AesGcm.open(key, nonce, ByteArray(0), ByteArray(AesGcm.TAG_BYTES - 1)) }
    }

    @Test
    fun constantTimeEqualsComparesContentAndLength() {
        assertTrue(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertTrue(constantTimeEquals(ByteArray(0), ByteArray(0)))
        assertFalse(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertFalse(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2)))
        assertFalse(constantTimeEquals(ByteArray(0), byteArrayOf(0)))
    }

    @Test
    fun theJvmComparisonIsTheJdksConstantTimeOne() {
        val source = java.io.File(java.io.File("src/jvmCommon").takeIf { it.isDirectory } ?: java.io.File("shared/src/jvmCommon"), "kotlin/com/fileapex/security/crypto/JvmCrypto.kt").readText()
        assertTrue(source.contains("actual fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)"))
    }

    @Test
    fun secureRandomBytesHaveTheRequestedSizeAndDiffer() {
        assertEquals(0, secureRandomBytes(0).size)
        assertEquals(32, secureRandomBytes(32).size)
        assertNotEquals(secureRandomBytes(32).toHex(), secureRandomBytes(32).toHex())
        assertTrue(secureRandomBytes(64).any { it.toInt() != 0 })
        assertThrows(IllegalArgumentException::class.java) { secureRandomBytes(-1) }
    }

    @Test
    fun secureRandomIntStaysInRangeAndCoversIt() {
        assertEquals(0, secureRandomInt(1))
        val seen = BooleanArray(10)
        repeat(5000) {
            val value = secureRandomInt(10)
            assertTrue(value in 0..9)
            seen[value] = true
        }
        assertTrue(seen.all { it })
        assertThrows(IllegalArgumentException::class.java) { secureRandomInt(0) }
        assertThrows(IllegalArgumentException::class.java) { secureRandomInt(-5) }
        repeat(200) { assertTrue(secureRandomInt(1_000_000) in 0 until 1_000_000) }
    }

    @Test
    fun secureRandomLongVaries() {
        val draws = (1..8).map { secureRandomLong() }.toSet()
        assertTrue(draws.size > 1)
    }

    private val katSpki = Base64.getDecoder().decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEaJBqXZA3KfBydbQP+p+X7w3IVcrn0c45Z1PO9CNZgpXVbdHvc5gyDxIoJtI9aTf98GlXwYpQYqvjVUFxLmV9LA==")
    private val katMessage = "fileapex-kat-v1".encodeToByteArray()
    private val katSignature = hex("3046022100eee1a9bbdae9ede2656e067c64337691bafa725bc1d09a77a5e49226cbb27734022100e79883a9fe3e60234d6f3a8bc21a94ef968d7186489be1910f478a813fea4993")
    private val katPkcs8 = Base64.getDecoder().decode("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQghygyyRaCcUZQTJmapR/ChS9L3ijXdGUur5dNVi2EoZOhRANCAARokGpdkDcp8HJ1tA/6n5fvDchVyufRzjlnU870I1mCldVt0e9zmDIPEigm0j1pN/3waVfBilBiq+NVQXEuZX0s")

    @Test
    fun ecdsaP256VerifiesAnOpenSslSignatureAndRejectsAnyChange() {
        assertTrue(EcdsaP256.verify(katSpki, katMessage, katSignature))
        assertFalse(EcdsaP256.verify(katSpki, "fileapex-kat-v2".encodeToByteArray(), katSignature))
        for (index in katSignature.indices) {
            val bad = katSignature.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertFalse("byte $index", EcdsaP256.verify(katSpki, katMessage, bad))
        }
        assertFalse(EcdsaP256.verify(katSpki, katMessage, ByteArray(0)))
        assertFalse(EcdsaP256.verify(katSpki, katMessage, katSignature + byteArrayOf(0)))
    }

    @Test
    fun ecdsaP256NeverThrowsOnGarbageKeys() {
        assertFalse(EcdsaP256.verify(ByteArray(0), katMessage, katSignature))
        assertFalse(EcdsaP256.verify(ByteArray(91) { 1 }, katMessage, katSignature))
        assertFalse(EcdsaP256.verify(katSpki.copyOf(katSpki.size - 1), katMessage, katSignature))
    }

    @Test
    fun isP256SpkiAcceptsOnlyAP256PublicKeyThatParses() {
        assertTrue(EcdsaP256.isP256Spki(katSpki))
        val ed25519 = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00) + ByteArray(32) { 5 }
        assertFalse(EcdsaP256.isP256Spki(ed25519))
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair().public.encoded
        assertFalse(EcdsaP256.isP256Spki(p384))
        assertFalse(EcdsaP256.isP256Spki(ByteArray(0)))
        assertFalse(EcdsaP256.isP256Spki(katSpki.copyOf(katSpki.size - 3)))
    }

    @Test
    fun theSignerProducesSignaturesThatBothTheOwnerAndTheJcaVerify() {
        val factory = KeyFactory.getInstance("EC")
        val signer = JcaEcdsaP256Signer(factory.generatePrivate(PKCS8EncodedKeySpec(katPkcs8)), factory.generatePublic(X509EncodedKeySpec(katSpki)))
        assertArrayEquals(katSpki, signer.spki)
        val signature = signer.sign(katMessage)
        assertTrue(EcdsaP256.verify(katSpki, katMessage, signature))
        assertTrue(Signature.getInstance("SHA256withECDSA").run { initVerify(factory.generatePublic(X509EncodedKeySpec(katSpki))); update(katMessage); verify(signature) })
        assertFalse(EcdsaP256.verify(katSpki, "other".encodeToByteArray(), signature))
    }
}
