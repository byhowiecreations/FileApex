package com.fileapex.network

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.platform.TrashUndo
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.util.TimeUtils

/** What other devices deleted here and may take back: each device only its own, once, and for [KEPT_MS]. */
internal class RemoteTrashUndos(private val now: () -> Long = TimeUtils::now) {
    private class Kept(val peerId: String, val undo: TrashUndo, val until: Long)

    private val lock = Lock()
    private val kept = LinkedHashMap<String, Kept>()

    fun keep(peerId: String, undo: TrashUndo): String = lock.withLock {
        val token = secureRandomBytes(16).toHexString()
        kept.entries.removeAll { it.value.until < now() }
        while (kept.size >= MOST) kept.remove(kept.keys.first())
        kept[token] = Kept(peerId, undo, now() + KEPT_MS)
        token
    }

    fun take(peerId: String, token: String): TrashUndo? = lock.withLock {
        val found = kept[token]?.takeIf { it.peerId == peerId && it.until >= now() } ?: return@withLock null
        kept.remove(token)
        found.undo
    }

    companion object {
        const val KEPT_MS = 600_000L
        const val MOST = 2_000
    }
}
