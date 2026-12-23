package com.fileapex.data.bulletin

/** The rows a pulling device has not seen yet, signed and ready to send. */
internal class BulletinChangeRows(database: com.fileapex.data.db.FileApexDatabase, private val items: BulletinSyncItems, private val signing: BulletinItemSigning) {
    private val messageDao = database.messageDao()
    private val tombstoneDao = database.tombstoneDao()
    private val flagDao = database.messageFlagDao()
    private val checklistDao = database.checklistItemDao()

    /** A [firstPull] fills an empty board: live posts with their flags and checklist lines, and nothing about deleted ones. */
    suspend fun since(from: Long, firstPull: Boolean): List<BulletinDelta.Change> {
        val tombstones = if (firstPull) emptyList() else tombstoneDao.getChangedSince(from)
        val flags = if (firstPull) flagDao.getOnLiveMessages() else flagDao.getChangedSince(from)
        val lines = if (firstPull) checklistDao.getOnLiveMessages() else checklistDao.getChangedSince(from)
        return messageDao.getChangedSince(from).mapNotNull { row -> items.message(row)?.let { BulletinDelta.Change(row.updatedAt, signing.attach(it)) } } +
            tombstones.map { BulletinDelta.Change(it.updatedAt, signing.attach(items.tombstone(it))) } +
            flags.map { BulletinDelta.Change(it.updatedAt, signing.attach(items.flag(it))) } +
            lines.mapNotNull { row -> items.checklistItem(row)?.let { BulletinDelta.Change(row.updatedAt, signing.attach(it)) } }
    }
}
