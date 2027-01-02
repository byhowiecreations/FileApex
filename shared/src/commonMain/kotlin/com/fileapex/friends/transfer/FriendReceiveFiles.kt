package com.fileapex.friends.transfer

import com.fileapex.io.*
import com.fileapex.concurrent.concurrentSet
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.platform.UniqueFileNames
import kotlinx.io.IOException
import com.fileapex.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal object FriendReceiveFiles {
    private val inFlight = concurrentSet<String>()
    private val publication = Lock()
    private val partialName = Regex("\\.fileapex-[0-9a-f]{32}\\.part")
    private class Reservation(val volume: Any, var remaining: Long)
    private val capacity = HashMap<String, Reservation>()
    private val capacityLock = Lock()

    fun isPartial(name: String): Boolean = partialName.matches(name)

    fun deletePartialsOlderThan(dir: File, cutoffMs: Long) {
        dir.listFiles { f -> isPartial(f.name) && f.lastModified() < cutoffMs }?.forEach { it.delete() }
    }

    fun claim(part: File): Boolean = inFlight.add(part.canonicalPath)
    fun release(part: File) {
        val key = part.canonicalPath
        capacityLock.withLock { capacity.remove(key) }
        inFlight.remove(key)
    }

    /** Android refuses the volume lookup with a SecurityException, so every file counts as one volume there: safe, it only reserves more. */
    fun reserve(part: File, needed: Long, freeBytes: () -> Long, store: (File) -> Any = ::volumeOf): Boolean {
        val directory = part.absoluteFile.parentFile ?: throw IOException("Friend partial file has no directory")
        val volume: Any = try { store(directory) } catch (_: SecurityException) { "unknown volume" } catch (_: UnsupportedOperationException) { "unknown volume" } catch (_: IOException) { "unknown volume" }
        return capacityLock.withLock {
            var available = (freeBytes().coerceAtLeast(0L) - SPARE).coerceAtLeast(0L)
            capacity.values.filter { it.volume == volume }.forEach {
                if (it.remaining >= available) return@withLock false
                available -= it.remaining
            }
            if (needed >= available) false else {
                capacity[part.canonicalPath] = Reservation(volume, needed)
                true
            }
        }
    }

    fun written(part: File, remaining: Long) {
        capacityLock.withLock { capacity[part.canonicalPath]?.remaining = remaining.coerceAtLeast(0L) }
    }

    fun publish(part: File, name: String): File = publication.withLock {
        val directory = part.absoluteFile.parentFile ?: throw IOException("Friend partial file has no directory")
        val target = File(UniqueFileNames.resolveInDirectory(directory.absolutePath, FriendsWire.safeName(name)))
        com.fileapex.platform.markReceivedFromInternet(part)
        moveFile(part, target, replaceExisting = false, atomic = true)
        target
    }

    private const val SPARE = 50L * 1024 * 1024
}

internal suspend fun friendFileSha256(file: File): String = withContext(Dispatchers.IO) {
    val context = currentCoroutineContext()
    val digest = Sha256Digest()
    file.openSource().use { input ->
        val buffer = ByteArray(FriendsWire.CHUNK)
        while (true) {
            context.ensureActive()
            val read = input.readAtMostTo(buffer, 0, buffer.size)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    digest.digest().toHexString()
}
