@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.domain.reset

import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.data.identity.IDENTITY_SUITE
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.settings.AppleSettingsKvStore
import com.fileapex.security.tls.AppleSigningKeyStore
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.KeychainItemBlob
import kotlinx.cinterop.ExperimentalForeignApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleClusterResetPlatformTest {
    @Test fun anIosAppKeepsRunningThroughALeaveLikeTheDesktop() {
        assertTrue(ClusterResetPlatform.keepsAppRunning)
    }

    @Test fun leavingErasesTheTlsKeySigningKeyAndIdentityWithTheirCaches() {
        val tlsPin = AppleTlsIdentityStore.pin()
        val signingKey = AppleSigningKeyStore.signer("x").publicKey
        assertNotNull(FATlsIdentity.loadWithLabel("fileapex.tls"))
        assertNotNull(KeychainItemBlob("com.fileapex.signing", "signing_key.v1").read())

        ClusterResetPlatform.eraseKeystoreAndSecureStorage()

        assertNull(FATlsIdentity.loadWithLabel("fileapex.tls"))
        assertNull(KeychainItemBlob("com.fileapex.signing", "signing_key.v1").read())
        assertNull(KeychainItemBlob("com.fileapex.tls", "tls_rotation.v1").read())
        assertEquals(emptyList(), AppleSettingsKvStore(IDENTITY_SUITE).keys(""))
        assertNotEquals(signingKey, AppleSigningKeyStore.signer("x").publicKey, "the old signing key stayed cached")
        assertNotEquals(tlsPin, AppleTlsIdentityStore.pin())
    }
}
