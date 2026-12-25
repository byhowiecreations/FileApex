package com.fileapex.platform

import com.fileapex.data.device.DeviceDisplayNames
import com.fileapex.data.note.NoteNotifyPolicy
import com.fileapex.i18n.AppI18n
import com.fileapex.ui.arrival.ArrivalBatcher

/** Bulletin Board posts, received files and direct alerts from paired devices, as system notifications. */
internal class DesktopArrivalNotifications(
    private val sink: DesktopNotificationSink,
    private val inFront: () -> Boolean,
    private val boardEnabled: () -> Boolean,
    private val filesEnabled: () -> Boolean,
    private val openNote: (String) -> Unit,
    private val openFile: (String) -> Unit,
    private val openApp: () -> Unit,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val now: () -> Long
) {
    private val postedNotes = mutableSetOf<String>()
    private val files = ArrivalBatcher(windowMs = FILES_QUIET_MS, maxWaitMs = FILES_MAX_WAIT_MS)

    fun noteReceived(sourceDeviceName: String, content: String, noteId: String) {
        if (content.isBlank() || noteId.isBlank() || !boardEnabled() || inFront()) return
        synchronized(postedNotes) { postedNotes += noteId }
        sink.post(noteKey(noteId), NoteNotifyPolicy.notificationTitle(sourceDeviceName), content.shortened(), keep = true) { openNote(noteId) }
    }

    fun notesRemoved(noteIds: Collection<String>) {
        synchronized(postedNotes) { noteIds.filter { postedNotes.remove(it) } }.forEach { sink.remove(noteKey(it)) }
    }

    /** The board marks posts as seen while it is open behind another app too, so only a window in front counts as read. */
    fun unreadChanged(unreadIds: Set<String>) {
        if (!inFront()) return
        notesRemoved(synchronized(postedNotes) { postedNotes - unreadIds })
    }

    fun filesReceived(fileNames: List<String>, localPaths: List<String>) {
        if (fileNames.isEmpty() || !filesEnabled()) return
        val delayMs = synchronized(files) {
            val at = now()
            files.add(fileNames, localPaths, null, at)
            files.nextDueMs() - at
        }
        schedule(delayMs.coerceAtLeast(0L), ::flushFiles)
    }

    private fun flushFiles() {
        val batch = synchronized(files) { files.flushIfDue(now()) } ?: return
        if (inFront()) return
        val count = batch.fileNames.size
        sink.post("files:${now()}:${batch.fileNames.hashCode()}", AppI18n.plural("n_files_received", count, count.toString()),
            batch.fileNames.take(FILE_NAMES_SHOWN).joinToString(", ").shortened(FILE_NAMES_CHARS), keep = true) {
            batch.localPaths.firstOrNull()?.let(openFile) ?: openApp()
        }
    }

    fun directAlert(sourceDeviceName: String, content: String) {
        if (content.isBlank()) return
        sink.post("alert:$sourceDeviceName:$content", DeviceDisplayNames.resolve(sourceDeviceName, null), content.shortened(), keep = true, onOpen = openApp)
    }

    private fun noteKey(noteId: String) = "note:$noteId"

    private fun String.shortened(limit: Int = TEXT_CHARS): String = if (length <= limit) this else take(limit).trimEnd() + "…"

    private companion object {
        const val FILES_QUIET_MS = 2_000L
        const val FILES_MAX_WAIT_MS = 15_000L
        const val FILE_NAMES_SHOWN = 8
        const val FILE_NAMES_CHARS = 160
        const val TEXT_CHARS = 400
    }
}
