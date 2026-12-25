package com.fileapex.push

import com.fileapex.data.bulletin.BulletinPeerBackoff
import com.fileapex.data.settings.PushSettings
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.channels.Channel

/**
 * Gives this iPhone's push address to its paired devices. An empty [address] means the owner turned notifications off, so
 * it is taken back; null means Apple gave none yet, which is always so on other platforms. [send] is null when the device
 * has no pinned connection right now.
 */
class PushAddressSharing(
    private val settings: PushSettings,
    private val address: () -> PushAddress?,
    private val online: () -> Set<String>,
    private val members: suspend () -> Set<String>,
    private val send: suspend (deviceId: String, address: PushAddress) -> Boolean?,
    private val now: () -> Long = TimeUtils::now
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val backoff = BulletinPeerBackoff(initialDelayMs = 60_000L, maxDelayMs = 30L * 60_000L)
    private val told = mutableMapOf<String, PushAddress>()
    private var lastOnline = emptySet<String>()

    fun poke() {
        wake.trySend(Unit)
    }

    suspend fun run() {
        for (signal in wake) {
            cancellableCatching { syncOnce() }.onFailure { println("PushAddressSharing: round failed - ${it::class.simpleName}") }
        }
    }

    internal suspend fun syncOnce() {
        val reachable = online()
        (reachable - lastOnline).forEach(backoff::reset)
        lastOnline = reachable
        // A device that was away may have been reset, so it is told again.
        told.keys.retainAll(reachable)
        val holders = settings.holders()
        val current = address() ?: return
        val candidates = if (current.isEmpty) reachable intersect holders else reachable
        val due = candidates.filter { told[it] != current && backoff.canAttempt(it, now()) }
        if (due.isEmpty()) return
        val roster = members()
        for (id in due) {
            if (id !in roster) continue
            // Noted first: an answer that gets lost must not leave a holder nobody knows of.
            if (!current.isEmpty) settings.setHolders(settings.holders() + id)
            when (cancellableCatching { send(id, current) }.getOrDefault(false)) {
                true -> {
                    backoff.onSuccess(id)
                    told[id] = current
                    if (current.isEmpty) settings.setHolders(settings.holders() - id)
                }
                false -> backoff.onFailure(id, now())
                null -> Unit
            }
        }
    }
}
