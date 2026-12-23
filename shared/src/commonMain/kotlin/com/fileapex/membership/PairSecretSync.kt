package com.fileapex.membership

import com.fileapex.data.bulletin.BulletinPeerBackoff
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.isDockerNode
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope

/** What the running app holds to agree on pair secrets. */
class PairSecrets(val agreement: PairSecretAgreement, val sync: PairSecretSync)

/**
 * Agrees on a pair secret with every online member that has none for the present keys. Nothing is sent once a pair is
 * [settled]. [agree] is null when the member is only reachable over a path that may not carry a secret.
 */
class PairSecretSync(
    private val online: () -> Set<String>,
    private val devices: suspend () -> List<PairedDeviceEntity>,
    private val chain: suspend () -> ChainState,
    private val settled: suspend (String) -> Boolean,
    private val agree: suspend (PairedDeviceEntity) -> Boolean?,
    private val onAgreed: suspend () -> Unit = {},
    private val purgeExpired: suspend () -> Unit = {},
    private val now: () -> Long = TimeUtils::now
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val backoff = BulletinPeerBackoff(initialDelayMs = RETRY_MS, maxDelayMs = MAX_RETRY_MS)

    fun poke() {
        wake.trySend(Unit)
    }

    fun cameOnline(deviceId: String) {
        backoff.reset(deviceId)
        poke()
    }

    suspend fun run() {
        for (signal in wake) {
            cancellableCatching { syncOnce() }.onFailure { println("PairSecretSync: round failed - ${it::class.simpleName}") }
        }
    }

    internal suspend fun syncOnce() {
        purgeExpired()
        val state = chain()
        val reachable = online()
        val due = devices().filter { device ->
            val id = device.deviceId
            id in reachable && !device.isDockerNode() && device.publicKey.isNotBlank() &&
                state.member(id)?.active == true && backoff.canAttempt(id, now()) && !settled(id)
        }
        val agreed = coroutineScope { due.map { async { settle(it) } }.awaitAll() }
        if (agreed.any { it }) onAgreed()
    }

    private suspend fun settle(device: PairedDeviceEntity): Boolean {
        val result = cancellableCatching { agree(device) }
            .onFailure { println("PairSecretSync: exchange with ${device.deviceId} failed - ${it::class.simpleName}") }
            .getOrDefault(false)
        when (result) {
            true -> {
                backoff.onSuccess(device.deviceId)
                println("PairSecretSync: agreed on a pair secret with ${device.deviceId}")
            }
            false -> backoff.onFailure(device.deviceId, now())
            null -> Unit
        }
        return result == true
    }

    private companion object {
        const val RETRY_MS = 60_000L
        const val MAX_RETRY_MS = 30L * 60_000L
    }
}
