package com.fileapex.network

import com.fileapex.security.tls.PeerTlsConnector
import com.fileapex.util.NetworkUtils
import java.security.cert.CertificateException
import javax.net.ssl.SSLSocket

/** JVM and Android side of pairing: the TLS connections come from [TlsExchange] with the local key of [PeerTlsConnector]. */
internal object JvmSecurePairing {
    private class Connection(private val ssl: SSLSocket, private val request: SecurePairingExchange, override val hostPin: String) : PairingConnection {
        override suspend fun post(path: String, body: String): PairingReply = ssl.use {
            val bytes = body.encodeToByteArray()
            val head = "POST $path HTTP/1.1\r\nHost: ${request.host}:${request.tlsPort}\r\n" +
                "Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            ssl.outputStream.apply { write(head.encodeToByteArray()); write(bytes); flush() }
            val reply = TlsExchange.readResponse(ssl)
            PairingReply(reply.status, reply.body)
        }
    }

    private class Connector(private val bindIps: List<String>) : PairingConnector {
        override val localPin: String get() = PeerTlsConnector.clientIdentity().second

        override suspend fun connect(request: SecurePairingExchange, expectedHostPin: String): PairingConnection = try {
            val (ssl, pin) = TlsExchange.connect(request.host, request.tlsPort, request.timeoutMs, expectedHostPin, bindIps, request.classicalHost)
            Connection(ssl, request, pin)
        } catch (e: CertificateException) {
            throw PairingCertificateException(e.message ?: "certificate refused", e)
        }
    }

    suspend fun runQr(
        request: SecurePairingExchange,
        bindIps: List<String> = NetworkUtils.orderBindCandidatesForPeer(request.host)
    ): SecurePairingOutcome = SecurePairingClient.runQr(request, Connector(bindIps))

    suspend fun runSas(
        request: SecurePairingExchange,
        onCode: suspend (String) -> Boolean,
        bindIps: List<String> = NetworkUtils.orderBindCandidatesForPeer(request.host)
    ): SecurePairingOutcome = SecurePairingClient.runSas(request, onCode, Connector(bindIps))
}
