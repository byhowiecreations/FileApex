package com.fileapex.security.crypto

import com.fileapex.util.Base64Std
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AppleP256KeyTest {
    private val message = "FileApex-vector".encodeToByteArray()

    // Made with openssl (PKCS#8 private key, SPKI, DER signature): the same encodings the JVM stores and verifies.
    private val pkcs8 = Base64Std.decode("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgDbutV0bcOEOkO6+KDrVuAp7A3UHJGQJu/r7zYADN+QGhRANCAATFq0r3mUpisFYLYXYAA6pfrE3NOKxU8pLh6+PwOJamsITAJT48FN+BXMTClkB8Lf2ZrBX/za4145ao0kYnWXLU")
    private val spki = Base64Std.decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAExatK95lKYrBWC2F2AAOqX6xNzTisVPKS4evj8DiWprCEwCU+PBTfgVzEwpZAfC39mawV/82uNeOWqNJGJ1ly1A==")
    private val opensslSignature = Base64Std.decode("MEUCIFCC/0DezAk2ZtMTI0bQFek57Bk20yJuvfn9N0DjTaAxAiEAzkCfDF5BoghrOCjEs2Cp+VQPpAEQRSCX+z2+fhd7ax4=")

    @Test fun anOpenSslKeyGivesTheSameSpkiAndItsSignatureVerifies() {
        val signer = AppleP256Key.signer(pkcs8)
        assertContentEquals(spki, signer.spki)
        assertTrue(EcdsaP256.verify(spki, message, opensslSignature))
    }

    @Test fun aSignatureFromTheStoredKeyVerifiesAndOnlyForItsMessage() {
        val signature = AppleP256Key.signer(pkcs8).sign(message)
        assertTrue(EcdsaP256.verify(spki, message, signature))
        assertFalse(EcdsaP256.verify(spki, "other".encodeToByteArray(), signature))
    }

    @Test fun aGeneratedKeyIsPkcs8WithAP256SpkiAndEveryKeyIsNew() {
        val first = AppleP256Key.generate()
        val second = AppleP256Key.generate()
        assertNotEquals(first.toList(), second.toList())
        val signer = AppleP256Key.signer(first)
        assertTrue(EcdsaP256.isP256Spki(signer.spki))
        assertTrue(EcdsaP256.verify(signer.spki, message, signer.sign(message)))
    }

    @Test fun garbageIsRefused() {
        assertFalse(runCatching { AppleP256Key.signer(ByteArray(40)) }.isSuccess)
    }
}
