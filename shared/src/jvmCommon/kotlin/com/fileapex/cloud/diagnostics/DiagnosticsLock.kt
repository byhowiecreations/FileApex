package com.fileapex.cloud.diagnostics

import com.fileapex.membership.PairSecretBook
import com.fileapex.security.PairLock

/** Seals and opens the messages of one Device Details session with [peerId]: with the pair secret once the pair has one, else in the older formats. */
internal class DiagnosticsLock(
    private val secrets: PairSecretBook?,
    private val privateKey: ByteArray,
    private val peerPublicKey: ByteArray,
    private val googleUid: String,
    private val selfId: String,
    private val peerId: String,
    private val sessionId: String
) {
    /** [bound] picks the older format for a pair without a secret: the one that names sender, recipient and session, or the first one. */
    suspend fun seal(plaintext: ByteArray, response: Boolean, bound: Boolean): String {
        val secret = secrets?.sending(peerId)
        return when {
            secret != null -> DiagnosticsCrypto.sealWithSecret(plaintext, privateKey, peerPublicKey, googleUid, secret.secretId, secret.root, selfId, peerId, sessionId, response)
            bound -> DiagnosticsCrypto.encryptBound(plaintext, privateKey, peerPublicKey, googleUid, DiagnosticsCrypto.boundData(selfId, peerId, sessionId, response))
            else -> DiagnosticsCrypto.encrypt(plaintext, privateKey, peerPublicKey, googleUid)
        }
    }

    suspend fun open(payload: String, response: Boolean): ByteArray {
        val secretId = PairLock.secretIdOf(payload)
        if (secretId != null) {
            val root = checkNotNull(secrets) { "the pair secrets are not open yet" }.reading(peerId, secretId).root
            return DiagnosticsCrypto.openWithSecret(payload, privateKey, peerPublicKey, googleUid, root, peerId, selfId, sessionId, response)
        }
        secrets?.requireClassicalAllowed(peerId, waiting = false)
        return DiagnosticsCrypto.decryptEither(payload, privateKey, peerPublicKey, googleUid, DiagnosticsCrypto.boundData(peerId, selfId, sessionId, response))
    }
}
