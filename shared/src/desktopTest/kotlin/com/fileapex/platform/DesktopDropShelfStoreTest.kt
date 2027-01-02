package com.fileapex.platform

import com.fileapex.presentation.TransferDropUri
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The tray box and the app window show and change one Drop Files list. */
class DesktopDropShelfStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val moves = MutableStateFlow(false)
    private val sent = mutableListOf<Pair<List<String>, List<String>>>()
    private val messages = mutableListOf<TrayActionMessage>()
    private val holding by lazy { DesktopDropHolding(File(temp.root, "holding")) }
    private var now = 1_000L
    private var unsent: List<String> = emptyList()
    private var gate: CompletableDeferred<Unit>? = null
    private var download: (String, File) -> String = { _, _ -> error("no download expected") }
    private val phone = DesktopTrayDeviceSnapshot("phone", "Phone", true)
    private val laptop = DesktopTrayDeviceSnapshot("laptop", "Laptop", true)

    private val filesInUse = MutableStateFlow<Set<String>?>(emptySet())

    private val store by lazy {
        DesktopDropShelfStore(
            scope = scope,
            holding = holding,
            dragOutMoves = moves,
            setDragOutMoves = { moves.value = it },
            deliver = { ids, paths ->
                gate?.await()
                sent += ids to paths
                DropSendResult(TrayActionMessage(if (unsent.isEmpty()) "sent" else "failed", unsent.isNotEmpty()), unsent)
            },
            download = { payload, folder -> download(payload, folder) },
            filesInUse = filesInUse,
            io = Dispatchers.Unconfined,
            now = { now }
        ).also { it.install(onMessage = { message -> messages += message }) }
    }

    @After
    fun stop() = scope.cancel()

    private fun file(name: String) = temp.newFile(name).path
    private val shown get() = store.state.value
    private val names get() = shown.entries.map { it.name }

    @Test
    fun everyChangeIsInTheOneStateBothSurfacesShow() {
        val a = file("a.txt")
        val b = file("b.txt")
        store.updateDevices(listOf(phone, laptop))
        store.stage(listOf(a), DropShelfSurface.TrayBox)
        store.stage(listOf(b, a), DropShelfSurface.AppWindow)
        assertEquals(listOf("a.txt", "b.txt"), names)

        store.select(b, toggle = false, range = false)
        assertEquals(setOf(b), shown.selectedPaths)
        store.toggleTarget("laptop")
        assertEquals(listOf("laptop"), shown.targetIds)
        store.togglePin()
        assertTrue(shown.isPinned)
        store.changeDragOutMoves(true)
        assertTrue(store.dragOutMoves.value)
        store.remove(a)
        assertEquals(listOf("b.txt"), names)
    }

    @Test
    fun aDraggedLocalFileIsStagedByItsRealPath() {
        val path = file("50% of it?.txt")
        store.stage(listOf(TransferDropUri.build(null, path, "50% of it?.txt", 1L)), DropShelfSurface.AppWindow)
        assertEquals(listOf(path), shown.entries.map { it.path })
    }

    @Test
    fun aFileDraggedFromAnotherDeviceIsFetchedIntoTheHoldingFolderAndReleasedWhenItLeaves() {
        download = { _, folder -> File(folder, "photo.jpg").apply { writeText("x") }.path }
        store.stage(listOf(TransferDropUri.build("fx-phone", "/sdcard/photo.jpg", "photo.jpg", 1L)), DropShelfSurface.AppWindow)

        val copy = File(shown.entries.single().path)
        assertTrue(holding.owns(copy.path))
        store.remove(copy.path)
        assertFalse(copy.exists())
    }

    @Test
    fun cancellingASendKeepsItsFilesAndLeavesOtherTransfersRunning() {
        store.stage(listOf(file("a.txt")), DropShelfSurface.AppWindow)
        gate = CompletableDeferred()
        sendToPhone()
        assertTrue(shown.isSending)
        val other = kotlinx.coroutines.Job()
        val unregister = com.fileapex.domain.transfer.TransferActivityGuard.registerCancelable(other)
        try {
            assertFalse("the surface stays open", store.cancel())
            assertTrue("a transfer from elsewhere", other.isActive)
        } finally {
            unregister()
            other.cancel()
        }
        assertFalse(shown.isSending)
        assertTrue(sent.isEmpty())
        assertEquals(listOf("a.txt"), names)
    }

    @Test
    fun aCopyClearedDuringACancelledSendGoes() {
        val copy = stageFetched("photo.jpg")
        gate = CompletableDeferred()
        sendToPhone()
        store.trayBoxClosed()
        store.clear()
        assertTrue(copy.exists())
        store.stage(listOf(file("b.txt")), DropShelfSurface.AppWindow)
        gate!!.cancel()
        assertFalse("nothing was queued, so nothing needs it", copy.exists())
        assertEquals(listOf("b.txt"), names)
    }

    @Test
    fun aFailedSendKeepsTheFilesForTheDevicesThatDidNotGetThem() {
        store.updateDevices(listOf(phone, laptop))
        store.stage(listOf(file("a.txt")), DropShelfSurface.AppWindow)
        store.setTargets(listOf("phone", "laptop"))
        unsent = listOf("laptop")
        var closed = false
        store.send(onChooseDevices = {}, onSent = { closed = true })
        assertEquals(listOf("a.txt"), names)
        assertEquals("a second try does not send to the phone again", listOf("laptop"), shown.targetIds)
        assertFalse(closed)
        assertTrue(messages.single().isError)

        unsent = emptyList()
        store.send(onChooseDevices = {}, onSent = { closed = true })
        assertTrue(shown.entries.isEmpty())
        assertTrue(closed)
    }

    @Test
    fun aFileThatIsGoneWhenSendingIsNamedAndTheOthersGo() {
        val kept = file("a.txt")
        val gone = file("b.txt")
        store.stage(listOf(kept, gone), DropShelfSurface.AppWindow)
        File(gone).delete()
        sendToPhone()
        assertEquals(listOf(listOf(kept)), sent.map { it.second })
        assertTrue(messages.single().text, messages.single().text.contains("b.txt"))
    }

    @Test
    fun aListWhoseFilesAreAllGoneSaysSoAndSendsNothing() {
        val gone = file("b.txt")
        store.stage(listOf(gone), DropShelfSurface.AppWindow)
        File(gone).delete()
        sendToPhone()
        assertTrue(sent.isEmpty())
        assertTrue(messages.single().isError)
        assertTrue(messages.single().text, messages.single().text.contains("b.txt"))
        assertFalse(shown.isSending)
    }

    private fun stageFetched(name: String): File {
        download = { _, folder -> File(folder, name).apply { writeText("x") }.path }
        store.stage(listOf(TransferDropUri.build("fx-phone", "/sdcard/$name", name, 1L)), DropShelfSurface.AppWindow)
        return File(shown.entries.single { it.name == name }.path)
    }

    private fun sendToPhone() {
        store.updateDevices(listOf(phone))
        store.setTargets(listOf("phone"))
        store.send(onChooseDevices = { error("a device is chosen") }, onSent = {})
    }

    @Test
    fun aCopyAQueuedSendStillNeedsStaysUntilThatSendIsOver() {
        val copy = stageFetched("photo.jpg")
        filesInUse.value = setOf(copy.path)
        sendToPhone()
        assertTrue("it left the list", shown.entries.isEmpty())
        assertTrue("the queue reads it later", copy.exists())

        filesInUse.value = setOf(file("other.txt"))
        assertFalse("nothing needs it any more", copy.exists())
    }

    @Test
    fun aFolderCopyStaysWhileAQueuedSendNeedsAFileInIt() {
        download = { _, folder -> File(folder, "Album").apply { mkdirs(); File(this, "one.jpg").writeText("1") }.path }
        store.stage(listOf(TransferDropUri.build("fx-phone", "/sdcard/Album", "Album", 1L)), DropShelfSurface.AppWindow)
        val album = File(shown.entries.single().path)
        filesInUse.value = setOf(File(album, "one.jpg").path)
        sendToPhone()
        assertTrue(File(album, "one.jpg").exists())
        filesInUse.value = emptySet()
        assertFalse(album.exists())
    }

    @Test
    fun aCopyStaysWhenTheListIsClearedBeforeItsSendIsQueued() {
        val copy = stageFetched("photo.jpg")
        val sending = CompletableDeferred<Unit>().also { gate = it }
        sendToPhone()
        store.clear()
        assertTrue("the send has not read it yet", copy.exists())
        filesInUse.value = setOf(copy.path)
        sending.complete(Unit)
        assertTrue(copy.exists())
        filesInUse.value = emptySet()
        assertFalse(copy.exists())
    }

    @Test
    fun noCopyGoesWhileTheQueueCannotBeRead() {
        val copy = stageFetched("photo.jpg")
        filesInUse.value = null
        store.remove(copy.path)
        assertTrue(copy.exists())
        filesInUse.value = emptySet()
        assertFalse(copy.exists())
    }

    @Test
    fun afterARestartOnlyCopiesAQueuedSendNeedsAreKept() {
        fun left(drop: String) = File(holding.root, "$drop/$drop.jpg").apply { parentFile.mkdirs(); writeText("x") }
        val queued = left("drop-1")
        val forgotten = left("drop-2")
        filesInUse.value = setOf(queued.path)
        assertTrue(store.state.value.entries.isEmpty())
        assertTrue(queued.exists())
        assertFalse(forgotten.parentFile.exists())
        filesInUse.value = emptySet()
        assertFalse(queued.parentFile.exists())
    }

    @Test
    fun aFailedFetchSaysSoAndLeavesNothingBehind() {
        download = { _, _ -> error("offline") }
        store.stage(listOf(TransferDropUri.build("fx-phone", "/sdcard/photo.jpg", "photo.jpg", 1L)), DropShelfSurface.AppWindow)

        assertTrue(shown.entries.isEmpty())
        assertTrue(messages.single().isError)
        assertEquals(emptyList<String>(), holding.root.list().orEmpty().toList())
    }

    @Test
    fun sendingFromEitherSurfaceSendsTheSameListAndEmptiesIt() {
        store.updateDevices(listOf(phone))
        for (surface in DropShelfSurface.entries) {
            val path = file("$surface.txt")
            store.stage(listOf(path), surface)
            store.setTargets(listOf("phone"))
            var finished = 0
            store.send(onChooseDevices = { error("a device is chosen") }, onSent = { finished++ })

            assertEquals(listOf("phone") to listOf(path), sent.last())
            assertTrue(shown.entries.isEmpty())
            assertFalse(shown.isSending)
            assertEquals(1, finished)
        }
        assertEquals(listOf("sent", "sent"), messages.map { it.text })
    }

    @Test
    fun sendingWithoutADeviceAsksForOne() {
        store.stage(listOf(file("a.txt")), DropShelfSurface.AppWindow)
        var asked = false
        store.send(onChooseDevices = { asked = true }, onSent = {})
        assertTrue(asked)
        assertTrue(sent.isEmpty())
        assertEquals(listOf("a.txt"), names)
    }

    @Test
    fun aFileAddedDuringASendStays() {
        store.updateDevices(listOf(phone))
        store.setTargets(listOf("phone"))
        store.stage(listOf(file("a.txt")), DropShelfSurface.TrayBox)
        val sending = CompletableDeferred<Unit>().also { gate = it }
        var finished = false
        store.send(onChooseDevices = {}, onSent = { finished = true })
        assertTrue(shown.isSending)
        store.stage(listOf(file("late.txt")), DropShelfSurface.AppWindow)
        sending.complete(Unit)

        assertEquals(listOf("late.txt"), names)
        assertFalse("the surface stays open for what is left", finished)
    }

    @Test
    fun closingTheTrayBoxEmptiesItsOwnFilesButNotOnesStagedInTheApp() {
        store.openTrayBox(emptyList(), byDrag = false)
        store.stage(listOf(file("tray.txt")), DropShelfSurface.TrayBox)
        store.trayBoxClosed()
        assertTrue(shown.entries.isEmpty())

        store.stage(listOf(file("app.txt")), DropShelfSurface.AppWindow)
        store.openTrayBox(emptyList(), byDrag = false)
        assertEquals("opening the box shows what the app staged", listOf("app.txt"), names)
        store.trayBoxClosed()
        assertEquals(listOf("app.txt"), names)

        store.clear()
        store.openTrayBox(emptyList(), byDrag = false)
        store.stage(listOf(file("tray2.txt")), DropShelfSurface.TrayBox)
        store.trayBoxClosed()
        assertTrue("an emptied list belongs to nobody", shown.entries.isEmpty())
    }

    @Test
    fun aListTheAppPanelShowsOutlivesTheTrayBox() {
        store.openTrayBox(emptyList(), byDrag = false)
        store.stage(listOf(file("a.txt")), DropShelfSurface.TrayBox)
        store.appPanelOpened()
        store.trayBoxClosed()
        assertEquals(listOf("a.txt"), names)
    }

    @Test
    fun aDragElsewhereStillClosesTheBoxWhenTheAppAlreadyHasFilesStaged() {
        store.stage(listOf(file("app.txt")), DropShelfSurface.AppWindow)
        store.openTrayBox(emptyList(), byDrag = true)
        assertTrue(store.fileDragEnded(pointerInside = false, closeSetting = true))

        store.openTrayBox(emptyList(), byDrag = true)
        store.stage(listOf(file("dropped.txt")), DropShelfSurface.TrayBox)
        assertFalse("something was dropped", store.fileDragEnded(pointerInside = false, closeSetting = true))
    }

    @Test
    fun cancelEmptiesTheListAndClosesUnlessPinned() {
        store.stage(listOf(file("a.txt")), DropShelfSurface.AppWindow)
        assertTrue(store.cancel())
        assertTrue(shown.entries.isEmpty())

        store.togglePin()
        store.stage(listOf(file("b.txt")), DropShelfSurface.AppWindow)
        assertFalse(store.cancel())
        assertTrue(shown.entries.isEmpty())
    }

    @Test
    fun anItemLeavesAfterItsHour() {
        store.stage(listOf(file("a.txt")), DropShelfSurface.AppWindow)
        now += DesktopDropBoxStagingState.ITEM_LIFE_MS
        store.refresh()
        assertTrue(shown.entries.isEmpty())
    }

    @Test
    fun aFileMovedOutLeavesTheList() {
        val path = file("a.txt")
        store.stage(listOf(path, file("b.txt")), DropShelfSurface.AppWindow)
        File(path).delete()
        store.afterDragOut(listOf(path))
        assertEquals(listOf("b.txt"), names)
    }

    @Test
    fun aDeviceThatIsGoneIsNoLongerATarget() {
        store.updateDevices(listOf(phone, laptop))
        store.setTargets(listOf("phone", "laptop"))
        store.updateDevices(listOf(laptop))
        assertEquals(listOf("laptop"), shown.targetIds)
    }

    @Test
    fun theAppPanelStartsWithTheOnlyDeviceAndKeepsAChoice() {
        store.updateDevices(listOf(phone))
        store.appPanelOpened()
        assertEquals(listOf("phone"), shown.targetIds)
        store.updateDevices(listOf(phone, laptop))
        store.setTargets(listOf("laptop"))
        store.appPanelOpened()
        assertEquals(listOf("laptop"), shown.targetIds)
    }

    @Test
    fun anOpenBoxKeepsTheDevicesChosenForFilesAlreadyStaged() {
        store.updateDevices(listOf(phone, laptop))
        store.stage(listOf(file("a.txt")), DropShelfSurface.AppWindow)
        store.setTargets(listOf("laptop"))
        store.openTrayBox(emptyList(), byDrag = false)
        assertEquals(listOf("laptop"), shown.targetIds)
        store.openTrayBox(listOf("phone"), byDrag = false)
        assertEquals(listOf("phone"), shown.targetIds)
        assertNull(messages.firstOrNull())
    }
}
