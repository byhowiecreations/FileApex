package com.fileapex.update

/**
 * Selective auto-download and update policy for Bulletin Board APK payloads.
 *
 * Restricts automatic background downloading strictly to APK files matching:
 * `FileApex-v[0-9]+\.[0-9]+\.[0-9]+[a-zA-Z]*\.apk`
 */
object BulletinApkUpdatePolicy {
    val APK_NAME_REGEX = Regex("^FileApex-v[0-9]+\\.[0-9]+\\.[0-9]+[a-zA-Z]*(?: \\([0-9]+\\))?\\.apk$")

    fun matchesAutoUpdateApk(fileName: String?): Boolean {
        if (fileName.isNullOrBlank()) return false
        return APK_NAME_REGEX.matches(fileName.trim())
    }

    /** Install only after another FileApex device sent this package. Browsing and Send never do. */
    fun installsWhenOpening(fileName: String?, receivedFromPeer: Boolean): Boolean =
        receivedFromPeer && matchesAutoUpdateApk(fileName)

    /** Any other package installs only when the user taps it; FileApex release packages keep the update path. */
    fun installsOnUserTap(fileName: String?): Boolean {
        val name = fileName?.trim().orEmpty()
        return name.endsWith(".apk", ignoreCase = true) && !matchesAutoUpdateApk(name)
    }

    /** A package that came from a peer is already local, so the sheet only appears when the install permission is missing. */
    fun showsSheetOnResume(offerIsLocalFile: Boolean, canInstallPackages: Boolean): Boolean =
        !offerIsLocalFile || !canInstallPackages

    fun showsSheetOnResume(offer: PendingUpdateOffer): Boolean =
        showsSheetOnResume(offer.assetDownloadUrl.isBlank(), PlatformInstallPermission.canRequestPackageInstalls())

    fun extractVersionFromApkName(fileName: String?): String? {
        if (fileName.isNullOrBlank()) return null
        val trimmed = fileName.trim()
        val withoutCollision = trimmed.replace(Regex(""" \([0-9]+\)\.apk$"""), ".apk")
        if (matchesAutoUpdateApk(withoutCollision)) {
            return withoutCollision.removePrefix("FileApex-").removeSuffix(".apk")
        }
        val match = Regex("""v?[0-9]+\.[0-9]+\.[0-9]+[a-zA-Z0-9]*""").find(withoutCollision)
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
