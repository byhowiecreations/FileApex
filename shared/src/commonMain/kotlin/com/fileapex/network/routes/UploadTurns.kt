package com.fileapex.network.routes

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Requests for one transfer run one after the other; different transfers never wait for each other. */
internal class UploadTurns {
    internal class Entry {
        val mutex = Mutex()
        var users = 0
        var newest = 0L
        var receiving: Job? = null
    }

    private val lock = Lock()
    private val entries = HashMap<String, Entry>()

    /**
     * With [takeOver] an earlier request that is still reading its body stops: a sender asks again only after giving up
     * on it, and a connection that died silently would otherwise hold the transfer until its idle timeout. A request
     * that is already checking or storing the file is always waited for.
     */
    suspend fun <T> take(key: String, takeOver: Boolean, block: suspend (Turn) -> T): T {
        var earlier: Job? = null
        val (entry, number) = lock.withLock {
            val entry = entries.getOrPut(key) { Entry() }
            entry.users++
            if (takeOver) {
                entry.newest++
                earlier = entry.receiving
            }
            entry to entry.newest
        }
        try {
            earlier?.cancel()
            return entry.mutex.withLock { block(Turn(entry, number)) }
        } finally {
            lock.withLock { if (--entry.users == 0) entries.remove(key) }
        }
    }

    fun isTaken(key: String): Boolean = lock.withLock { key in entries }

    inner class Turn internal constructor(private val entry: Entry, private val number: Long) {
        /** Null when a newer request for the same transfer took over. */
        suspend fun <T : Any> receive(block: suspend () -> T): T? {
            val body = Job(currentCoroutineContext()[Job])
            val current = lock.withLock { (entry.newest == number).also { if (it) entry.receiving = body } }
            try {
                return if (current) withContext(body) { block() } else null
            } catch (cancelled: CancellationException) {
                if (body.isCancelled && currentCoroutineContext().isActive) return null
                throw cancelled
            } finally {
                lock.withLock { if (entry.receiving === body) entry.receiving = null }
                body.complete()
            }
        }
    }
}
