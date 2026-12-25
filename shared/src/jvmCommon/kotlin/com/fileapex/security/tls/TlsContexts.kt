package com.fileapex.security.tls

import java.net.Socket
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

    /** Which key exchanges a connection may use. Everything but an iPhone below iOS 26 gets [PostQuantum], see [ClassicalKeyExchange]. */
    enum class KeyExchange(internal vararg val groups: String) {
        /** Hybrids only, strongest first: a peer without a hybrid group cannot connect. */
        PostQuantum("SecP384r1MLKEM1024", "X25519MLKEM768"),

        /** Calling a device that said it has no hybrid: it still gets one if it has it after all. */
        PostQuantumFirst("SecP384r1MLKEM1024", "X25519MLKEM768", "x25519"),

        /** Answering a device that offered no hybrid. Never listed beside the hybrids here: the JDK's server could then pick X25519 for a device that offered both. */
        Classical("x25519")
    }

    /** The one place that sets TLS 1.3 to AES-256-GCM only and the key exchange groups; a stack with no post-quantum group keeps its own list. */
    fun strengthened(parameters: SSLParameters, enabledSuites: Array<String>, keyExchange: KeyExchange = KeyExchange.PostQuantum): SSLParameters {
        parameters.cipherSuites = enabledSuites.filter { it !in weakerTls13Suites }.toTypedArray()
        setNamedGroups(parameters, arrayOf(*keyExchange.groups))
        return parameters
    }

    fun strengthen(socket: SSLSocket, keyExchange: KeyExchange = KeyExchange.PostQuantum) {
        socket.sslParameters = strengthened(socket.sslParameters, socket.enabledCipherSuites, keyExchange)
    }

    fun strengthen(socket: SSLServerSocket) {
        socket.sslParameters = strengthened(socket.sslParameters, socket.enabledCipherSuites)
    }
}

/** The JDK takes the group list through [SSLParameters]; Android's SSLParameters has no such setter and its bundled Conscrypt picks its own groups. */
internal expect fun setNamedGroups(parameters: SSLParameters, groups: Array<String>)

/**
 * Puts server TLS on an accepted socket whose client hello was already read, so the groups can be chosen per client.
 * Null where [setNamedGroups] has no effect and choosing would do nothing.
 */
internal expect val tlsAfterHello: ((SSLContext, Socket, ByteArray) -> SSLSocket)?
