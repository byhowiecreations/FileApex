package com.fileapex.security.tls

import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.security.CommandRunner
import com.fileapex.security.FileKeyVault
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Linux seals the TLS identity and signing key with the desktop keyring when there is one, else with the key file; never plain. */
class LinuxTlsVaultTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class FakeKeyring(var reachable: Boolean = true) : CommandRunner {
        val items = mutableMapOf<String, String>()
        var stores = 0

        override fun run(args: List<String>, stdin: String?): Pair<Int, String> {
            if (!reachable) return 1 to ""
            val key = args.last()
            return when (args[1]) {
                "lookup" -> items[key]?.let { 0 to it } ?: (1 to "")
                "store" -> { stores++; items[key] = stdin.orEmpty().trim(); 0 to "" }
                else -> 1 to ""
            }
        }
    }

    private fun vault(keyring: FakeKeyring, dir: File = temp.newFolder(), sealedFiles: List<File> = emptyList()) =
        LinuxTlsVault(FileKeyVault(dir), keyring, sealedFiles)

    @Test
    fun withAKeyringTheKeyringWrapsTheSecret() {
        val keyring = FakeKeyring()
        val sealed = vault(keyring).seal("secret".toByteArray())

        assertEquals(LinuxTlsVault.KIND_KEYRING, sealed[0])
        assertEquals(1, keyring.stores)
        assertArrayEquals("secret".toByteArray(), vault(keyring).open(sealed))
        assertEquals(1, keyring.stores)
    }

    @Test
    fun withoutAKeyringTheKeyFileWrapsTheSecretAndNeverPlain() {
        val keyring = FakeKeyring(reachable = false)
        val dir = temp.newFolder()
        val plain = "secret".toByteArray()

        val sealed = vault(keyring, dir).seal(plain)

        assertEquals(LinuxTlsVault.KIND_FILE, sealed[0])
        assertFalse(String(sealed).contains("secret"))
        assertArrayEquals(plain, vault(keyring, dir).open(sealed))
    }

    @Test
    fun aKeyringBlobWhoseKeyIsGoneIsReportedNeverReplaced() {
        val keyring = FakeKeyring()
        val sealed = vault(keyring).seal("secret".toByteArray())
        keyring.items.clear()

        try {
            vault(keyring).open(sealed)
            fail("opened without the keyring key")
        } catch (expected: SecretUnavailableException) {
            assertTrue(keyring.items.isEmpty())
        }
    }

    @Test
    fun aKeyringKeyIsNeverCreatedOverAFileAlreadySealedWithOne() {
        val keyring = FakeKeyring()
        val first = vault(keyring).seal("one".toByteArray())
        val sealedFile = temp.newFile("tls_identity.v1").also { it.writeBytes(byteArrayOf(LinuxTlsVault.SCHEME.toByte()) + first) }
        keyring.items.clear()

        val second = vault(keyring, sealedFiles = listOf(sealedFile)).seal("two".toByteArray())

        assertEquals(LinuxTlsVault.KIND_FILE, second[0])
        assertEquals(1, keyring.stores)
        assertTrue(keyring.items.isEmpty())
    }
}
