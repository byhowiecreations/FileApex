package com.fileapex.security.tls

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A TLS identity that cannot be opened is shown to the user instead of silently serving plain HTTP. */
class TlsUnavailableSurfacedTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun anIdentityThatCannotBeOpenedRaisesTheFlag() {
        val dir = temp.newFolder("bad")
        File(dir, "tls_identity.v1").writeBytes(byteArrayOf(9, 1, 2, 3))
        LocalTlsInfo.unavailable.value = false

        assertNull(TlsFrontFactory.openIdentity(TlsIdentityStore(dir, emptyList())))

        assertTrue(LocalTlsInfo.unavailable.value)
    }

    @Test
    fun anIdentityThatOpensClearsTheFlag() {
        LocalTlsInfo.unavailable.value = true

        val identity = TlsFrontFactory.openIdentity(TlsIdentityStore(temp.newFolder("good"), emptyList()))

        assertTrue(identity != null)
        assertFalse(LocalTlsInfo.unavailable.value)
    }

    @Test
    fun noStoreYetIsNotAFault() {
        LocalTlsInfo.unavailable.value = false
        assertNull(TlsFrontFactory.openIdentity(null))
        assertFalse(LocalTlsInfo.unavailable.value)
    }
}
