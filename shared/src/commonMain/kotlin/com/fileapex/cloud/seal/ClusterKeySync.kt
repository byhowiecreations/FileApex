package com.fileapex.cloud.seal

import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.data.bulletin.BulletinPeerBackoff
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.isDockerNode
import com.fileapex.membership.ChainState
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope

/**
 * Keeps the [ClusterRecordKey] the same on every active member. It remembers the key each member last agreed on and asks
 * only online members that have not agreed on the current one, so nothing is sent once the cluster holds one key.
 * [exchange] sends this device's key and takes the answer: the id of the member's key, empty when it named none, or
 * null when it did not answer.
 */
class ClusterKeySync(
    private val online: () -> Set<String>,
    private val devices: suspend () -> List<PairedDeviceEntity>,
    private val chain: suspend () -> ChainState,
    private val exchange: suspend (PairedDeviceEntity) -> String?,
    /** True when the member can be sent a post-quantum key. */
    private val hasSecret: suspend (String) -> Boolean = { false },
    private val now: () -> Long = TimeUtils::now
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val agreed = ConcurrentHashMap<String, String>()
    private val backoff = BulletinPeerBackoff(initialDelayMs = RETRY_MS, maxDelayMs = MAX_RETRY_MS)

    /** The key, the chain or the online devices may have changed. */
    fun poke() {
        wake.trySend(Unit)
    }

    fun cameOnline(deviceId: String) {
        backoff.reset(deviceId)
        poke()
    }

    suspend fun run() {
        for (signal in wake) {
            cancellableCatching { syncOnce() }.onFailure { println("ClusterKeySync: round failed - ${it::class.simpleName}") }
        }
    }

    internal suspend fun syncOnce() {
        val key = ClusterRecordKeys.current()
        val keyId = key?.id.orEmpty()
        val state = chain()
        val reachable = online()
        val due = devices().filter { device ->
            val id = device.deviceId
            id in reachable && !device.isDockerNode() && device.publicKey.isNotBlank() &&
                agreed[id] != keyId && state.member(id)?.active == true &&
                (key == null || ClusterKeyHandover.mayHand(state, id, key) && (!key.postQuantum || hasSecret(id))) &&
                backoff.canAttempt(id, now())
        }
        coroutineScope { due.map { async { settle(it, keyId) } }.awaitAll() }
    }

    private suspend fun settle(device: PairedDeviceEntity, sentKeyId: String) {
        val theirs = cancellableCatching { exchange(device) }
            .onFailure { println("ClusterKeySync: exchange with ${device.deviceId} failed - ${it::class.simpleName}") }
            .getOrNull()
        val held = ClusterRecordKeys.current()?.id.orEmpty()
        when {
            theirs == held -> {
                agreed[device.deviceId] = held
                backoff.onSuccess(device.deviceId)
            }
            // The key changed here while the member answered: that change starts the next round, nothing failed.
            theirs != null && held != sentKeyId -> Unit
            else -> backoff.onFailure(device.deviceId, now())
        }
    }

    private companion object {
        const val RETRY_MS = 60_000L
        const val MAX_RETRY_MS = 30L * 60_000L
    }
}
