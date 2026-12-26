package com.fileapex.presentation.explorer

import com.fileapex.domain.transfer.FolderMatch
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferBatchResult
import com.fileapex.presentation.BrowseTarget
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderCompareSessionTest {
    private val here = FolderSide(BrowseTarget.Local("local", "This Mac", "/"), "/home/me/Photos")
    private val there = FolderSide(BrowseTarget.Remote("peer", "Phone", "10.0.0.5", 4000, "/s"), "/s/DCIM")
    private val onHere = CopyOnWriteArrayList(listOf("both.jpg", "mine/a.jpg"))
    private val onThere = CopyOnWriteArrayList(listOf("both.jpg", "theirs.jpg"))
    private val sent = CopyOnWriteArrayList<Pair<List<String>, MultiCopyDeviceOption>>()
    private var walkFails = false
    private var hold: CompletableDeferred<Unit>? = null

    private fun tree(names: List<String>): List<MultiCopySource> =
        listOf(MultiCopySource.Local("r", 0, "/r", true, "r")) + names.map { MultiCopySource.Local(it.substringAfterLast('/'), 1, "/r/$it", false, "r/$it") }

    private val session = FolderCompareSession(
        here, there, CoroutineScope(Job() + Dispatchers.Unconfined),
        FolderCompareCalls(
            walk = { side -> if (walkFails) error("gone") else tree(if (side == here) onHere else onThere) },
            digest = { "x" },
            send = { sources, device ->
                hold?.await()
                val names = sources.map { it.relativeDestPath }
                sent += names to device
                (if (device.isLocal) onHere else onThere) += names
                TransferBatchResult(emptyList(), "sent ${names.size}", allFailed = false, partialFailure = false)
            }
        )
    )

    private fun settle() = runBlocking { withTimeout(5_000) { while (session.state.value.work != null) kotlinx.coroutines.delay(5) } }

    @Test fun missingFilesGoBothWaysIntoTheComparedFolders() {
        session.refresh(); settle()
        assertEquals(listOf(FolderMatch.SameSize, FolderMatch.OnlyFirst, FolderMatch.OnlySecond), session.state.value.rows.map { it.match })
        session.copyMissing(toSecond = true, toFirst = true); settle()
        assertEquals(listOf(listOf("mine/a.jpg"), listOf("theirs.jpg")), sent.map { it.first })
        assertEquals(listOf("/s/DCIM", "/home/me/Photos"), sent.map { it.second.destinationRoot })
        assertEquals("10.0.0.5", sent.first().second.host)
        assertTrue("compared again afterwards", session.state.value.rows.all { it.match == FolderMatch.SameSize })
        assertEquals("sent 1\nsent 1", session.state.value.message)
    }

    @Test fun aFolderThatCannotBeListedIsAnErrorAndOffersNoCopy() {
        walkFails = true
        session.refresh(); settle()
        assertFalse(session.state.value.listed)
        assertTrue(session.state.value.message != null)
        session.copyMissing(toSecond = true, toFirst = true)
        assertTrue(sent.isEmpty())
    }

    @Test fun checkingContentsMarksEqualFiles() {
        session.refresh(); settle()
        session.checkContents(); settle()
        assertEquals(FolderMatch.Same, session.state.value.rows.first { it.path == "both.jpg" }.match)
        assertNull(session.state.value.message)
    }

    @Test fun closingDoesNotStopACopyThatRuns() {
        session.refresh(); settle()
        hold = CompletableDeferred()
        session.copyMissing(toSecond = true, toFirst = false)
        session.close()
        hold!!.complete(Unit); settle()
        assertEquals(1, sent.size)
    }
}
