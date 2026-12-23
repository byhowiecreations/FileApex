package com.fileapex.update

actual object PendingUpdateStore {
    actual fun save(offer: PendingUpdateOffer?) {}

    actual fun load(): PendingUpdateOffer? = null

    actual fun markProcessedNote(noteId: String, timestampEpochMs: Long, signature: String) {}

    actual fun isNoteProcessed(noteId: String, timestampEpochMs: Long, signature: String): Boolean = false

    actual fun removeProcessedNote(noteId: String) {}

    actual fun markProcessedFile(signature: String) {}

    actual fun isFileProcessed(signature: String): Boolean = false

    actual fun removeProcessedFile(signature: String) {}

    actual fun setNoteInstallStatus(noteId: String, status: String) {}

    actual fun getNoteInstallStatus(noteId: String): String? = null

    actual fun isNoteInstalled(noteId: String): Boolean = false

    actual fun setLastAttemptedNoteId(noteId: String) {}

    actual fun getLastAttemptedNoteId(): String = ""

    actual fun setLastAttemptedTransactionId(transactionId: String) {}

    actual fun getLastAttemptedTransactionId(): String = ""

    actual fun setLastAttemptedInstallTimestamp(timestampEpochMs: Long) {}

    actual fun getLastAttemptedInstallTimestamp(): Long = 0L

    actual fun setTransactionInstallStatus(transactionId: String, status: String) {}

    actual fun getTransactionInstallStatus(transactionId: String): String? = null

    actual fun isTransactionInstalled(transactionId: String): Boolean = false

    actual fun saveTransactionRecord(record: com.fileapex.network.TransferTransactionRecord) {}

    actual fun getTransactionRecord(transactionId: String): com.fileapex.network.TransferTransactionRecord? = null

    actual fun findTransactionByFilePath(filePath: String): com.fileapex.network.TransferTransactionRecord? = null

    actual fun markTransactionInstallAttempted(transactionId: String) {}

    actual fun markTransactionInstalled(transactionId: String) {}

    actual fun purgeTransaction(transactionId: String) {}

    actual fun deleteUpdateApkAndCompleteTransaction(transactionId: String): Boolean = false
}
