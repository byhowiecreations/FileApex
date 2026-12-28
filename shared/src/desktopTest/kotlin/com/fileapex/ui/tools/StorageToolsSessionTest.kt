package com.fileapex.ui.tools

import com.fileapex.platform.FolderScanner
import com.fileapex.platform.StorageFileEntry
import com.fileapex.platform.StorageScan
import com.fileapex.platform.StorageUsage
import com.fileapex.platform.storageScanOf
import com.fileapex.ui.KeptState
import com.fileapex.ui.StorageToolsSession
import com.fileapex.ui.ToolsPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageToolsSessionTest {
    private val files = listOf("a", "b").map { StorageFileEntry("/r/$it", it, 100_000, 1L, "") }
    private val found = CompletableDeferred<StorageScan>()
    private var scans = 0
    private val scanner = object : FolderScanner {
        override suspend fun scan(root: String, onProgress: (Int) -> Unit): StorageScan {
            scans++
            onProgress(7)
            return found.await()
        }
    }
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)

    private fun session(scanner: FolderScanner? = this.scanner, readAll: () -> StorageScan = { error("not on a computer") }) =
        StorageToolsSession(scope, scanner, { readAll() to emptyList() }, { path, _ -> if (path.endsWith("x")) path else "same" }, Dispatchers.Unconfined)

    @Test
    fun aRunningScanGoesOnWhenTheScreenIsBuiltAnew() {
        val kept = KeptState()
        val before = kept.get("tools", emptyList()) { session() }
        before.start()
        before.readFolder("/r/")
        assertTrue(before.loading)
        val after = kept.get("tools", emptyList()) { session() }
        after.start()
        assertSame(before, after)
        assertEquals(7, after.filesRead)
        found.complete(storageScanOf(StorageUsage(10, 5), files))
        assertNotNull(after.scan)
        assertFalse(after.loading)
        assertEquals(1, scans)
        assertEquals("/r", after.root)
    }

    @Test
    fun cancelEndsTheScan() {
        val tools = session()
        tools.readFolder("/r")
        tools.cancelScan()
        assertFalse(tools.loading)
        assertNull(tools.scan)
    }

    @Test
    fun closingToolsStopsTheScan() {
        val tools = session(object : FolderScanner {
            override suspend fun scan(root: String, onProgress: (Int) -> Unit): StorageScan = awaitCancellation()
        })
        tools.readFolder("/r")
        scope.cancel()
        assertFalse(tools.loading)
    }

    @Test
    fun aPhoneIsReadOnceHoweverOftenItFolds() {
        var reads = 0
        val tools = session(scanner = null) { reads++; storageScanOf(StorageUsage(10, 5), files) }
        repeat(3) { tools.start() }
        assertEquals(1, reads)
        assertNotNull(tools.scan)
    }

    @Test
    fun duplicatesAreLookedForOnTheirPageAndAgainAfterANewScan() {
        val tools = session(scanner = null) { storageScanOf(StorageUsage(10, 5), files) }
        tools.start()
        assertNull(tools.duplicates)
        tools.page = ToolsPage.Duplicates
        assertEquals(1, tools.duplicates?.size)
        tools.reload()
        assertEquals(1, tools.duplicates?.size)
        tools.onTrashedHere(setOf("/r/a"))
        assertEquals(0, tools.duplicates?.size)
    }
}
