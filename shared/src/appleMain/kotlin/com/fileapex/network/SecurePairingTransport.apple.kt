@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FATlsConnection
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.TlsPinFormat
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.IOException

private const val CONNECT_TIMEOUT_MS = 5_000
private const val MIN_READ_MS = 1_000L
private const val MAX_READ_MS = 180_000L
private const val MAX_RESPONSE_BYTES = 512 * 1024L

private class ApplePairingConnection(
    private val stream: PeerStream,
    private val request: SecurePairingExchange,
    override val hostPin: String
) : PairingConnection {
    override suspend fun post(path: String, body: String): PairingReply = withContext(Dispatchers.IO) {
        stream.use {
            val bytes = body.encodeToByteArray()
            it.write(
                ("POST $path HTTP/1.1\r\nHost: ${request.host}:${request.tlsPort}\r\n" +
                    "Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").encodeToByteArray()
            )
            it.write(bytes)
            val reader = HttpResponseReader(it)
            val head = reader.readHead()
            val text = StringBuilder()
            val collected = ArrayList<Byte>()
            reader.readBody(head, MAX_RESPONSE_BYTES) { data, offset, length -> for (i in offset until offset + length) collected.add(data[i]) }
            text.append(collected.toByteArray().decodeToString())
            PairingReply(head.status, text.toString())
        }
    }
}

/**
 * TLS connections to the host that show this device's key and take the host's key as it is, or hold it to one expected
 * pin. Pairing ties that key to a secret or a code; the connection itself proves nothing.
 */
internal class ApplePairingConnector(private val tls: AppleTlsIdentityStore = AppleTlsIdentityStore) : PairingConnector {
    override val localPin: String get() = tls.pin()

    override suspend fun connect(request: SecurePairingExchange, expectedHostPin: String): PairingConnection = withContext(Dispatchers.IO) {
        var observed = ""
        var changed = false
        val connection = FATlsConnection(request.host, request.tlsPort, tls.getOrCreate()) { spki ->
            val pin = TlsPinFormat.ofSpki(spki?.toByteArray() ?: return@FATlsConnection false)
            if (expectedHostPin.isNotEmpty() && !TlsPinFormat.matches(expectedHostPin, pin)) {
                changed = true
                return@FATlsConnection false
            }
            observed = pin
            true
        }
        if (!connection.connectWithTimeoutMs(CONNECT_TIMEOUT_MS)) {
            connection.close()
            if (changed) throw PairingCertificateException("host key changed during pairing")
            throw IOException("TLS connect failed: ${connection.failure}")
        }
        if (observed.isEmpty()) {
            connection.close()
            throw PairingCertificateException("no host key seen")
        }
        ApplePairingConnection(openTlsStream(connection, request.timeoutMs.coerceIn(MIN_READ_MS, MAX_READ_MS).toInt()), request, observed)
    }
}

actual suspend fun securePairingQrExchange(request: SecurePairingExchange): SecurePairingOutcome =
    SecurePairingClient.runQr(request, ApplePairingConnector())

actual suspend fun securePairingSasExchange(
    request: SecurePairingExchange,
    onCode: suspend (String) -> Boolean
): SecurePairingOutcome = SecurePairingClient.runSas(request, onCode, ApplePairingConnector())
