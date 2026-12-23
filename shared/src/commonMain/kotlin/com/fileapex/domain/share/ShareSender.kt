package com.fileapex.domain.share

import com.fileapex.domain.transfer.MultiCopyBroadcastEngine
import com.fileapex.domain.transfer.MultiCopyDestination
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferTransactionIds
import com.fileapex.i18n.AppI18n
import com.fileapex.network.FileApexClient
import com.fileapex.network.InboxTarget
import com.fileapex.network.discardUpload
import com.fileapex.platform.generateDeviceId
import com.fileapex.security.tls.PeerTlsRoutes
import com.fileapex.util.PathUtils
import com.fileapex.platform.UniqueFileNames
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

data class ShareSendOutcome(val sent: Int, val failure: String?)

/**
 * Sends the files staged by the share sheet to one paired device from the sheet's own process, over the same engine,
 * pinned TLS and receive rules the app uses. It holds no database and never touches the device's keys.
 */
object ShareSender {
    /** [seenHosts] are the addresses the chosen device announces on the network right now. */
    suspend fun send(
        snapshot: ShareSnapshot,
        deviceId: String,
        filePaths: List<String>,
        seenHosts: List<String> = emptyList(),
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null
    ): ShareSendOutcome {
        val peer = snapshot.peers.firstOrNull { it.id == deviceId }
            ?: return ShareSendOutcome(0, AppI18n.t("selected_devices_not_paired"))
        val addresses = addressesOf(peer, seenHosts)
        // One update per address: the route table keeps every address a pinned device was given.
        (addresses.drop(1) + addresses.first()).forEach { PeerTlsRoutes.update(listOf(it.asDevice())) }
        return sendTo(addresses, snapshot.localDeviceId, filePaths, onProgress)
    }

    /**
     * The same device at each address worth trying, best first. The snapshot is as old as the app's last run, so an address
     * announced now comes before it. Anyone can announce an address, so it counts only when the pinned key proves who answers.
     */
    internal fun addressesOf(peer: SharePeer, seenHosts: List<String>): List<SharePeer> {
        val pinned = peer.pin.isNotEmpty() && peer.tlsPort in 1..65535
        return ((if (pinned) seenHosts.map { peer.copy(host = it.trim()) } else emptyList()) + peer).distinct()
    }

    internal suspend fun sendTo(
        addresses: List<SharePeer>,
        localDeviceId: String,
        filePaths: List<String>,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null
    ): ShareSendOutcome {
        val sources = sourcesOf(filePaths) ?: return ShareSendOutcome(0, AppI18n.t("queued_source_missing", missingName(filePaths)))
        val client = FileApexClient(localDeviceId = { localDeviceId })
        TransferActivityGuard.addBatchBytes(sources.sumOf { it.sizeBytes })
        return withContext(Dispatchers.Default) {
            val watcher = onProgress?.let { report ->
                launchWatcher(this, report)
            }
            try {
                val shareId = generateDeviceId()
                var candidates = addresses
                var sent = 0
                var failure: String? = null
                for (source in sources) {
                    var result = sendOne(client, candidates.first(), source, shareId)
                    while (result.unreachable && candidates.size > 1) {
                        candidates = candidates.drop(1)
                        result = sendOne(client, candidates.first(), source, shareId)
                    }
                    if (result.message == null) sent++ else if (failure == null) failure = result.message
                }
                ShareSendOutcome(sent, failure)
            } finally {
                watcher?.cancelAndJoin()
            }
        }
    }

    private class OneResult(val message: String?, val unreachable: Boolean)

    private suspend fun sendOne(client: FileApexClient, peer: SharePeer, source: MultiCopySource.Local, shareId: String): OneResult {
        val destination = MultiCopyDestination.RemoteDevice(
            deviceId = peer.id,
            deviceName = peer.name,
            host = peer.host,
            port = peer.httpPort,
            absolutePath = PathUtils.join(InboxTarget.ROOT, source.relativeDestPath)
        )
        // A closed sheet never resumes, so what arrived of an unfinished file is of no use to the receiver.
        suspend fun discard() = client.discardUpload(
            peer.host, peer.httpPort, destination.absolutePath, TransferTransactionIds.forSend(shareId, source.relativeDestPath, peer.id)
        )
        try {
            val result = cancellableCatching("ShareSender: sending a shared file") {
                MultiCopyBroadcastEngine(client).broadcast(listOf(source), listOf(destination), transferKey = shareId).first()
            }
            val message = result.exceptionOrNull()?.let { it.message ?: AppI18n.t("transfer_failed_on", peer.name) }
                ?: result.getOrNull()?.failures?.values?.firstOrNull()
            val unreachable = result.getOrNull()?.unreachableDeviceIds?.isNotEmpty() == true
            if (message != null && !unreachable) discard()
            return OneResult(message, unreachable)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { discard() }
            throw cancelled
        }
    }

    private fun launchWatcher(scope: CoroutineScope, report: (Long, Long) -> Unit): Job = scope.launch {
        TransferActivityGuard.statsFlow.collect { stats ->
            if (stats.totalBytes > 0L) report(stats.sentBytes, stats.totalBytes)
        }
    }

    private fun sourcesOf(paths: List<String>): List<MultiCopySource.Local>? {
        val taken = HashSet<String>()
        return paths.map { path ->
            val file = Path(path)
            val size = SystemFileSystem.metadataOrNull(file)?.takeIf { it.isRegularFile }?.size ?: return null
            val name = path.substringAfterLast('/')
            var candidate = name
            var index = 1
            while (!taken.add(candidate.lowercase())) candidate = UniqueFileNames.numbered(name, index++)
            MultiCopySource.Local(fileName = name, sizeBytes = size, absolutePath = path, relativeDestPath = candidate)
        }
    }

    private fun missingName(paths: List<String>): String =
        paths.firstOrNull { SystemFileSystem.metadataOrNull(Path(it))?.isRegularFile != true }?.substringAfterLast('/').orEmpty()
}
