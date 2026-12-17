package com.fileapex.security.tls

import com.fileapex.security.CommandRunner
import com.fileapex.security.FileKeyVault
import com.fileapex.security.SecretAes
import java.io.File
import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A service started before login has no unlocked keyring, so the TLS identity and signing key must not depend on it.
 * Blobs an older version wrapped with the keyring are re-wrapped to the key file the first time they are read.
 */
class LinuxTlsVaultRewrapTest {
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

    /** What the previous version wrote: scheme 6, wrapped with a keyring key. */
    private class KeyringWrappingVault(private val keyring: FakeKeyring) : TlsSecretVault {
        override val scheme = LinuxTlsVault.SCHEME
        private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }

        init {
            keyring.items["wrap-key"] = key.joinToString("") { "%02x".format(it) }
        }

        override fun seal(plain: ByteArray) = byteArrayOf(LinuxTlsVault.KIND_KEYRING) + SecretAes.seal(key, plain)
        override fun open(sealed: ByteArray) = SecretAes.open(key, sealed.copyOfRange(1, sealed.size))
    }

    private fun currentVault(keyring: FakeKeyring, directory: File) =
        LinuxTlsVault(FileKeyVault(File(directory, "keys"), "tls-wrap.key"), keyring)

    private fun kindOf(file: File): Byte = file.readBytes()[1]

    @Test
    fun aNewSecretIsAlwaysWrappedWithTheKeyFileEvenWhenTheKeyringWorks() {
        val keyring = FakeKeyring()
        val sealed = currentVault(keyring, temp.newFolder()).seal("secret".toByteArray())

        assertEquals(LinuxTlsVault.KIND_FILE, sealed[0])
        assertEquals(0, keyring.stores)
    }

    @Test
    fun onlyAKeyringBlobAsksToBeSealedAgain() {
        val keyring = FakeKeyring()
        val vault = currentVault(keyring, temp.newFolder())

        assertTrue(vault.needsReseal(KeyringWrappingVault(keyring).seal("a".toByteArray())))
        assertFalse(vault.needsReseal(vault.seal("a".toByteArray())))
    }

    @Test
    fun aBlobTheOldVersionWrappedWithTheKeyringStillOpens() {
        val keyring = FakeKeyring()
        val old = KeyringWrappingVault(keyring).seal("secret".toByteArray())

        assertArrayEquals("secret".toByteArray(), currentVault(keyring, temp.newFolder()).open(old))
    }

    @Test
    fun theIdentityAndSigningKeyMoveToTheKeyFileAndThenOpenWithNoKeyring() {
        val keyring = FakeKeyring()
        val directory = temp.newFolder()
        val old = TlsIdentityStore(directory, listOf(KeyringWrappingVault(keyring)))
        val pin = old.getOrCreate().pin
        val signingPublic = old.signingKeys.getOrCreate().public.encoded
        assertEquals(LinuxTlsVault.KIND_KEYRING, kindOf(File(directory, "tls_identity.v1")))
        assertEquals(LinuxTlsVault.KIND_KEYRING, kindOf(File(directory, "signing_key.v1")))

        val migrated = TlsIdentityStore(directory, listOf(currentVault(keyring, directory)))
        assertEquals(pin, migrated.getOrCreate().pin)
        assertArrayEquals(signingPublic, migrated.signingKeys.getOrCreate().public.encoded)
        assertEquals(LinuxTlsVault.KIND_FILE, kindOf(File(directory, "tls_identity.v1")))
        assertEquals(LinuxTlsVault.KIND_FILE, kindOf(File(directory, "signing_key.v1")))

        keyring.reachable = false
        val atBoot = TlsIdentityStore(directory, listOf(currentVault(keyring, directory)))
        assertEquals(pin, atBoot.getOrCreate().pin)
        assertArrayEquals(signingPublic, atBoot.signingKeys.getOrCreate().public.encoded)
    }

    @Test
    fun whenTheKeyringCannotBeReadTheBlobIsReportedAndLeftExactlyAsItWas() {
        val keyring = FakeKeyring()
        val directory = temp.newFolder()
        TlsIdentityStore(directory, listOf(KeyringWrappingVault(keyring))).getOrCreate()
        val before = File(directory, "tls_identity.v1").readBytes()
        keyring.reachable = false

        try {
            TlsIdentityStore(directory, listOf(currentVault(keyring, directory))).getOrCreate()
            fail("opened a keyring blob without the keyring")
        } catch (expected: TlsIdentityUnavailableException) {
            assertArrayEquals(before, File(directory, "tls_identity.v1").readBytes())
        }
    }

    @Test
    fun aMigratedIdentityIsNotRewrittenOnEveryStart() {
        val keyring = FakeKeyring()
        val directory = temp.newFolder()
        TlsIdentityStore(directory, listOf(KeyringWrappingVault(keyring))).getOrCreate()
        TlsIdentityStore(directory, listOf(currentVault(keyring, directory))).getOrCreate()
        val file = File(directory, "tls_identity.v1")
        val written = file.readBytes()

        TlsIdentityStore(directory, listOf(currentVault(keyring, directory))).getOrCreate()

        assertArrayEquals(written, file.readBytes())
    }
}
