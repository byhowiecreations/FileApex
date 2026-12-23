package com.fileapex.cloud.seal

import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.membership.ChainState
import com.fileapex.membership.PairSecretBook
import com.fileapex.security.PairLock
import com.fileapex.util.cancellableCatching

/**
 * Who may be given the cloud record key. Only a member that is active in this device's chain, and only once this
 * device's chain has reached the removal the key was made for, so a device that has not applied a removal yet cannot
 * pass the new key to the device it removes. Without a chain (a pairing before the chain exists) the key goes as before.
 */
object ClusterKeyHandover {
    fun mayHand(state: ChainState, recipientId: String, key: ClusterRecordKey): Boolean {
        if (state.seq == 0L) return true
        return state.member(recipientId)?.active == true && state.seq >= key.chainSeq
    }

    /** The key for [recipientId] as the announcement carries it, or blank when it may not be handed over. */
    suspend fun forRecipient(recipientId: String): String {
        val key = ClusterRecordKeys.current() ?: return ""
        val state = FileApexServices.membershipHub?.chainLog?.view()?.state ?: ChainState.EMPTY
        return if (mayHand(state, recipientId, key)) sealed(FileApexServices.pairSecrets, key, loadLocalIdentity().deviceId, recipientId) else ""
    }

    /** Under the pair secret for a member that has one; as plain JSON for any other member, and blank for it when the key is post-quantum. */
    internal suspend fun sealed(secrets: PairSecretBook?, key: ClusterRecordKey, selfId: String, recipientId: String): String =
        secrets?.seal(key.toJson().encodeToByteArray(), selfId, recipientId, CONTEXT) ?: if (key.postQuantum) "" else key.toJson()

    /** What a member sent, or null for nothing, a damaged value or a key that came with less protection than it or the pair calls for. */
    internal suspend fun fromSender(secrets: PairSecretBook?, text: String, senderId: String, selfId: String): ClusterRecordKey? {
        if (text.isBlank()) return null
        if (PairLock.secretIdOf(text) != null) {
            val opened = cancellableCatching("ClusterKeyHandover: opening the record key of a member") { checkNotNull(secrets).open(text, senderId, selfId, CONTEXT) }.getOrNull()
            return opened?.let { ClusterRecordKey.fromJson(it.decodeToString()) }
        }
        if (secrets?.agreed(senderId) == true) return null
        return ClusterRecordKey.fromJson(text)?.takeUnless { it.postQuantum }
    }

    private const val CONTEXT = "cluster-record-key"
}
