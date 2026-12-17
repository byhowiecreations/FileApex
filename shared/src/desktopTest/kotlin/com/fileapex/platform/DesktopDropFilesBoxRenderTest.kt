package com.fileapex.platform

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/** Draws the Drop Files box empty, dragged over, with files, sending, and with the device picker open. Pictures go to the system temp folder for a look. */
class DesktopDropFilesBoxRenderTest {
    private val entries = listOf(
        DesktopStagedEntry("/a/Holiday photos", "Holiday photos", true, 0L),
        DesktopStagedEntry("/a/Quarterly report final version 2.pdf", "Quarterly report final version 2.pdf", false, 0L),
        DesktopStagedEntry("/a/notes.txt", "notes.txt", false, 0L)
    )
    private val devices = listOf(
        DesktopTrayDeviceSnapshot("a", "Ursula-Ubuntu", true),
        DesktopTrayDeviceSnapshot("b", "Pixel 9", false),
        DesktopTrayDeviceSnapshot("c", "OMV Docker", true)
    )
    private val actions = DropFilesBoxActions({}, {}, {}, {}, {}, {}, { _, _, _ -> }, { listOf(it) }, {}, {}, {}, {})

    private fun render(name: String, ui: DropFilesBoxUi, width: Int = 760, height: Int = 840, restAt: Offset? = null): Int {
        val scene = ImageComposeScene(width = width, height = height, density = Density(2f)) {
            DropFilesBoxContent(ui, actions)
        }
        // The scrollbar learns the list's length after the first layout, so it shows from the second frame.
        scene.render(0)
        if (restAt != null) {
            scene.sendPointerEvent(PointerEventType.Enter, restAt)
            scene.sendPointerEvent(PointerEventType.Move, restAt)
            scene.render(50_000_000)
            Thread.sleep(700)
            scene.render(800_000_000)
        }
        val image = scene.render(900_000_000)
        scene.close()
        val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(System.getProperty("java.io.tmpdir"), "dropfiles-$name.png").writeBytes(bytes)
        return bytes.size
    }

    private fun ui(
        staged: List<DesktopStagedEntry> = emptyList(),
        selected: Set<String> = emptySet(),
        deviceList: List<DesktopTrayDeviceSnapshot> = devices,
        targets: List<String> = listOf("a"),
        picker: Boolean = false,
        dragOver: Boolean = false,
        sending: Boolean = false,
        pinned: Boolean = false,
        moves: Boolean = false
    ) = DropFilesBoxUi(
        entries = staged,
        selectedPaths = selected,
        destinationText = DesktopDropBoxStagingState.destinationLabel(targets, deviceList, "Choose devices") { "$it destinations" },
        hasTargets = targets.isNotEmpty(),
        devices = deviceList,
        targetIds = targets,
        isPickerOpen = picker,
        isSending = sending,
        isPinned = pinned,
        isDragOver = dragOver,
        dragOutMoves = moves
    )

    @Test
    fun everyStateDraws() {
        assertTrue(render("empty", ui(targets = emptyList())) > 1000)
        assertTrue(render("dragover", ui(dragOver = true)) > 1000)
        assertTrue(render("files", ui(staged = entries, selected = setOf(entries[1].path), pinned = true, moves = true)) > 1000)
        assertTrue(render("sending", ui(staged = entries, sending = true)) > 1000)
        assertTrue("a row's hint alone, not the drop area's under it", render("files-hint", ui(staged = entries), restAt = Offset(300f, 300f)) > 1000)
        assertTrue("the drop area's hint on the empty box", render("empty-hint", ui(), restAt = Offset(380f, 400f)) > 1000)
        assertTrue(render("picker", ui(targets = listOf("a", "c"), picker = true)) > 1000)
        val ten = (1..10).map { DesktopTrayDeviceSnapshot("d$it", "Device $it", it % 3 != 0) }
        val tenHigh = DesktopDropBoxBoundsStore.heightForPicker(ten.size, titleBarPx = 0)
        assertTrue("ten devices without scrolling", render("picker-ten", ui(picker = true, deviceList = ten), width = 626, height = tenHigh * 2) > 1000)
        assertTrue("the smallest box the window allows", render("narrow", ui(staged = entries), width = 626, height = 556) > 1000)
    }
}
