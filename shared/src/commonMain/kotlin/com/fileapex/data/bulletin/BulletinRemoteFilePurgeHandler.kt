package com.fileapex.data.bulletin

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.settings.BulletinRemoteFilePurgePreference
import com.fileapex.di.FileApexServices
import com.fileapex.platform.defaultDownloadsDir
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

import com.fileapex.update.BulletinApkUpdatePolicy
import com.fileapex.update.currentAppVersionName
import com.fileapex.update.isInstalledVersionStrictlyNewer
import com.fileapex.platform.UniqueFileNames
import com.fileapex.util.cancellableCatching

data class BulletinRemotePurgePrompt(
    val messageId: String,
    val fileName: String,
    val localPath: String
)

/** The files another device asked to remove while the owner has not yet chosen; one question covers all of them. */
object BulletinRemoteFilePurgeCoordinator {
    private val _pendingPrompts = MutableStateFlow<List<BulletinRemotePurgePrompt>>(emptyList())
    val pendingPrompts: StateFlow<List<BulletinRemotePurgePrompt>> = _pendingPrompts.asStateFlow()

    fun requestPrompt(prompt: BulletinRemotePurgePrompt) =
        _pendingPrompts.update { waiting -> if (waiting.any { it.messageId == prompt.messageId }) waiting else waiting + prompt }

    fun takePrompts(): List<BulletinRemotePurgePrompt> = _pendingPrompts.getAndUpdate { emptyList() }
}

object BulletinRemoteFilePurgeHandler {
    suspend fun handle(messageId: String) {
        val repository = FileApexServices.bulletinBoardRepository
        val message = repository.getMessage(messageId) ?: return
        if (message.isPinned) {
            println("BulletinRemoteFilePurge: skip $messageId - locked note")
            return
        }
        val meta = repository.decodeFileMetadata(message) ?: return
        if (!BulletinRemoteFilePurgePolicy.shouldScrubLocalCopy(
                isAndroid = currentPlatformLabel() == "Android",
                selfDeviceId = loadLocalIdentity().deviceId,
                originNode = meta.originNode,
                messageOriginDeviceId = message.originDeviceId
            )
        ) {
            println("BulletinRemoteFilePurge: skip $messageId - sender or non-phone")
            return
        }
        val downloadsDir = defaultDownloadsDir()
        val localPath = BulletinRemoteFilePurgeResolver.resolve(meta, downloadsDir)

        val isAutoUpdateApk = BulletinApkUpdatePolicy.isReleaseApk(meta.fileName) &&
            FileApexServices.settings.bulletin.remoteFilePurgePreference.value != BulletinRemoteFilePurgePreference.DISABLED
        if (isAutoUpdateApk) {
            if (!localPath.isNullOrBlank()) {
                if (scrubLocalFile(localPath, downloadsDir)) {
                    println("BulletinRemoteFilePurge: auto-purged staged APK for $messageId")
                } else {
                    println("BulletinRemoteFilePurge: delete failed for $messageId")
                }
            }
            pruneMatchingAutoUpdateApks(meta.fileName, downloadsDir)
            pruneStaleAutoUpdateApks(downloadsDir)
            val pending = com.fileapex.update.PendingUpdateStore.load()
            if (pending != null && (pending.originNoteId == messageId || pending.assetName == meta.fileName)) {
                com.fileapex.update.PendingUpdateStore.save(null)
                com.fileapex.platform.dismissAppUpdateNotification()
            }
            return
        }

        if (localPath.isNullOrBlank()) {
            println(
                "BulletinRemoteFilePurge: skip $messageId name=${meta.fileName} - no FileApex downloads copy"
            )
            return
        }

        when (FileApexServices.settings.bulletin.remoteFilePurgePreference.value) {
            BulletinRemoteFilePurgePreference.ENABLED -> {
                if (scrubLocalFile(localPath, downloadsDir)) {
                    println("BulletinRemoteFilePurge: deleted file for $messageId")
                } else {
                    println("BulletinRemoteFilePurge: delete failed for $messageId")
                }
            }
            BulletinRemoteFilePurgePreference.DISABLED -> {
                println("BulletinRemoteFilePurge: skip $messageId - remote purge disabled")
            }
            BulletinRemoteFilePurgePreference.UNCONFIGURED -> {
                BulletinRemoteFilePurgeCoordinator.requestPrompt(
                    BulletinRemotePurgePrompt(
                        messageId = messageId,
                        fileName = meta.fileName,
                        localPath = localPath
                    )
                )
            }
        }
    }

    fun resolveFirstTimePrompt(deleteFiles: Boolean) {
        val preference = if (deleteFiles) {
            BulletinRemoteFilePurgePreference.ENABLED
        } else {
            BulletinRemoteFilePurgePreference.DISABLED
        }
        FileApexServices.settings.bulletin.setRemoteFilePurgePreference(preference)
        val asked = BulletinRemoteFilePurgeCoordinator.takePrompts()
        if (deleteFiles) asked.forEach { scrubLocalFile(it.localPath, defaultDownloadsDir()) }
    }

    fun scrubLocalFile(localPath: String, downloadsDir: String = defaultDownloadsDir()): Boolean {
        if (!BulletinRemoteFilePurgeResolver.isSafeDeletePath(localPath, downloadsDir)) {
            println("BulletinRemoteFilePurge: refused path outside downloads")
            return false
        }
        return cancellableCatching("BulletinRemoteFilePurgeHandler scrubLocalFile") {
            val path = Path(localPath)
            if (SystemFileSystem.exists(path)) {
                SystemFileSystem.delete(path)
            }
            true
        }.getOrElse { error ->
            println("BulletinRemoteFilePurge: delete error ${error.message}")
            false
        }
    }

    private fun pruneMatchingAutoUpdateApks(fileName: String, downloadsDir: String) {
        val root = Path(downloadsDir)
        if (!SystemFileSystem.exists(root)) return
        cancellableCatching("BulletinRemoteFilePurgeHandler pruneMatchingAutoUpdateApks") {
            for (child in SystemFileSystem.list(root)) {
                val childName = child.name
                if (UniqueFileNames.matchesOriginalOrCollision(fileName, childName) ||
                    childName.equals(fileName, ignoreCase = true)
                ) {
                    val candidate = child.toString()
                    if (BulletinRemoteFilePurgeResolver.isSafeDeletePath(candidate, downloadsDir)) {
                        cancellableCatching("BulletinRemoteFilePurgeHandler pruneMatchingAutoUpdateApks 2") { SystemFileSystem.delete(child) }
                    }
                }
            }
        }
    }

    fun pruneStaleAutoUpdateApks(downloadsDir: String = defaultDownloadsDir()) {
        val root = Path(downloadsDir)
        if (!SystemFileSystem.exists(root)) return
        val currentVersion = currentAppVersionName()
        cancellableCatching("BulletinRemoteFilePurgeHandler pruneStaleAutoUpdateApks") {
            for (child in SystemFileSystem.list(root)) {
                val childName = child.name
                if (BulletinApkUpdatePolicy.isReleaseApk(childName)) {
                    val apkVersion = BulletinApkUpdatePolicy.extractVersionFromApkName(childName)
                    val candidate = child.toString()
                    val shouldPrune = when {
                        apkVersion == null -> true
                        isInstalledVersionStrictlyNewer(currentVersion, apkVersion) -> true
                        apkVersion == currentVersion -> {
                            val activeOffer = com.fileapex.update.PendingUpdateStore.load()
                            if (activeOffer?.assetName == childName || activeOffer?.localFilePath == candidate) {
                                false
                            } else {
                                val record = com.fileapex.network.TransferTransactionJournal.findRecordByFilePath(candidate)
                                record != null && record.installed
                            }
                        }
                        else -> false
                    }
                    if (shouldPrune) {
                        if (BulletinRemoteFilePurgeResolver.isSafeDeletePath(candidate, downloadsDir)) {
                            cancellableCatching("BulletinRemoteFilePurgeHandler pruneStaleAutoUpdateApks 2") { SystemFileSystem.delete(child) }
                        }
                    }
                }
            }
        }
    }
}
