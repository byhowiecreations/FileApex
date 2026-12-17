package com.fileapex.network

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A delete from another device goes to the trash; only after the trash failed may it be deleted for good, and only if the sender said so. */
class RemoteDeletePolicyTest {
    private val trashed = mutableListOf<List<String>>()
    private val purged = mutableListOf<List<String>>()

    private fun run(permanent: Boolean, trash: (List<String>) -> Unit = { trashed += it }, purge: (List<String>) -> Unit = { purged += it }) =
        RemoteDeletePolicy.delete("/d/a.txt", permanent, trash, purge)

    @Test fun trashThatWorksIsAlwaysUsedEvenWhenPermanentWasAsked() {
        assertEquals(RemoteDeletePolicy.Outcome.Deleted, run(permanent = true))
        assertEquals(listOf(listOf("/d/a.txt")), trashed)
        assertTrue(purged.isEmpty())
    }

    @Test fun trashFailureWithoutPermanentFlagDeletesNothing() {
        val outcome = run(permanent = false, trash = { error("no trash") })
        assertEquals(RemoteDeletePolicy.Outcome.TrashUnavailable, outcome)
        assertTrue(purged.isEmpty())
    }

    @Test fun trashFailureWithPermanentFlagDeletesForGood() {
        val outcome = run(permanent = true, trash = { throw IOException("no trash") })
        assertEquals(RemoteDeletePolicy.Outcome.Deleted, outcome)
        assertEquals(listOf(listOf("/d/a.txt")), purged)
    }

    @Test fun aFailedPermanentDeleteIsAnErrorNotASilentSuccess() {
        try {
            run(permanent = true, trash = { error("no trash") }, purge = { throw IOException("locked") })
            fail("expected the purge failure")
        } catch (expected: IOException) {
            assertEquals("locked", expected.message)
        }
    }

    @Test fun cancellationIsNeverTurnedIntoAPermanentDelete() {
        try {
            run(permanent = true, trash = { throw CancellationException("stop") })
            fail("expected cancellation")
        } catch (expected: CancellationException) {
            assertTrue(purged.isEmpty())
        }
    }

    @Test fun aDeleteTellsWhichFolderChangedAndAKeptItemDoesNot() {
        val changed = mutableListOf<List<String>>()
        RemoteDeletePolicy.delete("/d/a.txt", false, {}, {}) { changed += it }
        RemoteDeletePolicy.delete("/d/b.txt", false, { error("no trash") }, {}) { changed += it }
        assertEquals(listOf(listOf("/d")), changed)
    }
}
