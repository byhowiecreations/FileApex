package com.fileapex.friends.transfer

import com.fileapex.io.*
import com.fileapex.platform.ExternalFolders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Decides what a friend send accepts and why anything is dropped, so no send disappears without a reason in the log. */
object FriendSendIntake {
    enum class Drop { NO_FRIEND, NOTHING_CHOSEN, NOT_A_FILE, PHOTO_UNAVAILABLE, UNAVAILABLE, PHOTO_NOT_CLEANED }

    class Plan(val files: List<File>, val drops: List<Drop>) {
        /** Reasons and counts only: a path or a file name is the user's data and stays out of the log. */
        fun logLine(): String = "a send to a friend kept ${files.size} file(s), dropped ${drops.groupingBy { it }.eachCount()}"
    }

    fun plan(friendKnown: Boolean, paths: List<String>, available: Boolean = true): Plan = planFiles(friendKnown, paths.map { File(it) }, available)

    /** [exportedLater] are library items that get their file when their turn comes. Blocking: checks every file, so callers run it on an I/O dispatcher. */
    fun planFiles(friendKnown: Boolean, files: List<File>, available: Boolean = true, photosNotCleaned: Int = 0, exportedLater: Set<File> = emptySet(), isLibraryItem: (String) -> Boolean = ExternalFolders::isInPhotos): Plan = when {
        !available -> Plan(emptyList(), listOf(Drop.UNAVAILABLE))
        !friendKnown -> Plan(emptyList(), listOf(Drop.NO_FRIEND))
        files.isEmpty() && photosNotCleaned == 0 -> Plan(emptyList(), listOf(Drop.NOTHING_CHOSEN))
        else -> files.partition { it in exportedLater || it.isFile && it.canRead() }.let { (kept, rest) -> Plan(kept, rest.map { if (isLibraryItem(it.path)) Drop.PHOTO_UNAVAILABLE else Drop.NOT_A_FILE } + List(photosNotCleaned) { Drop.PHOTO_NOT_CLEANED }) }
    }

    private val droppedInternal = MutableSharedFlow<Drop>(extraBufferCapacity = 4)

    /** Why a send the user asked for was not queued; the screens say so instead of going quiet. */
    val dropped: SharedFlow<Drop> = droppedInternal.asSharedFlow()

    /** The files to send, after logging by reason and reporting on [dropped] whatever was left out. */
    suspend fun accept(friendKnown: Boolean, paths: List<String>, available: Boolean = true): List<File> =
        acceptFiles(friendKnown, paths.map { File(it) }, available)

    suspend fun acceptFiles(friendKnown: Boolean, files: List<File>, available: Boolean = true, photosNotCleaned: Int = 0, exportedLater: Set<File> = emptySet()): List<File> {
        val plan = withContext(Dispatchers.IO) { planFiles(friendKnown, files, available, photosNotCleaned, exportedLater) }
        println("FriendsHub: ${plan.logLine()}")
        plan.drops.distinct().forEach { droppedInternal.emit(it) }
        return plan.files
    }
}
