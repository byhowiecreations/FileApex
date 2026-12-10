package com.fileapex.security.tls

import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Runs on the build JDK 21: its SunJSSE has no post-quantum group, so the group list must stay at the stack's own default. */
class TlsContextsStrengthTest {
    private val suites = arrayOf("TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384", "TLS_CHACHA20_POLY1305_SHA256", "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384")

    @Test
    fun tls13RunsAes256GcmOnlyAndTheLegacySuitesStay() {
        val strengthened = TlsContexts.strengthened(SSLParameters(), suites)
        assertEquals(
            listOf("TLS_AES_256_GCM_SHA384", "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384"),
            strengthened.cipherSuites.toList()
        )
    }

    @Test
    fun aStackWithoutAPostQuantumGroupKeepsItsOwnGroupList() {
        val supported = SSLContext.getDefault().supportedSSLParameters.namedGroups.orEmpty()
        if (supported.any { it.contains("MLKEM") }) return
        assertNull(TlsContexts.strengthened(SSLParameters(), suites).namedGroups)
    }
}
