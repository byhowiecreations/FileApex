package com.fileapex.security.tls

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A configured vault that cannot seal never falls back to clear text; an old plain file is sealed on its next read. */
class VaultFileNeverPlainTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val broken = object : TlsSecretVault {
        override val scheme = 7
        override fun seal(plain: ByteArray): ByteArray = throw java.security.ProviderException("keystore fault")
        override fun open(sealed: ByteArray): ByteArray = throw java.security.ProviderException("keystore fault")
    }

    private val xor = object : TlsSecretVault {
        override val scheme = 8
        override fun seal(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5a).toByte() }
        override fun open(sealed: ByteArray) = seal(sealed)
    }

    @Test
    fun aVaultFaultThrowsAndWritesNothing() {
        val dir = temp.newFolder()
        try {
            VaultFile(dir, "k.v1", listOf(broken), "Test").write("secret".toByteArray())
            fail("wrote without a working vault")
        } catch (expected: TlsIdentityUnavailableException) {
            assertFalse(File(dir, "k.v1").exists())
        }
    }

    @Test
    fun theNextVaultInTheListIsUsedWhenTheFirstFails() {
        val dir = temp.newFolder()
        val file = VaultFile(dir, "k.v1", listOf(broken, xor), "Test")
        file.write("secret".toByteArray())

        assertEquals(8, File(dir, "k.v1").readBytes()[0].toInt())
        assertArrayEquals("secret".toByteArray(), file.read())
    }

    @Test
    fun anOldPlainFileIsSealedWhenItIsRead() {
        val dir = temp.newFolder()
        File(dir, "k.v1").writeBytes(byteArrayOf(0) + "secret".toByteArray())

        val read = VaultFile(dir, "k.v1", listOf(xor), "Test").read()

        assertArrayEquals("secret".toByteArray(), read)
        assertEquals(8, File(dir, "k.v1").readBytes()[0].toInt())
        assertFalse(String(File(dir, "k.v1").readBytes()).contains("secret"))
    }

    @Test
    fun withNoVaultConfiguredTheFileStaysPlainForTests() {
        val dir = temp.newFolder()
        VaultFile(dir, "k.v1", emptyList(), "Test").write("secret".toByteArray())
        assertTrue(String(File(dir, "k.v1").readBytes()).contains("secret"))
    }
}
