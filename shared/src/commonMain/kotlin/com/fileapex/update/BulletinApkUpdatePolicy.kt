package com.fileapex.update

/** Which FileApex packages download and install by themselves, and which only when asked. */
object BulletinApkUpdatePolicy {
    /** A FileApex release package for any processor. It installs only through the update checks. */
    fun isReleaseApk(fileName: String?): Boolean =
        fileName != null && AndroidReleaseApk.version(fileName) != null

    /** A release package this device may install by itself. Without a processor list nothing is installed anyway. */
    fun matchesAutoUpdateApk(
        fileName: String?,
        deviceAbis: List<String> = PlatformUpdateInstaller.deviceAbis
    ): Boolean {
        if (fileName == null) return false
        val abi = AndroidReleaseApk.abi(fileName) ?: return false
        return deviceAbis.isEmpty() || abi == AndroidReleaseApk.preferredAbi(deviceAbis)
    }

    /** Install only after another FileApex device sent this package. Browsing and Send never do. */
    fun installsWhenOpening(
        fileName: String?,
        receivedFromPeer: Boolean,
        deviceAbis: List<String> = PlatformUpdateInstaller.deviceAbis
    ): Boolean = receivedFromPeer && matchesAutoUpdateApk(fileName, deviceAbis)

    /** Any other package installs only when the user taps it; FileApex release packages keep the update path. */
    fun installsOnUserTap(fileName: String?): Boolean {
        val name = fileName?.trim().orEmpty()
        return name.endsWith(".apk", ignoreCase = true) && !isReleaseApk(name)
    }

    /** A package that came from a peer is already local, so the sheet only appears when the install permission is missing. */
    fun showsSheetOnResume(offerIsLocalFile: Boolean, canInstallPackages: Boolean): Boolean =
        !offerIsLocalFile || !canInstallPackages

    fun showsSheetOnResume(offer: PendingUpdateOffer): Boolean =
        showsSheetOnResume(offer.assetDownloadUrl.isBlank(), PlatformInstallPermission.canRequestPackageInstalls())

    fun extractVersionFromApkName(fileName: String?): String? {
        if (fileName.isNullOrBlank()) return null
        val trimmed = fileName.trim()
        AndroidReleaseApk.version(trimmed)?.let { return it }
        val match = Regex("""v?[0-9]+\.[0-9]+\.[0-9]+[a-zA-Z0-9]*""").find(trimmed)
        return match?.value?.let { if (it.startsWith("v")) it else "v$it" }
    }

    fun buildFileSignature(fileName: String?, fileSizeBytes: Long = 0L, timestampEpochMs: Long = 0L): String {
        val name = fileName.orEmpty().trim()
        if (name.isBlank()) return ""
        return "${name}_${fileSizeBytes}_${timestampEpochMs}"
    }

    fun shouldAutoUpdateNote(
        fileName: String?,
        noteId: String?,
        noteEpochMs: Long = 0L,
        fileSizeBytes: Long = 0L
    ): Boolean {
        if (com.fileapex.di.FileApexServices.managedByStore) return false
        if (!matchesAutoUpdateApk(fileName)) return false
        val id = noteId.orEmpty()
        if (id.isNotBlank() && PendingUpdateStore.getNoteInstallStatus(id) != null) return false
        val sig = buildFileSignature(fileName, fileSizeBytes, noteEpochMs)
        return !PendingUpdateStore.isNoteProcessed(
            noteId = id,
            timestampEpochMs = noteEpochMs,
            signature = sig
        )
    }

    fun shouldAutoUpdateDirectFile(
        fileName: String?,
        fileSizeBytes: Long = 0L,
        modifiedEpochMs: Long = 0L,
        transactionId: String = ""
    ): Boolean {
        if (com.fileapex.di.FileApexServices.managedByStore) return false
        if (!matchesAutoUpdateApk(fileName)) return false
        if (transactionId.isNotBlank()) {
            if (PendingUpdateStore.isTransactionInstalled(transactionId) ||
                com.fileapex.network.TransferTransactionJournal.isInstalled(transactionId)
            ) {
                return false
            }
            return true
        }
        val sig = buildFileSignature(fileName, fileSizeBytes, modifiedEpochMs)
        return !PendingUpdateStore.isFileProcessed(sig)
    }
}
