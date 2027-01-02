package com.fileapex.friends.transfer

import com.fileapex.security.crypto.secureRandomBytes
import kotlinx.io.Sink
import kotlinx.io.Source
import com.fileapex.io.*
import com.fileapex.friends.FriendsHub
import com.fileapex.platform.LibraryOriginals
import com.fileapex.platform.withLocalFile
import kotlinx.io.IOException

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class FriendSharedQueueException(val acceptedFriends: Set<String>, cause: IOException) : IOException("Could not queue all selected friends", cause)

internal suspend fun enqueueSharedFriendFiles(friendKeys: Collection<String>, files: List<File>): Set<String> =
    withContext(Dispatchers.IO) {
        val accepted = linkedSetOf<String>()
        try { friendKeys.distinct().forEach { key ->
            val copies = mutableListOf<File>()
            var queued = false
            try {
                files.forEach { source ->
                    val dir = File(File(tempDirectory(), "fileapex-friends-outbox"), secureRandomBytes(8).toHexString())
                    if (!dir.mkdirs()) throw IOException("Could not create friend share staging")
                    val target = File(dir, source.name)
                    copies += target
                    withLocalFile(source.path) {
                        source.openSource().use { input -> target.openSink().use { output -> copyFriendSharedSource(input, output) } }
                    }
                }
                queued = FriendsHub.enqueueSend(key, copies, owned = true)
                if (queued) accepted += key
            } finally {
                if (!queued) copies.forEach { deleteOwnedFriendFile(it) }
            }
        } } catch (e: IOException) { throw FriendSharedQueueException(accepted.toSet(), e) }
        accepted
    }

internal suspend fun copyFriendSharedSource(input: Source, output: Sink) {
    val context = currentCoroutineContext()
    val buffer = ByteArray(32 * 1024)
    while (true) {
        context.ensureActive()
        val count = input.readAtMostTo(buffer, 0, buffer.size)
        context.ensureActive()
        if (count < 0) return
        output.write(buffer, 0, count)
    }
}

/** Ends a file that belongs to one send: a private copy is deleted, a held library original is let go. */
internal fun deleteOwnedFriendFile(file: File, originals: LibraryOriginals = LibraryOriginals()) {
    if (originals.letGo(file)) return
    if (file.exists() && !file.delete()) throw IOException("Could not delete friend share staging")
    file.parentFile?.let { dir -> if (dir.list()?.isEmpty() == true && !dir.delete()) throw IOException("Could not remove friend share staging folder") }
}
