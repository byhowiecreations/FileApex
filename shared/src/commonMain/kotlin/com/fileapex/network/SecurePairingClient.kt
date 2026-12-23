package com.fileapex.network

import com.fileapex.domain.pairing.PairingSas
import com.fileapex.domain.pairing.SasDecideRequest
import com.fileapex.domain.pairing.SasOfferRequest
import com.fileapex.domain.pairing.SasOfferResponse
import com.fileapex.domain.pairing.SasRevealRequest
import com.fileapex.domain.pairing.SecurePairRequest
import com.fileapex.domain.pairing.SecurePairResponse
import com.fileapex.domain.pairing.SecurePairingProof
import com.fileapex.security.useAndWipe
import com.fileapex.network.routes.SECURE_PAIRING_DECIDE_PATH
import com.fileapex.network.routes.SECURE_PAIRING_OFFER_PATH
import com.fileapex.network.routes.SECURE_PAIRING_QR_PATH
import com.fileapex.network.routes.SECURE_PAIRING_REVEAL_PATH
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.io.IOException
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import com.fileapex.util.cancellableCatching

class PairingReply(val status: Int, val body: String)

/** One TLS connection to the host: it shows this device's key and takes the host's key as it is, or holds it to the expected pin. */
internal interface PairingConnection {
    /** The key the host's certificate showed. */
    val hostPin: String

    /** One request and its reply; the connection is closed afterwards. */
    suspend fun post(path: String, body: String): PairingReply
}

/** The platform side of pairing: opens [PairingConnection]s with the local TLS key. Throws [PairingCertificateException] for a host key that is refused and an IOException when the host cannot be reached. */
internal interface PairingConnector {
    val localPin: String

    /** [expectedHostPin] empty means the first key seen is taken, and held by the later connections of the same pairing. */
    suspend fun connect(request: SecurePairingExchange, expectedHostPin: String): PairingConnection
}

class PairingCertificateException(val reason: String, cause: Throwable? = null) : Exception(reason, cause)

/**
 * Joiner side of pairing. Every request is a TLS connection that shows this device's key to the host and the host's
 * key to us. Either the QR secret or the number both users compare ties those two keys to this pairing, so a swapped
 * key on either leg is caught. Nothing here reads a hardware value.
 */
internal object SecurePairingClient {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun <T> encode(serializer: KSerializer<T>, value: T): String = json.encodeToString(serializer, value)

    private fun rejected(reply: PairingReply) = SecurePairingOutcome.Rejected(
        if (com.fileapex.domain.pairing.PairingRefusal.hostIsOlder(reply.status, reply.body)) "pairing_update_host"
        else reply.body.trim().ifEmpty { "http_${reply.status}" }
    )

    /** Runs [block], turning connection and certificate failures into outcomes. */
    private inline fun guarded(block: () -> SecurePairingOutcome): SecurePairingOutcome = try {
        block()
    } catch (e: PairingCertificateException) {
        SecurePairingOutcome.NotVerified(e.reason)
    } catch (e: IOException) {
        SecurePairingOutcome.Unreachable("${e::class.simpleName}: ${e.message}")
    }

    suspend fun runQr(
        request: SecurePairingExchange,
        connector: PairingConnector
    ): SecurePairingOutcome = withContext(Dispatchers.IO) {
        val password = SecurePairingProof.passwordFromSecret(request.qrSecret)
            ?: return@withContext SecurePairingOutcome.NotVerified("pairing secret is malformed")
        password.useAndWipe {
            guarded {
                val localPin = connector.localPin
                val connection = connector.connect(request, request.qrHostPin)
                val hostPin = connection.hostPin
                val nonceA = SecurePairingProof.newNonceHex()
                val scanner = request.scanner.copy(tlsPin = localPin)
                val macA = SecurePairingProof.macA(password, nonceA, hostPin, localPin, request.hostDeviceId, scanner.deviceId)
                val reply = connection.post(
                    SECURE_PAIRING_QR_PATH,
                    encode(SecurePairRequest.serializer(), SecurePairRequest(nonceA, macA, scanner, request.devicePin))
                )
                if (reply.status != 201) return@guarded rejected(reply)
                val answer = cancellableCatching("SecurePairingClient.jvm: json.decodeFromString") { json.decodeFromString(SecurePairResponse.serializer(), reply.body) }.getOrNull()
                    ?: return@guarded SecurePairingOutcome.NotVerified("host reply was not understood")
                val expected = SecurePairingProof.macB(password, nonceA, answer.nonceB, hostPin, localPin, request.hostDeviceId, scanner.deviceId)
                if (!SecurePairingProof.equal(expected, answer.macB)) {
                    return@guarded SecurePairingOutcome.NotVerified("host did not prove the pairing secret")
                }
                SecurePairingOutcome.Paired(hostPin)
            }
        }
    }

    suspend fun runSas(
        request: SecurePairingExchange,
        onCode: suspend (String) -> Boolean,
        connector: PairingConnector
    ): SecurePairingOutcome = withContext(Dispatchers.IO) {
        try {
            val localPin = connector.localPin
            val scanner = request.scanner.copy(tlsPin = localPin)
            val nonceB = PairingSas.newNonce()
            val commit = PairingSas.commit(nonceB, localPin, scanner.deviceId)

            val first = connector.connect(request, "")
            val hostPin = first.hostPin
            val offer = first.post(SECURE_PAIRING_OFFER_PATH, encode(SasOfferRequest.serializer(), SasOfferRequest(commit, scanner, request.devicePin)))
            if (offer.status != 200) return@withContext rejected(offer)
            val answer = cancellableCatching("SecurePairingClient.jvm: json.decodeFromString") { json.decodeFromString(SasOfferResponse.serializer(), offer.body) }.getOrNull()
                ?: return@withContext SecurePairingOutcome.NotVerified("host reply was not understood")

            // The host key must be the same on every connection of this pairing.
            val reveal = connector.connect(request, hostPin).post(SECURE_PAIRING_REVEAL_PATH, encode(SasRevealRequest.serializer(), SasRevealRequest(answer.sessionId, nonceB)))
            if (reveal.status != 200) return@withContext rejected(reveal)

            val code = PairingSas.code(hostPin, localPin, request.hostDeviceId, scanner.deviceId, answer.nonceA, nonceB)
            val approved = onCode(code)

            val decide = connector.connect(request, hostPin).post(SECURE_PAIRING_DECIDE_PATH, encode(SasDecideRequest.serializer(), SasDecideRequest(answer.sessionId, approved)))
            when {
                !approved -> SecurePairingOutcome.Declined
                decide.status == 201 -> SecurePairingOutcome.Paired(hostPin)
                else -> rejected(decide)
            }
        } catch (e: PairingCertificateException) {
            SecurePairingOutcome.NotVerified(e.reason)
        } catch (e: IOException) {
            SecurePairingOutcome.Unreachable("${e::class.simpleName}: ${e.message}")
        }
    }
}
