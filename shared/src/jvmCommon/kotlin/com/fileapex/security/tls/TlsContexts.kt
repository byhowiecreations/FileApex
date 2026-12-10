package com.fileapex.security.tls

import java.security.Provider
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/** Owns which TLS stack builds the LAN mTLS contexts. Android installs its bundled Conscrypt here at launch; the desktop uses the JDK's. */
object TlsContexts {
    @Volatile
    var provider: Provider? = null

    fun newContext(): SSLContext = provider?.let { SSLContext.getInstance("TLS", it) } ?: SSLContext.getInstance("TLS")

    private val weakerTls13Suites = setOf("TLS_AES_128_GCM_SHA256", "TLS_CHACHA20_POLY1305_SHA256")

    /** Post-quantum hybrids only, strongest first. There is no classical group: a peer without a hybrid group cannot connect. */
    private val keyExchangeGroups = arrayOf("SecP384r1MLKEM1024", "X25519MLKEM768")

    /** The one place that sets TLS 1.3 to AES-256-GCM only and the key exchange to post-quantum groups only; a stack with no post-quantum group keeps its own list. */
    fun strengthened(parameters: SSLParameters, enabledSuites: Array<String>): SSLParameters {
        parameters.cipherSuites = enabledSuites.filter { it !in weakerTls13Suites }.toTypedArray()
        setNamedGroups(parameters, keyExchangeGroups)
        return parameters
    }

    fun strengthen(socket: SSLSocket) {
        socket.sslParameters = strengthened(socket.sslParameters, socket.enabledCipherSuites)
    }

    fun strengthen(socket: SSLServerSocket) {
        socket.sslParameters = strengthened(socket.sslParameters, socket.enabledCipherSuites)
    }
}

/** The JDK takes the group list through [SSLParameters]; Android's SSLParameters has no such setter and its bundled Conscrypt picks its own groups. */
internal expect fun setNamedGroups(parameters: SSLParameters, groups: Array<String>)
