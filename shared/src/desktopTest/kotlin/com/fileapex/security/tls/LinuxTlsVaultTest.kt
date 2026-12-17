package com.fileapex.security.tls

import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.security.CommandRunner
import com.fileapex.security.FileKeyVault
import com.fileapex.security.SecretAes
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Linux seals the TLS identity and signing key with the key file, never plain; a blob an older version wrapped with the keyring still opens. */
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

    private fun vault(keyring: FakeKeyring, dir: File = temp.newFolder()) = LinuxTlsVault(FileKeyVault(dir), keyring)

    /** A blob as the previous version wrote it: wrapped with a key held in the keyring. */
    private fun keyringBlob(keyring: FakeKeyring, plain: ByteArray): ByteArray {
        val key = ByteArray(32) { it.toByte() }
        keyring.items["wrap-key"] = key.joinToString("") { "%02x".format(it) }
        return byteArrayOf(LinuxTlsVault.KIND_KEYRING) + SecretAes.seal(key, plain)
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
        val sealed = keyringBlob(keyring, "secret".toByteArray())
        keyring.items.clear()

        try {
            vault(keyring).open(sealed)
            fail("opened without the keyring key")
        } catch (expected: SecretUnavailableException) {
            assertTrue(keyring.items.isEmpty())
        }
    }
}
