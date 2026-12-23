package com.fileapex.cloud.drive

actual object GoogleDriveClient {
    actual suspend fun uploadResumable(
        localAbsolutePath: String,
        fileName: String,
        mimeType: String,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)?,
        existingSessionUrl: String?,
        onSessionStarted: ((sessionUrl: String) -> Unit)?
    ): DriveUploadedFile = throw UnsupportedOperationException("uploadResumable is not available on iOS")

    actual suspend fun downloadToPath(
        driveFileId: String,
        destAbsolutePath: String,
        expectedSizeBytes: Long) {}

    actual suspend fun deleteFile(driveFileId: String) {}

    actual suspend fun storageFreeBytes(): Long? = null

    actual suspend fun loadLedger(ifNoneMatch: String?): DriveLedgerSnapshot = throw UnsupportedOperationException("loadLedger is not available on iOS")

    actual suspend fun saveLedger(ledger: DriveLedger, ifMatchEtag: String?): DriveLedgerSnapshot = throw UnsupportedOperationException("saveLedger is not available on iOS")

    actual suspend fun verifyRelayAccess() {}

    actual suspend fun purgeRelayFolder(): Int = 0
}
