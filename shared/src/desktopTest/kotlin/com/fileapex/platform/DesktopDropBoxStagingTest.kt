package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopDropBoxStagingTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun stagedFilesRejectsDuplicatesAndBlankPaths() {
        val f1 = tempDir.newFile("file1.txt")
        val f2 = tempDir.newFile("file2.txt")

        val state = DesktopDropBoxStagingState()
        state.appendValidPaths(listOf(f1.absolutePath, "", f2.absolutePath, f1.absolutePath))

        assertEquals(2, state.stagedPaths.size)
        assertEquals(listOf(f1.absolutePath, f2.absolutePath), state.stagedPaths)
    }

    @Test
    fun removeFileRemovesSpecificPath() {
        val f1 = tempDir.newFile("a.txt")
        val f2 = tempDir.newFile("b.txt")

        val state = DesktopDropBoxStagingState()
        state.appendValidPaths(listOf(f1.absolutePath, f2.absolutePath))
        state.removePath(f1.absolutePath)

        assertEquals(listOf(f2.absolutePath), state.stagedPaths)
    }

    @Test
    fun clearResetsStagedFilesAndSendingFlag() {
        val f1 = tempDir.newFile("sample.pdf")
        val state = DesktopDropBoxStagingState()
        state.appendValidPaths(listOf(f1.absolutePath))
        state.isSending = true

        state.clear()
        assertTrue(state.stagedPaths.isEmpty())
        assertFalse(state.isSending)
    }

    @Test
    fun stagedEntriesKnowTheirNameAndKindSoDrawingNeverTouchesTheDisk() {
        val file = tempDir.newFile("a.txt")
        val folder = tempDir.newFolder("pictures")
        val state = DesktopDropBoxStagingState(now = { 5_000L })

        state.appendValidPaths(listOf(file.absolutePath, folder.absolutePath))

        assertEquals(
            listOf(
                Triple(file.absolutePath, "a.txt", false),
                Triple(folder.absolutePath, "pictures", true)
            ),
            state.stagedEntries.map { Triple(it.path, it.name, it.isDirectory) }
        )
        assertEquals(listOf(5_000L, 5_000L), state.stagedEntries.map { it.addedAtMs })
        state.removePath(file.absolutePath)
        assertEquals(listOf(folder.absolutePath), state.stagedEntries.map { it.path })
        state.clear()
        assertTrue(state.stagedEntries.isEmpty())
    }

    private fun device(id: String, name: String = id, online: Boolean = true) = DesktopTrayDeviceSnapshot(id = id, name = name, isOnline = online)

    private fun label(state: DesktopDropBoxStagingState, devices: List<DesktopTrayDeviceSnapshot>) =
        DesktopDropBoxStagingState.destinationLabel(state.targetDeviceIds, devices, chooseText = "Choose devices") { count -> "$count destinations" }

    @Test
    fun theHeaderNamesOneDeviceCountsSeveralAndAsksToChooseWhenThereIsNone() {
        val devices = listOf(device("dev-1", "Ursula-Ubuntu"), device("dev-2", "Pixel"))
        val state = DesktopDropBoxStagingState()
        assertEquals("Choose devices", label(state, devices))
        state.setTargets(listOf("dev-1"))
        assertEquals("Ursula-Ubuntu", label(state, devices))
        state.setTargets(listOf("dev-1", "dev-2"))
        assertEquals("2 destinations", label(state, devices))
    }

    @Test
    fun tickingADeviceAddsItAndTickingItAgainTakesItAway() {
        val state = DesktopDropBoxStagingState()
        state.toggleTarget("a")
        state.toggleTarget("b")
        assertEquals(listOf("a", "b"), state.targetDeviceIds)
        state.toggleTarget("a")
        assertEquals(listOf("b"), state.targetDeviceIds)
    }

    @Test
    fun aBoxOpenedByADragGetsTheLastChosenDevicesThatAreStillPairedElseTheOnlyDeviceElseNone() {
        val state = DesktopDropBoxStagingState()
        assertEquals(emptyList<String>(), state.targetsForSummon(listOf(device("a"), device("b"))))
        assertEquals(listOf("a"), state.targetsForSummon(listOf(device("a"))))

        state.setTargets(listOf("b", "gone"))
        state.rememberTargets()
        state.toggleTarget("b")
        state.toggleTarget("a")
        assertEquals("ticking in the picker is not a send", listOf("b", "gone"), state.rememberedTargetIds)
        state.setTargets(emptyList())
        state.rememberTargets()
        assertEquals("an empty choice is never remembered", listOf("b", "gone"), state.rememberedTargetIds)
        assertEquals(listOf("b"), state.targetsForSummon(listOf(device("a"), device("b"))))
    }

    @Test
    fun searchMatchesAnyPartOfTheNameIgnoringCaseAndAnEmptySearchShowsAll() {
        val devices = listOf(device("1", "Cliff's MacBook Pro"), device("2", "Pixel 9"), device("3", "OMV Docker"))
        assertEquals(devices, DesktopDropBoxStagingState.matchingDevices(devices, "  "))
        assertEquals(listOf("1"), DesktopDropBoxStagingState.matchingDevices(devices, "macbook").map { it.id })
        assertEquals(listOf("3"), DesktopDropBoxStagingState.matchingDevices(devices, " docker ").map { it.id })
        assertEquals(emptyList<DesktopTrayDeviceSnapshot>(), DesktopDropBoxStagingState.matchingDevices(devices, "zzz"))
    }

    @Test
    fun aBoxADragOpenedClosesWhenThatDragEndsOutsideItWithNothingDropped() {
        val state = DesktopDropBoxStagingState()
        state.openedByDrag = true
        assertTrue(state.closesWhenDragEnds(pointerInside = false, closeSetting = true))
        assertFalse("dropped into the box", state.closesWhenDragEnds(pointerInside = true, closeSetting = true))
        assertFalse("the person keeps it open", state.closesWhenDragEnds(pointerInside = false, closeSetting = false))
        state.isPinned = true
        assertFalse("pinned", state.closesWhenDragEnds(pointerInside = false, closeSetting = true))
        state.isPinned = false
        state.append(listOf(DesktopStagedEntry("/x", "x", isDirectory = false, addedAtMs = 0L)))
        assertFalse("holds files", state.closesWhenDragEnds(pointerInside = false, closeSetting = true))
        state.clear()
        state.openedByDrag = false
        assertFalse("opened from the menu bar or tray", state.closesWhenDragEnds(pointerInside = false, closeSetting = true))
    }

    @Test
    fun aFileMovedOutOfTheBoxLeavesItAndACopiedOneStays() {
        val moved = tempDir.newFile("moved.txt")
        val copied = tempDir.newFile("copied.txt")
        val state = DesktopDropBoxStagingState()
        state.appendValidPaths(listOf(moved.absolutePath, copied.absolutePath))
        moved.delete()

        state.removePaths(DesktopDropBoxStagingState.missing(listOf(moved.absolutePath, copied.absolutePath)))

        assertEquals(listOf(copied.absolutePath), state.stagedPaths)
    }

    private fun staged(vararg names: String) = DesktopDropBoxStagingState().apply {
        append(names.map { DesktopStagedEntry("/f/$it", it, isDirectory = false, addedAtMs = 0L) })
    }

    @Test
    fun aPlainClickSelectsOnlyThatFile() {
        val state = staged("a", "b", "c")
        state.select("/f/a")
        state.select("/f/c")
        assertEquals(setOf("/f/c"), state.selectedPaths)
    }

    @Test
    fun commandClickAddsOrTakesAwayOneFile() {
        val state = staged("a", "b", "c")
        state.select("/f/a")
        state.select("/f/c", toggle = true)
        assertEquals(setOf("/f/a", "/f/c"), state.selectedPaths)
        state.select("/f/a", toggle = true)
        assertEquals(setOf("/f/c"), state.selectedPaths)
    }

    @Test
    fun shiftClickSelectsTheRunFromTheLastClickedFile() {
        val state = staged("a", "b", "c", "d")
        state.select("/f/d")
        state.select("/f/b", range = true)
        assertEquals(setOf("/f/b", "/f/c", "/f/d"), state.selectedPaths)
    }

    @Test
    fun draggingASelectedFileTakesAllSelectedInListOrderAndAnUnselectedOneGoesAlone() {
        val state = staged("a", "b", "c")
        state.select("/f/c")
        state.select("/f/a", toggle = true)
        assertEquals(listOf("/f/a", "/f/c"), state.dragOutPaths("/f/c"))
        assertEquals(listOf("/f/b"), state.dragOutPaths("/f/b"))
    }

    @Test
    fun removedOrClearedFilesLeaveTheSelection() {
        val state = staged("a", "b")
        state.select("/f/a")
        state.select("/f/b", toggle = true)
        state.removePath("/f/a")
        assertEquals(setOf("/f/b"), state.selectedPaths)
        state.clear()
        assertTrue(state.selectedPaths.isEmpty())
    }

    @Test
    fun aFileLeftInTheBoxDropsOutAnHourAfterItWasAdded() {
        val hour = DesktopDropBoxStagingState.ITEM_LIFE_MS
        assertEquals(60 * 60 * 1000L, hour)
        val state = DesktopDropBoxStagingState()
        assertEquals(null, state.nextExpiryMs())
        state.append(listOf(DesktopStagedEntry("/a", "a", isDirectory = false, addedAtMs = 1_000L)))
        state.append(listOf(DesktopStagedEntry("/b", "b", isDirectory = false, addedAtMs = 1_000L + hour / 2)))
        assertEquals(1_000L + hour, state.nextExpiryMs())

        assertEquals(emptyList<String>(), state.dropExpired(1_000L + hour - 1).map { it.path })
        assertEquals(listOf("/a"), state.dropExpired(1_000L + hour).map { it.path })
        assertEquals(listOf("/b"), state.stagedPaths)
        assertEquals(1_000L + hour / 2 + hour, state.nextExpiryMs())

        assertEquals("a Mac asleep past the hour drops it on wake", listOf("/b"), state.dropExpired(1_000L + 5 * hour).map { it.path })
        assertEquals(null, state.nextExpiryMs())
    }

    @Test
    fun aFileDroppedInAgainKeepsItsFirstTime() {
        val state = DesktopDropBoxStagingState()
        state.append(listOf(DesktopStagedEntry("/a", "a", isDirectory = false, addedAtMs = 1L)))
        state.append(listOf(DesktopStagedEntry("/a", "a", isDirectory = false, addedAtMs = 99L)))
        assertEquals(listOf(1L), state.stagedEntries.map { it.addedAtMs })
    }

    @Test
    fun aRenamedItemTakesItsNewPathAndNameAndAGoneOneLeaves() {
        val old = DesktopFileIdentity("k1", "h1")
        val renamed = DesktopFileIdentity("k1", "h1-new")
        val state = DesktopDropBoxStagingState()
        state.append(
            listOf(
                DesktopStagedEntry("/a/draft.txt", "draft.txt", isDirectory = false, addedAtMs = 7L, identity = old),
                DesktopStagedEntry("/a/gone.txt", "gone.txt", isDirectory = false, addedAtMs = 8L),
                DesktopStagedEntry("/a/same.txt", "same.txt", isDirectory = false, addedAtMs = 9L)
            )
        )
        state.select("/a/draft.txt")
        state.select("/a/same.txt", toggle = true)

        val removed = state.applyWhereabouts(
            mapOf(
                "/a/draft.txt" to DesktopFileWhereabouts.Moved("/b/final.txt", renamed),
                "/a/gone.txt" to DesktopFileWhereabouts.Gone,
                "/a/same.txt" to DesktopFileWhereabouts.Same
            )
        )

        assertEquals(listOf("/a/gone.txt"), removed.map { it.path })
        assertEquals(listOf("/b/final.txt", "/a/same.txt"), state.stagedPaths)
        val moved = state.stagedEntries.first()
        assertEquals("final.txt", moved.name)
        assertEquals(renamed, moved.identity)
        assertEquals("its hour still counts from when it was dropped in", 7L, moved.addedAtMs)
        assertEquals(setOf("/b/final.txt", "/a/same.txt"), state.selectedPaths)
    }

    @Test
    fun anItemMovedOntoAnotherStagedPathIsTheSameFileAndShowsOnce() {
        val state = DesktopDropBoxStagingState()
        state.append(
            listOf(
                DesktopStagedEntry("/a/one.txt", "one.txt", isDirectory = false, addedAtMs = 1L),
                DesktopStagedEntry("/a/two.txt", "two.txt", isDirectory = false, addedAtMs = 2L)
            )
        )
        state.applyWhereabouts(mapOf("/a/two.txt" to DesktopFileWhereabouts.Moved("/a/one.txt", null)))
        assertEquals(listOf("/a/one.txt"), state.stagedPaths)
    }

    @Test
    fun aTrayDeviceOpensTheBoxForItAndTheDropFilesButtonUsesTheLastChoice() {
        val state = DesktopDropBoxStagingState()
        val paired = listOf(device("a"), device("b"))
        assertEquals(listOf("b"), state.targetsForOpen(listOf("b"), paired))
        assertEquals("nothing chosen yet", emptyList<String>(), state.targetsForOpen(emptyList(), paired))
        state.setTargets(listOf("a"))
        state.rememberTargets()
        assertEquals(listOf("a"), state.targetsForOpen(emptyList(), paired))
        assertEquals(listOf("b"), state.targetsForOpen(listOf("b"), paired))
    }
}
