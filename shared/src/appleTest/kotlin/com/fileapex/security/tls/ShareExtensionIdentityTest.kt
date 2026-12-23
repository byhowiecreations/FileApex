package com.fileapex.security.tls

import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.security.crypto.toByteArray
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.IOException

/** The share sheet runs in its own process: it may use the key the app made but never make, renew or replace one. */
@OptIn(ExperimentalForeignApi::class)
class ShareExtensionIdentityTest {
    private class MemoryBlob : KeychainBlob {
        var bytes: ByteArray? = null
        override fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes }
        override fun delete() { bytes = null }
    }

    private val label = "fileapex.tls.share-test.${kotlin.random.Random.nextLong()}"
    private val now = 1_800_000_000_000L

    private fun store(readOnly: Boolean, clock: () -> Long = { now }, days: Int = 90) =
        AppleTlsIdentityStore(label, MemoryBlob(), clock, validityDays = days, readOnly = readOnly)

    @Test
    fun withoutAKeyAReadOnlyStoreFailsAndCreatesNothing() {
        try {
            assertFailsWith<IOException> { store(readOnly = true).getOrCreate() }
            assertNull(FATlsIdentity.loadWithLabel(label))
        } finally {
            FATlsIdentity.deleteWithLabel(label)
        }
    }

    @Test
    fun withAKeyAReadOnlyStoreReturnsIt() {
        try {
            val made = store(readOnly = false).getOrCreate()
            val read = store(readOnly = true).getOrCreate()
            assertNotNull(read)
            kotlin.test.assertEquals(made.spki.toByteArray().toList(), read.spki.toByteArray().toList())
        } finally {
            FATlsIdentity.deleteWithLabel(label)
        }
    }

    @Test
    fun aKeyNearItsEndIsNotRenewedByAReadOnlyStore() {
        try {
            val made = store(readOnly = false).getOrCreate()
            val late = made.notAfterEpochMs - 1_000L
            val read = store(readOnly = true, clock = { late }, days = 400).getOrCreate()
            kotlin.test.assertEquals(made.notAfterEpochMs, read.notAfterEpochMs)
        } finally {
            FATlsIdentity.deleteWithLabel(label)
        }
    }
}
