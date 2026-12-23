package com.fileapex.security

import com.fileapex.data.settings.SecretSealer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class AppleKeychainSealerTest {
    private val service = "com.fileapex.test.sealer"

    @AfterTest fun clean() = AppleKeychain.delete(service, "master")

    @Test fun sealedBytesOpenAgainAndDoNotContainThePlainText() {
        val sealer: SecretSealer = KeychainSecretSealer(service)
        val plain = "correct horse battery staple".encodeToByteArray()
        val sealed = sealer.seal(plain)
        assertContentEquals(plain, sealer.open(sealed))
        assertFalse(sealed.decodeToString().contains("horse"))
    }

    @Test fun twoSealsOfTheSameTextDiffer() {
        val sealer = KeychainSecretSealer(service)
        val plain = ByteArray(40) { it.toByte() }
        assertNotEquals(sealer.seal(plain).toList(), sealer.seal(plain).toList())
    }

    @Test fun theKeyLivesInTheKeychainSoANewInstanceOpensOldData() {
        val sealed = KeychainSecretSealer(service).seal("kept".encodeToByteArray())
        assertContentEquals("kept".encodeToByteArray(), KeychainSecretSealer(service).open(sealed))
    }

    @Test fun aTamperedBlobIsRefused() {
        val sealer = KeychainSecretSealer(service)
        val sealed = sealer.seal("data".encodeToByteArray())
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 1).toByte()
        assertFailsWith<com.fileapex.security.crypto.CryptoException> { sealer.open(sealed) }
    }

    @Test fun aWipedKeyCannotOpenOldDataAndANewKeyIsMade() {
        val sealer = KeychainSecretSealer(service)
        val sealed = sealer.seal("gone".encodeToByteArray())
        AppleKeychain.delete(service, "master")
        assertFailsWith<com.fileapex.security.crypto.CryptoException> { KeychainSecretSealer(service).open(sealed) }
    }

    @Test fun keychainItemsRoundTripAndDelete() {
        AppleKeychain.delete(service, "x")
        kotlin.test.assertNull(AppleKeychain.read(service, "x"))
        AppleKeychain.write(service, "x", byteArrayOf(1, 2, 3))
        assertContentEquals(byteArrayOf(1, 2, 3), AppleKeychain.read(service, "x"))
        AppleKeychain.write(service, "x", byteArrayOf(9))
        assertContentEquals(byteArrayOf(9), AppleKeychain.read(service, "x"))
        AppleKeychain.delete(service, "x")
        kotlin.test.assertNull(AppleKeychain.read(service, "x"))
    }
}
