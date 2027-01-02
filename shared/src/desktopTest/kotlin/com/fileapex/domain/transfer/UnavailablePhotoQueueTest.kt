package com.fileapex.domain.transfer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.InMemoryDeviceDao
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.di.newTestDatabase
import com.fileapex.domain.presence.LanScanBackoff
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.domain.share.StagedShareFiles
import com.fileapex.network.FileApexClient
import com.fileapex.push.FileWaitingPush
import com.fileapex.push.PushResult
import com.fileapex.util.TimeUtils
import com.fileapex.platform.PhotosAssetInfo
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real queue with a picture the iPhone library cannot hand over. */
class UnavailablePhotoQueueTest {
    private val database = newTestDatabase()
    private val dao = database.pendingTransferDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository = DeviceRepository(InMemoryDeviceDao())
    private val client = FileApexClient(localDeviceId = { "phone" })
    private val presence = PeerPresenceMonitor(repository, client, LanScanBackoff(1_000L, 1_000L, TimeUtils::now))
    private val file = File.createTempFile("queued", ".txt").apply { writeText("hello") }
    private val gone = "/Photos/Recents/id2/IMG_0002.MOV"
    private val transfers = TransferManager(
        { repository }, client, FileTransferService(client = client), { true },
        { LocalIdentity(deviceId = "phone", deviceName = "Phone", rootPath = System.getProperty("java.io.tmpdir"), sharePort = 1) },
        { presence.onlineDeviceIds.value }, { presence }
    )

    @After fun stop() {
        scope.cancel()
        database.close()
        file.delete()
    }

    private fun queue(prepare: suspend (String) -> Unit) = TransferQueueCoordinator(
        dao, repository, transfers, presence, scope,
        FileWaitingPush({ null }, { PushResult.Sent }, { _, _ -> }),
        StagedShareFiles(database), prepareLocalFile = prepare
    )

    private suspend fun pair() = repository.upsert(
        PairedDeviceEntity(deviceId = "pc", deviceName = "PC", lastKnownIp = "", port = 1, publicKeyHash = "", rootPath = "/", os = "Windows", lastSeenEpochMs = 0L)
    )

    private suspend fun rows(until: (List<PendingTransferEntity>) -> Boolean) = withTimeout(20_000) { dao.observeAll().first(until) }

    @Test
    fun thePictureIsNamedInARowOfItsOwnAndTheRestStaysQueued() = runBlocking {
        pair()
        queue { if (it == gone) throw IllegalStateException("gone") }.enqueueLocalPaths(listOf(file.absolutePath, gone), listOf("pc"))
        val rows = rows { it.size == 2 }
        val paused = rows.single { it.status == "Paused" }
        assertTrue(paused.sourceJson.contains("IMG_0002.MOV"))
        assertTrue(paused.lastError.orEmpty().contains("IMG_0002.MOV"))
        assertEquals(1, rows.count { it.status == "Queued" && it.sourceJson.contains(file.name) && !it.sourceJson.contains("IMG_0002") })
    }

    @Test
    fun aRowRemovedDuringTheExportDoesNotComeBack() = runBlocking {
        pair()
        val exporting = CompletableDeferred<Unit>()
        val removed = CompletableDeferred<Unit>()
        val queue = queue {
            if (it == gone) {
                exporting.complete(Unit)
                removed.await()
                throw IllegalStateException("gone")
            }
        }
        queue.enqueueLocalPaths(listOf(file.absolutePath, gone), listOf("pc"))
        withTimeout(20_000) { exporting.await() }
        queue.remove(dao.observeAll().first().single().id)
        removed.complete(Unit)
        scope.coroutineContext.job.children.forEach { job -> withTimeoutOrNull(2_000) { job.join() } }
        assertEquals(emptyList<PendingTransferEntity>(), dao.observeAll().first())
    }

    /** The export went fine but another file is gone: the row its owner removed meanwhile must not return as a paused one. */
    @Test
    fun aRemovedRowDoesNotComeBackForAMissingFile() = runBlocking {
        pair()
        val exporting = CompletableDeferred<Unit>()
        val removed = CompletableDeferred<Unit>()
        val queue = queue {
            exporting.complete(Unit)
            removed.await()
        }
        queue.enqueueLocalPaths(listOf(file.absolutePath, gone), listOf("pc"))
        withTimeout(20_000) { exporting.await() }
        queue.remove(dao.observeAll().first().single().id)
        removed.complete(Unit)
        scope.coroutineContext.job.children.forEach { job -> withTimeoutOrNull(2_000) { job.join() } }
        assertEquals(emptyList<PendingTransferEntity>(), dao.observeAll().first())
    }

    /** Every look at a waiting row used to export its pictures again while the other device was off. */
    @Test
    fun aRowThatWaitsForItsDeviceIsExportedOnce() = runBlocking {
        pair()
        val exports = AtomicInteger()
        val queue = TransferQueueCoordinator(
            dao, repository, transfers, presence, scope, FileWaitingPush({ null }, { PushResult.Sent }, { _, _ -> }), StagedShareFiles(database),
            prepareLocalFile = { exports.incrementAndGet() },
            libraryItem = { if (it == file.absolutePath) PhotosAssetInfo("id", file.name, 5L, isImage = true) else null }
        )
        queue.enqueueLocalPaths(listOf(file.absolutePath), listOf("pc"))
        repeat(4) {
            queue.drainEligible()
            scope.coroutineContext.job.children.forEach { job -> withTimeoutOrNull(2_000) { job.join() } }
        }
        assertEquals("Queued", dao.observeAll().first().single().status)
        assertEquals(1, exports.get())
    }
}
