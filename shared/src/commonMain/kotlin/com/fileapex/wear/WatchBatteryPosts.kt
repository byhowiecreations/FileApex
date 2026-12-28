package com.fileapex.wear

import com.fileapex.data.bulletin.BulletinBoardRepository
import com.fileapex.data.note.NoteNotifyPolicy
import com.fileapex.wear.link.WatchBattery
import com.fileapex.wear.link.WearLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Turns the battery state of a watch into at most one Bulletin Board post.
 *
 * The phone takes back its own battery posts by device and post type, and older versions also by text. A watch post is
 * plain text that starts with the watch's name, so none of that matches it, and it is found again by its id alone.
 */
class WatchBatteryPosts(
    private val repository: BulletinBoardRepository,
    private val post: suspend (id: String, text: String, watch: String) -> Unit,
    private val takeBack: suspend (id: String) -> Unit
) {
    private val mutex = Mutex()

    suspend fun apply(watchId: String, battery: WatchBattery) = mutex.withLock {
        val mine = "$ID_PREFIX${watchId.filter { it.isLetterOrDigit() }}-"
        val wanted = if (battery.low) mine + battery.cycle else null
        repository.messages.first().filter { it.id.startsWith(mine) && it.id != wanted }.forEach { takeBack(it.id) }
        if (wanted != null && repository.getMessage(wanted) == null && !repository.isTombstoned(wanted)) {
            val name = WatchNames.clean(battery.name)
            post(wanted, text(name, battery.level), name)
        }
    }

    private fun text(name: String, level: Int): String {
        val text = "$name: the battery level is ${level.coerceIn(0, 100)}%."
        return if (NoteNotifyPolicy.isCriticalBulletin(text)) "${WatchNames.FALLBACK} $text" else text
    }

    private companion object {
        const val ID_PREFIX = "${WearLink.POST_ID_PREFIX}battery-"
    }
}
