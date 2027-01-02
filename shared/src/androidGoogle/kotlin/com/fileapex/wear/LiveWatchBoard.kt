package com.fileapex.wear

import android.content.Context
import com.fileapex.data.bulletin.BulletinChecklists
import com.fileapex.data.bulletin.BulletinFileSets
import com.fileapex.data.bulletin.BulletinSenderPolicy
import com.fileapex.data.bulletin.BulletinUnread
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.note.NoteRecord
import com.fileapex.data.db.isDockerNode
import com.fileapex.di.FileApexServices
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.wear.link.WatchDevice
import com.fileapex.widget.LiveWidgetActionDeps
import kotlinx.coroutines.flow.first

/** The Bulletin Board of this phone as the watch sees it. Reads the database, because the process may have just started. */
internal class LiveWatchBoard(private val context: Context) : WatchRequests.Board {
    private val repository get() = FileApexServices.bulletinBoardRepository

    override suspend fun notes(): List<NoteRecord> = BulletinFileSets.rows(repository.observeAsNotes().first()).map { note ->
        note.copy(sourceDeviceName = BulletinSenderPolicy.senderOf(note))
    }

    override suspend fun unreadIds(): Set<String> = BulletinUnread.unreadRowIds(
        repository.messages.first(), loadLocalIdentity().deviceId, FileApexServices.settings.bulletin.seenAtEpochMs.value
    )

    override suspend fun markSeen() {
        FileApexServices.bulletinUnread.value?.markSeen(BulletinUnread.latestStamp(repository.messages.first()))
    }

    override suspend fun ringable(): List<WatchDevice> {
        val online = FileApexServices.presenceMonitor.onlineDeviceIds.value
        return FileApexServices.deviceRepository.listDevices()
            .filter { !it.isDockerNode() && PeerPlatform.isAndroid(it.os, it.platform) }
            .map { WatchDevice(it.deviceId, it.deviceName.ifBlank { it.deviceId }, it.deviceId in online) }
    }

    override suspend fun post(id: String, text: String, watch: String?) {
        if (repository.getMessage(id) != null || repository.isTombstoned(id)) return
        FileApexServices.noteRepository.sendNote(content = text, assignedNoteId = id, senderName = watch)
    }

    override suspend fun check(itemId: String, done: Boolean) = BulletinChecklists.setDone(itemId, done)

    override suspend fun ring(deviceId: String): Boolean = LiveWidgetActionDeps(context).ringDevice(deviceId)

    companion object {
        /** One for the process, so that two states of one watch are handled in turn. */
        val battery by lazy {
            WatchBatteryPosts(
                repository = FileApexServices.bulletinBoardRepository,
                post = { id, text, watch -> FileApexServices.noteRepository.sendNote(content = text, assignedNoteId = id, senderName = watch) },
                takeBack = { FileApexServices.noteRepository.deleteNoteFromAllDevices(it) }
            )
        }
    }
}
