package com.fileapex.ios

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.domain.share.ShareSender
import com.fileapex.domain.share.ShareSnapshots
import com.fileapex.domain.share.ShareStaging
import com.fileapex.domain.share.ShareTextFile
import com.fileapex.network.FileApexMdnsBrowser
import com.fileapex.platform.generateDeviceId
import com.fileapex.util.PathUtils
import com.fileapex.util.TimeUtils
import com.fileapex.security.tls.ShareExtensionIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What the share sheet extension calls; the framework exports only this module, so the shared code is reached through here. */
object ShareExtensionEntry {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Lock()

    /** Addresses each device announced since the sheet opened, the newest last. */
    private val seen = HashMap<String, LinkedHashSet<String>>()

    /** Must run before anything else in the extension: it may use the app's key but never make one. */
    fun start() {
        ShareExtensionIdentity.restrictToReading()
        FileApexMdnsBrowser.start { host, _, deviceId ->
            if (deviceId != null) lock.withLock { seen.getOrPut(deviceId) { LinkedHashSet() }.add(host) }
        }
    }

    /** A new folder path in [tempPath] for the files being shared. */
    fun stagingFolder(tempPath: String): String = PathUtils.join(tempPath, ShareStaging.FOLDER_PREFIX + generateDeviceId())

    fun abandonedStaging(tempPath: String): List<String> = ShareStaging.abandoned(tempPath, TimeUtils.now())

    /** The sheet is closing: stop listening for devices. */
    fun stop() = FileApexMdnsBrowser.stop(fast = true)

    /** Shared text or a link as a file in [folderPath]; null when there is nothing in it. */
    fun writeText(folderPath: String, title: String?, text: String): String? = ShareTextFile.write(folderPath, title, text)

    /** The paired devices the app last wrote down, or none before the app has run once. */
    fun peers(groupPath: String): List<ShareDevice> =
        ShareSnapshots.read(groupPath)?.peers.orEmpty().sortedBy { it.name.lowercase() }.map { ShareDevice(it.id, it.name, it.platform) }

    /** Sends the staged files to [deviceId]; [onDone] gets null on success or the reason it failed, once. */
    fun send(
        groupPath: String,
        deviceId: String,
        filePaths: List<String>,
        onProgress: (Long, Long) -> Unit,
        onDone: (String?) -> Unit
    ): ShareSendHandle {
        val job = scope.launch {
            val snapshot = ShareSnapshots.read(groupPath)
            if (snapshot == null) {
                onDone("Open FileApex once, then try again.")
                return@launch
            }
            val outcome = ShareSender.send(snapshot, deviceId, filePaths, lock.withLock { seen[deviceId].orEmpty().reversed() }, onProgress)
            onDone(outcome.failure)
        }
        return ShareSendHandle(job)
    }
}

class ShareSendHandle internal constructor(private val job: Job) {
    /** Stops the send; [onStopped] runs once the receiver was told to drop what arrived, or could not be. */
    fun cancel(onStopped: () -> Unit) {
        job.invokeOnCompletion { onStopped() }
        job.cancel()
    }
}

class ShareDevice(val id: String, val name: String, val platform: String)
