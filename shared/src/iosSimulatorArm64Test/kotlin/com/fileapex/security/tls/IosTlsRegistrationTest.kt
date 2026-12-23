@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.di.FileApexServices
import com.fileapex.membership.ChainSigning
import com.fileapex.membership.MembershipKeys
import com.fileapex.platform.currentTimeMillis
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IosTlsRegistrationTest {
    private class MemoryBlob : KeychainBlob {
        var bytes: ByteArray? = null
        override fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes }
        override fun delete() { bytes = null }
    }

    private val tls = AppleTlsIdentityStore("registration-test", MemoryBlob(), ::currentTimeMillis)

    @AfterTest fun clean() {
        tls.delete()
        ChainSigning.provider = { null }
        ChainSigning.keys = { null }
        TlsFrontProvider.factory = null
    }

    @Test fun theChainSignsAsThisDeviceWithTheStoredKey() {
        val signingKeys = AppleSigningKeyStore(MemoryBlob())
        IosTlsRegistration.install(tls, signingKeys)
        val signer = assertNotNull(ChainSigning.provider())
        assertEquals(FileApexServices.localIdentity.deviceId, signer.deviceId)
        assertEquals(signingKeys.signer("x").publicKey, signer.publicKey)
        val bytes = "record".encodeToByteArray()
        assertTrue(MembershipKeys.verify(signer.publicKey, bytes, signer.sign(bytes)))
        assertEquals(signingKeys, ChainSigning.keys())
    }

    @Test fun renewingAfterARemovalGivesNewTlsAndSigningKeys() {
        val signingKeys = AppleSigningKeyStore(MemoryBlob())
        IosTlsRegistration.install(tls, signingKeys)
        val oldSigning = signingKeys.signer("x").publicKey
        val oldPin = tls.pin()
        ChainSigning.renew()
        assertNotEquals(oldSigning, signingKeys.signer("x").publicKey)
        tls.replaceForRejoin()
        assertNotEquals(oldPin, tls.pin())
    }

    @Test fun theFrontFactoryIsRegistered() {
        IosTlsRegistration.install(tls, AppleSigningKeyStore(MemoryBlob()))
        assertNotNull(TlsFrontProvider.factory)
    }
}
